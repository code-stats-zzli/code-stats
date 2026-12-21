package com.omni.framework.ext.zprobe.auth;

import com.omni.framework.ext.zprobe.model.*;

import java.util.List;
import java.util.Map;

/** EXPLICIT 服务的快路径提取器：只读 L1 握手字段，不发第二次探测。 */
public final class AuthExtractors {

    private static Evidence ev(String source, String summary, String raw) {
        return Evidence.of("L2", source, summary, raw);
    }

    private AuthExtractors() {}

    public static final class RedisAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("redis"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            String ping = String.valueOf(fp.raw().getOrDefault("pingResponse", ""));
            if (ping.startsWith("+PONG")) {
                return new AuthResult(AuthMode.NO_AUTH, CredentialType.ANONYMOUS, "anonymous",
                        Map.of(), 0.95, false, Clarity.EXPLICIT,
                        List.of(ev("probe:redis-ping", "+PONG，无需认证", ping)));
            }
            return new AuthResult(AuthMode.PASSWORD_CHALLENGE, CredentialType.PASSWORD_ONLY,
                    "requirepass", Map.of(), 0.95, false, Clarity.EXPLICIT,
                    List.of(ev("probe:redis-ping", "-NOAUTH，需要 requirepass 口令", ping)));
        }
    }

    public static final class MysqlAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("mysql", "mariadb"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            String plugin = (String) fp.raw().get("authPluginName");
            if (plugin == null) {
                return new AuthResult(AuthMode.UNKNOWN, CredentialType.UNKNOWN, null,
                        Map.of(), 0.4, false, Clarity.EXPLICIT,
                        List.of(ev("probe:mysql-handshake", "握手未解析出 auth_plugin_name", "")));
            }
            AuthMode mode = switch (plugin) {
                case "caching_sha2_password" -> AuthMode.PASSWORD_CACHED;
                case "mysql_native_password", "sha256_password" -> AuthMode.PASSWORD_CHALLENGE;
                default -> AuthMode.UNKNOWN;
            };
            return new AuthResult(mode, CredentialType.USERNAME_PASSWORD, plugin,
                    Map.of("plugin", plugin, "tlsRequired", "sha256_password".equals(plugin)),
                    0.95, false, Clarity.EXPLICIT,
                    List.of(ev("probe:mysql-handshake", "auth_plugin_name=" + plugin, plugin)));
        }
    }

    public static final class PostgresAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("postgresql"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            int code = (int) fp.raw().getOrDefault("authCode", -1);
            AuthResult r = switch (code) {
                case 0 -> new AuthResult(AuthMode.NO_AUTH, CredentialType.ANONYMOUS, "trust",
                        Map.of(), 0.95, false, Clarity.EXPLICIT,
                        List.of(ev("probe:postgres-auth", "AuthenticationOk，trust", "code=0")));
                case 3 -> new AuthResult(AuthMode.PASSWORD_PLAINTEXT, CredentialType.USERNAME_PASSWORD,
                        "cleartext", Map.of(), 0.95, false, Clarity.EXPLICIT,
                        List.of(ev("probe:postgres-auth", "AuthenticationCleartextPassword", "code=3")));
                case 5 -> new AuthResult(AuthMode.PASSWORD_CHALLENGE, CredentialType.USERNAME_PASSWORD,
                        "MD5", Map.of(), 0.95, false, Clarity.EXPLICIT,
                        List.of(ev("probe:postgres-auth", "AuthenticationMD5Password", "code=5")));
                case 10 -> new AuthResult(AuthMode.PASSWORD_CHALLENGE, CredentialType.USERNAME_PASSWORD,
                        "SCRAM-SHA-256", Map.of("sasl", "SCRAM-SHA-256"), 0.95, false, Clarity.EXPLICIT,
                        List.of(ev("probe:postgres-auth", "AuthenticationSASL / SCRAM-SHA-256", "code=10")));
                default -> new AuthResult(AuthMode.UNKNOWN, CredentialType.UNKNOWN, null,
                        Map.of("authCode", code), 0.4, false, Clarity.EXPLICIT,
                        List.of(ev("probe:postgres-auth", "未知认证码 " + code, "code=" + code)));
            };
            return r;
        }
    }

    public static final class MongoAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("mongodb"); }
        @Override
        @SuppressWarnings("unchecked")
        public AuthResult extract(ServiceFingerprint fp) {
            Object raw = fp.raw().get("saslSupportedMechs");
            List<String> mechs = raw instanceof List<?> list
                    ? (List<String>) list : List.of();
            String mechanism = mechs.isEmpty() ? null : String.join(",", mechs);
            AuthMode mode = mechs.isEmpty() ? AuthMode.NO_AUTH : AuthMode.PASSWORD_CHALLENGE;
            return new AuthResult(mode,
                    mechs.isEmpty() ? CredentialType.ANONYMOUS : CredentialType.USERNAME_PASSWORD,
                    mechanism, Map.of("mechanisms", mechs), 0.9, false, Clarity.EXPLICIT,
                    List.of(ev("probe:mongo-hello", "saslSupportedMechs=" + mechs, mechanism)));
        }
    }

    public static final class SshAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("ssh"); }
        @Override
        @SuppressWarnings("unchecked")
        public AuthResult extract(ServiceFingerprint fp) {
            Object raw = fp.raw().get("authMethods");
            List<String> methods = raw instanceof List<?> list
                    ? (List<String>) list : List.of("password");
            AuthMode mode = methods.contains("publickey") ? AuthMode.PUBLIC_KEY
                    : methods.contains("gssapi-with-mic") ? AuthMode.KERBEROS
                    : AuthMode.PASSWORD_CHALLENGE;
            CredentialType cred = methods.contains("publickey")
                    ? CredentialType.CERTIFICATE : CredentialType.USERNAME_PASSWORD;
            return new AuthResult(mode, cred, String.join(",", methods),
                    Map.of("methods", methods), 0.9, false, Clarity.EXPLICIT,
                    List.of(ev("probe:ssh-userauth", "SSH 认证方法列表: " + methods,
                            String.join(",", methods))));
        }
    }

    public static final class MemcachedAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("memcached"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            return new AuthResult(AuthMode.NO_AUTH, CredentialType.ANONYMOUS, "none",
                    Map.of(), 0.9, false, Clarity.EXPLICIT,
                    List.of(ev("probe:memcached-version", "VERSION 响应，协议无认证机制",
                            String.valueOf(fp.raw().get("versionLine")))));
        }
    }
}
