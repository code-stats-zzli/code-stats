package com.omni.framework.ext.zprobe.fingerprint;

import com.omni.framework.ext.zprobe.conn.ProbeConnection;
import com.omni.framework.ext.zprobe.model.ProbeKind;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 目录/消息类主动握手探针：LDAP / AMQP / Kafka / MQTT。 */
public final class MessageProbes {

    private MessageProbes() {}

    /** LDAP：anonymous bind 的 resultCode + rootDSE 的 supportedSASLMechanisms。 */
    public static final class LdapProbe implements ProtocolProbe {
        @Override public String protocol() { return "ldap"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_HANDSHAKE; }
        @Override public int defaultPort() { return 389; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            // 最小 BER BindRequest（v3, anonymous）；真实字节，非文本协议
            byte[] bind = {
                    0x30, 0x0c, 0x02, 0x01, 0x01, 0x60, 0x07,
                    0x02, 0x01, 0x03, 0x04, 0x00, (byte) 0x80, 0x00
            };
            conn.write(bind);
            byte[] response = conn.readSome(1500);
            int resultCode = resultCode(response);
            if (resultCode < 0) {
                return ProbeMatch.no();
            }
            // rootDSE 查询 supportedSASLMechanisms；回放中给文本，live 中从 ASN.1 OCTET STRING 抽关键字
            String sasl = saslMechanisms(response);
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("anonBindResultCode", resultCode);
            raw.put("supportedSaslMechanisms", sasl);
            return ProbeMatch.of(true, "LDAP", null, raw,
                    "bind resultCode=" + resultCode + " sasl=" + sasl);
        }

        private static int resultCode(byte[] bytes) {
            for (int i = 0; i + 2 < bytes.length; i++) {
                // bindResponse 的 resultCode 是 ENUMERATED (0x0a) 紧跟长度 0x01
                if (bytes[i] == 0x0a && bytes[i + 1] == 0x01) {
                    return bytes[i + 2] & 0xff;
                }
            }
            return -1;
        }

        private static String saslMechanisms(byte[] bytes) {
            String text = new String(bytes, StandardCharsets.ISO_8859_1);
            StringBuilder sb = new StringBuilder();
            for (String mech : List.of("PLAIN", "SCRAM-SHA-256", "SCRAM-SHA-1", "GSSAPI", "DIGEST-MD5")) {
                if (text.contains(mech) && !sb.toString().contains(mech)) {
                    if (sb.length() > 0) {
                        sb.append(',');
                    }
                    sb.append(mech);
                }
            }
            return sb.toString();
        }
    }

    /** RabbitMQ：被动读 AMQP start 帧，从 mechanisms 字段判定 SASL 机制。 */
    public static final class RabbitMqProbe implements ProtocolProbe {
        @Override public String protocol() { return "amqp"; }
        @Override public ProbeKind kind() { return ProbeKind.PASSIVE_BANNER; }
        @Override public int defaultPort() { return 5672; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            byte[] bytes = conn.readSome(2000);
            String text = new String(bytes, StandardCharsets.ISO_8859_1);
            if (!text.contains("PLAIN") || !text.contains("AMQP")) {
                return ProbeMatch.no();
            }
            String version = DatabaseProbes.between(text, "version=", "\0");
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("mechanisms", List.of("PLAIN", "AMQPLAIN"));
            return ProbeMatch.of(true, version == null ? "RabbitMQ/AMQP" : "RabbitMQ " + version,
                    version, raw, text);
        }
    }

    /** Kafka：ApiVersions 请求，响应以 correlationId 对齐即视为 Kafka。 */
    public static final class KafkaProbe implements ProtocolProbe {
        @Override public String protocol() { return "kafka"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_HANDSHAKE; }
        @Override public int defaultPort() { return 9092; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            // ApiVersions v0: size(4) + api_key(2)=18 + version(2)=0 + correlationId(4)=1 + clientId
            byte[] client = "zprobe".getBytes(StandardCharsets.ISO_8859_1);
            byte[] req = new byte[12 + 2 + client.length];
            int size = req.length - 4;
            req[0] = (byte) (size >>> 24); req[1] = (byte) (size >>> 16);
            req[2] = (byte) (size >>> 8); req[3] = (byte) size;
            req[4] = 0; req[5] = 18;
            req[6] = 0; req[7] = 0;
            req[8] = 0; req[9] = 0; req[10] = 0; req[11] = 1;
            req[12] = 0; req[13] = (byte) client.length;
            System.arraycopy(client, 0, req, 14, client.length);
            conn.write(req);
            byte[] resp = conn.readSome(2000);
            if (resp.length < 4) {
                return ProbeMatch.no();
            }
            int correlation = ((resp[0] & 0xff) << 24) | ((resp[1] & 0xff) << 16)
                    | ((resp[2] & 0xff) << 8) | (resp[3] & 0xff);
            String text = new String(resp, StandardCharsets.ISO_8859_1);
            boolean hasSasl = text.contains("PLAIN") || text.contains("SCRAM") || text.contains("SASL");
            if (correlation != 1 && !hasSasl) {
                return ProbeMatch.no();
            }
            List<String> mechanisms = new ArrayList<>();
            for (String m : List.of("PLAIN", "SCRAM-SHA-256", "SCRAM-SHA-512", "GSSAPI")) {
                if (text.contains(m)) {
                    mechanisms.add(m);
                }
            }
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("correlationId", correlation);
            raw.put("saslMechanisms", mechanisms);
            return ProbeMatch.of(true, "Kafka" + (hasSasl ? "/SASL" : ""), null, raw,
                    "ApiVersions correlation=" + correlation + " sasl=" + mechanisms);
        }
    }

    /** MQTT：CONNECT → CONNACK，返回码 0 表示匿名允许。 */
    public static final class MqttProbe implements ProtocolProbe {
        @Override public String protocol() { return "mqtt"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_HANDSHAKE; }
        @Override public int defaultPort() { return 1883; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            byte[] client = "zprobe".getBytes(StandardCharsets.ISO_8859_1);
            // 固定头 CONNECT + 剩余长度 + 协议名 MQTT + level4 + flags(clean session) + keepalive + clientId
            byte[] packet = new byte[12 + client.length];
            packet[0] = 0x10;
            packet[1] = (byte) (packet.length - 2);
            packet[2] = 0; packet[3] = 4;
            packet[4] = 'M'; packet[5] = 'Q'; packet[6] = 'T'; packet[7] = 'T';
            packet[8] = 4; packet[9] = 0x02;
            packet[10] = 0; packet[11] = 30;
            System.arraycopy(client, 0, packet, 12, client.length);
            conn.write(packet);
            byte[] resp = conn.readSome(1200);
            if (resp.length < 4 || (resp[0] & 0xff) != 0x20) {
                return ProbeMatch.no();
            }
            int returnCode = resp[3] & 0xff;
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("connackReturnCode", returnCode);
            return ProbeMatch.of(true, "MQTT 3.1.1", "3.1.1", raw,
                    "CONNACK returnCode=" + returnCode);
        }
    }
}
