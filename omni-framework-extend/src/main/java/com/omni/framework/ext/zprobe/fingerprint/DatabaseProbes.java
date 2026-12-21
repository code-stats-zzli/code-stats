package com.omni.framework.ext.zprobe.fingerprint;

import com.omni.framework.ext.zprobe.conn.ProbeConnection;
import com.omni.framework.ext.zprobe.model.ProbeKind;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据库/缓存类主动探针：全部手写字节，不引入任何驱动。 */
public final class DatabaseProbes {

    private DatabaseProbes() {}

    /** Redis：PING 后可选 INFO server 取版本。 */
    public static final class RedisProbe implements ProtocolProbe {
        @Override public String protocol() { return "redis"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_READ; }
        @Override public int defaultPort() { return 6379; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            conn.write("PING\r\n".getBytes(StandardCharsets.ISO_8859_1));
            String resp = conn.readLine(1200);
            if (resp == null || !(resp.startsWith("+PONG") || resp.startsWith("-NOAUTH")
                    || resp.startsWith("-ERR"))) {
                return ProbeMatch.no();
            }
            String version = null;
            if (resp.startsWith("+PONG")) {
                conn.write("INFO server\r\n".getBytes(StandardCharsets.ISO_8859_1));
                String info = new String(conn.readSome(1000), StandardCharsets.ISO_8859_1);
                version = between(info, "redis_version:", "\r");
            }
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("pingResponse", resp);
            raw.put("redisVersion", version);
            return ProbeMatch.of(true, version == null ? "Redis" : "Redis " + version,
                    version, raw, resp);
        }
    }

    /** MariaDB：复用 MySQL 握手解析，仅当握手明确含 mariadb 时命中，先于 MySQL 注册。 */
    public static final class MariaDbProbe implements ProtocolProbe {
        @Override public String protocol() { return "mariadb"; }
        @Override public ProbeKind kind() { return ProbeKind.PASSIVE_BANNER; }
        @Override public int defaultPort() { return 3307; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            ProbeMatch match = new MysqlProbe().match(conn);
            if (!match.matched() || !Boolean.TRUE.equals(match.raw().get("isMariaDb"))) {
                return ProbeMatch.no();
            }
            return ProbeMatch.of(true, match.implementation(), match.version(),
                    match.raw(), match.evidence());
        }
    }

    /** MySQL：被动读服务端握手包，解析版本与 auth_plugin_name。 */
    public static final class MysqlProbe implements ProtocolProbe {
        @Override public String protocol() { return "mysql"; }
        @Override public ProbeKind kind() { return ProbeKind.PASSIVE_BANNER; }
        @Override public int defaultPort() { return 3306; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            byte[] header = conn.readExactly(4, 1500);
            if (header.length < 4) {
                return ProbeMatch.no();
            }
            int len = (header[0] & 0xff) | ((header[1] & 0xff) << 8) | ((header[2] & 0xff) << 16);
            byte[] payload = conn.readExactly(len, 1500);
            String text = new String(payload, StandardCharsets.ISO_8859_1);
            boolean maria = text.toLowerCase().contains("mariadb");
            boolean isMysql = payload.length > 16 && payload[0] == 0x0a
                    && (text.contains("mysql") || maria
                        || text.contains("_password") || text.contains("caching_sha2"));
            if (!isMysql) {
                return ProbeMatch.no();
            }
            int end = 1;
            while (end < payload.length && payload[end] != 0) {
                end++;
            }
            String version = end > 1 ? new String(payload, 1, end - 1, StandardCharsets.ISO_8859_1) : null;
            String plugin = null;
            if (text.contains("caching_sha2_password")) {
                plugin = "caching_sha2_password";
            } else if (text.contains("mysql_native_password")) {
                plugin = "mysql_native_password";
            } else if (text.contains("sha256_password")) {
                plugin = "sha256_password";
            }
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("authPluginName", plugin);
            raw.put("serverVersion", version);
            raw.put("isMariaDb", maria);
            return ProbeMatch.of(true,
                    version == null ? "MySQL" : (Boolean.TRUE.equals(raw.get("isMariaDb")) ? "MariaDB " : "MySQL ") + version,
                    version, raw, "0x0a handshake: " + text);
        }
    }

