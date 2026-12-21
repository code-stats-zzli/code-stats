package com.omni.framework.ext.zprobe.auth;

import com.omni.framework.ext.zprobe.model.*;

import java.util.List;
import java.util.Map;

/** 消息/搜索类服务的认证提取器。 */
public final class MessageAuthExtractors {

    private MessageAuthExtractors() {}

    private static Evidence ev(String source, String summary, String raw) {
        return Evidence.of("L2", source, summary, raw);
    }

    public static final class RabbitMqAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("amqp"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            return new AuthResult(AuthMode.PASSWORD_PLAINTEXT, CredentialType.USERNAME_PASSWORD,
                    "PLAIN / AMQPLAIN", Map.of("mechanisms", List.of("PLAIN", "AMQPLAIN")),
                    0.9, false, Clarity.EXPLICIT,
                    List.of(ev("probe:amqp-start", "AMQP start.mechanisms=PLAIN AMQPLAIN", "PLAIN")));
        }
    }

    public static final class KafkaAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("kafka"); }
        @Override
        @SuppressWarnings("unchecked")
        public AuthResult extract(ServiceFingerprint fp) {
            List<String> mechs = (List<String>) fp.raw().getOrDefault("saslMechanisms", List.of());
            if (mechs.isEmpty()) {
                return new AuthResult(AuthMode.NO_AUTH, CredentialType.ANONYMOUS, "none",
                        Map.of(), 0.85, false, Clarity.EXPLICIT,
                        List.of(ev("probe:kafka-apiversions", "ApiVersions 响应无 SASL 机制", "")));
            }
            return new AuthResult(AuthMode.PASSWORD_CHALLENGE, CredentialType.USERNAME_PASSWORD,
                    String.join(",", mechs), Map.of("mechanisms", mechs),
                    0.85, false, Clarity.EXPLICIT,
                    List.of(ev("probe:kafka-apiversions", "SASL mechanisms=" + mechs,
                            String.join(",", mechs))));
        }
    }

    public static final class MqttAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("mqtt"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            int code = (int) fp.raw().getOrDefault("connackReturnCode", 5);
            if (code == 0) {
                return new AuthResult(AuthMode.NO_AUTH, CredentialType.ANONYMOUS, "anonymous",
                        Map.of("returnCode", code), 0.9, false, Clarity.EXPLICIT,
                        List.of(ev("probe:mqtt-connack", "CONNACK 0x00，允许匿名", "code=0")));
            }
            String mechanism = code == 5 ? "username/password" : "rejected(" + code + ")";
            return new AuthResult(AuthMode.PASSWORD_CHALLENGE, CredentialType.USERNAME_PASSWORD,
                    mechanism, Map.of("returnCode", code), 0.85, false, Clarity.EXPLICIT,
                    List.of(ev("probe:mqtt-connack", "CONNACK " + code + "，需用户名口令",
                            "code=" + code)));
        }
    }

    public static final class ElasticsearchAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("elasticsearch"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            boolean xpack = Boolean.TRUE.equals(fp.raw().get("xpack"));
            if (!xpack) {
                return new AuthResult(AuthMode.NO_AUTH, CredentialType.ANONYMOUS, "none",
                        Map.of(), 0.7, true, Clarity.IMPLICIT,
                        List.of(Evidence.of("L4", "probe:es-root", "未见 X-Pack security 信号", "")));
            }
            return new AuthResult(AuthMode.BASIC, CredentialType.USERNAME_PASSWORD,
                    "xpack.security", Map.of("xpack", true), 0.75, true, Clarity.IMPLICIT,
                    List.of(Evidence.of("L4", "probe:es-root",
                            "响应含 X-Pack 信号，推测启用 basic 安全（尽力）",
                            String.valueOf(fp.raw().get("version")))));
        }
    }
}