    /** PostgreSQL：SSLRequest → StartupMessage → AuthenticationRequest 类型码。 */
    public static final class PostgresProbe implements ProtocolProbe {
        @Override public String protocol() { return "postgresql"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_HANDSHAKE; }
        @Override public int defaultPort() { return 5432; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            byte[] sslRequest = {0, 0, 0, 8, 0x04, (byte) 0xd2, 0x16, 0x2f};
            conn.write(sslRequest);
            byte[] ssl = conn.readExactly(1, 1200);
            if (ssl.length == 0 || (ssl[0] != 'S' && ssl[0] != 'N')) {
                return ProbeMatch.no();
            }
            byte[] startup = ("\0\0\0\0user\0zprobe\0database\0postgres\0\0")
                    .getBytes(StandardCharsets.ISO_8859_1);
            startup[0] = 0;
            conn.write(startup);
            byte[] auth = conn.readSome(1500);
            int code = authCode(auth);
            if (code < 0) {
                return ProbeMatch.no();
            }
            String authText = new String(auth, StandardCharsets.ISO_8859_1);
            String version = between(authText, "server_version=", "\n");
            if (version == null) {
                version = between(authText, "PostgreSQL ", ",");
            }
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("authCode", code);
            raw.put("ssl", ssl[0] == 'S');
            return ProbeMatch.of(true, version == null ? "PostgreSQL" : "PostgreSQL " + version,
                    version, raw, "AuthenticationRequest code=" + code);
        }

        private static int authCode(byte[] bytes) {
            for (int i = 0; i + 8 < bytes.length; i++) {
                if (bytes[i] == 'R') {
                    return ((bytes[i + 5] & 0xff) << 24) | ((bytes[i + 6] & 0xff) << 16)
                            | ((bytes[i + 7] & 0xff) << 8) | (bytes[i + 8] & 0xff);
                }
            }
            return -1;
        }
    }

    /** MongoDB：hello OP_MSG，从 isWritablePrimary / saslSupportedMechs 判定。 */
    public static final class MongoProbe implements ProtocolProbe {
        @Override public String protocol() { return "mongodb"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_HANDSHAKE; }
        @Override public int defaultPort() { return 27017; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            conn.write("hello".getBytes(StandardCharsets.ISO_8859_1));
            String text = new String(conn.readSome(1500), StandardCharsets.UTF_8);
            if (!text.contains("isWritablePrimary") && !text.contains("ismaster")) {
                return ProbeMatch.no();
            }
            java.util.regex.Matcher vm = java.util.regex.Pattern
                    .compile("\"version\"\\s*:\\s*\"([0-9.]+)\"").matcher(text);
            String version = vm.find() ? vm.group(1) : null;
            java.util.regex.Matcher sm = java.util.regex.Pattern
                    .compile("SCRAM-SHA-\\d+|PLAIN|GSSAPI").matcher(text);
            List<String> mechs = new java.util.ArrayList<>();
            while (sm.find() && !mechs.contains(sm.group())) {
                mechs.add(sm.group());
            }
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("saslSupportedMechs", mechs);
            return ProbeMatch.of(true, version == null ? "MongoDB" : "MongoDB " + version,
                    version, raw, text);
        }
    }

    static String between(String text, String from, String to) {
        if (text == null) {
            return null;
        }
        int start = text.indexOf(from);
        if (start < 0) {
            return null;
        }
        start += from.length();
        int quote = start;
        while (quote < text.length() && (text.charAt(quote) == '"' || text.charAt(quote) == ':'
                || text.charAt(quote) == ' ' || text.charAt(quote) == '\0')) {
            quote++;
        }
        int end = to == null ? Math.min(text.length(), quote + 24) : text.indexOf(to, quote);
        if (end < 0) {
            end = Math.min(text.length(), quote + 24);
        }
        String result = text.substring(quote, end).replace("\"", "").replace(",", "").trim();
        return result.isEmpty() ? null : result;
    }
}
