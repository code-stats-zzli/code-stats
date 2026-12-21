package com.omni.framework.ext.zprobe.auth;

import com.omni.framework.ext.zprobe.model.*;

import java.util.List;
import java.util.Map;

/** L3 补照服务（SEMI_EXPLICIT）的认证提取器。 */
public final class SemiAuthExtractors {

    private SemiAuthExtractors() {}

    private static Evidence ev(String source, String summary, String raw) {
        return Evidence.of("L3", source, summary, raw);
    }

    public static final class LdapAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("ldap"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            int rc = (int) fp.raw().getOrDefault("anonBindResultCode", 49);
            String sasl = String.valueOf(fp.raw().getOrDefault("supportedSaslMechanisms", ""));
            if (rc == 0) {
                return new AuthResult(AuthMode.NO_AUTH, CredentialType.ANONYMOUS, "anonymous",
                        Map.of("sasl", sasl), 0.85, false, Clarity.SEMI_EXPLICIT,
                        List.of(ev("probe:ldap-bind", "匿名 bind 成功 resultCode=0", "rc=0")));
            }
            if (!sasl.isBlank()) {
                return new AuthResult(AuthMode.LDAP_SASL, CredentialType.USERNAME_PASSWORD,
                        sasl, Map.of("sasl", sasl), 0.8, false, Clarity.SEMI_EXPLICIT,
                        List.of(ev("probe:ldap-rootdse", "匿名 bind 失败，支持 SASL: " + sasl, sasl)));
            }
            return new AuthResult(AuthMode.LDAP_SIMPLE, CredentialType.USERNAME_PASSWORD,
                    "simple", Map.of(), 0.75, false, Clarity.SEMI_EXPLICIT,
                    List.of(ev("probe:ldap-bind", "匿名 bind 失败，无 SASL，simple bind", "rc=" + rc)));
        }
    }

    public static final class SmtpAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("smtp"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            String authLine = String.valueOf(fp.raw().getOrDefault("authLine", ""));
            if (authLine.isBlank()) {
                return new AuthResult(AuthMode.NO_AUTH, CredentialType.ANONYMOUS, "none",
                        Map.of(), 0.7, false, Clarity.SEMI_EXPLICIT,
                        List.of(ev("probe:smtp-ehlo", "EHLO 未声明 AUTH，可能无认证或需 STARTTLS", "")));
            }
            boolean plaintext = authLine.toUpperCase().contains("PLAIN")
                    || authLine.toUpperCase().contains("LOGIN");
            return new AuthResult(
                    plaintext ? AuthMode.PASSWORD_PLAINTEXT : AuthMode.PASSWORD_CHALLENGE,
                    CredentialType.USERNAME_PASSWORD, authLine.replace("AUTH ", ""),
                    Map.of("authLine", authLine, "startTls", fp.raw().get("startTls")),
                    0.8, false, Clarity.SEMI_EXPLICIT,
                    List.of(ev("probe:smtp-ehlo", "EHLO AUTH: " + authLine, authLine)));
        }
    }

    public static final class ImapAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("imap"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            String auth = String.valueOf(fp.raw().getOrDefault("authMechanisms", ""));
            AuthMode mode = auth.isBlank() ? AuthMode.NO_AUTH : AuthMode.PASSWORD_PLAINTEXT;
            return new AuthResult(mode,
                    auth.isBlank() ? CredentialType.ANONYMOUS : CredentialType.USERNAME_PASSWORD,
                    auth.isBlank() ? null : auth, Map.of(), 0.8, false, Clarity.SEMI_EXPLICIT,
                    List.of(ev("probe:imap-capability", "CAPABILITY AUTH=" + auth, auth)));
        }
    }

    public static final class Pop3AuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("pop3"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            String capa = String.valueOf(fp.raw().getOrDefault("capa", ""));
            boolean sasl = capa.toUpperCase().contains("SASL");
            AuthMode mode = sasl ? AuthMode.PASSWORD_PLAINTEXT : AuthMode.PASSWORD_CHALLENGE;
            return new AuthResult(mode, CredentialType.USERNAME_PASSWORD,
                    sasl ? "SASL" : "USER/PASS", Map.of(), 0.78, false, Clarity.SEMI_EXPLICIT,
                    List.of(ev("probe:pop3-capa", "CAPA: " + capa.replace('\n', ' '), capa)));
        }
    }

    public static final class FtpAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("ftp"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            boolean tls = Boolean.TRUE.equals(fp.raw().get("authTls"));
            return new AuthResult(AuthMode.PASSWORD_PLAINTEXT, CredentialType.USERNAME_PASSWORD,
                    tls ? "USER/PASS (AUTH TLS 可用)" : "USER/PASS",
                    Map.of("authTls", tls), 0.75, false, Clarity.SEMI_EXPLICIT,
                    List.of(ev("probe:ftp-feat", "FEAT " + (tls ? "支持 AUTH TLS" : "明文 USER/PASS"),
                            String.valueOf(fp.raw().get("feat")))));
        }
    }

    public static final class TelnetAuthExtractor implements AuthExtractor {
        @Override public List<String> protocols() { return List.of("telnet"); }
        @Override
        public AuthResult extract(ServiceFingerprint fp) {
            return new AuthResult(AuthMode.PASSWORD_PLAINTEXT, CredentialType.USERNAME_PASSWORD,
                    "login prompt", Map.of(), 0.7, false, Clarity.SEMI_EXPLICIT,
                    List.of(ev("probe:telnet-banner", "出现 login/username 提示符",
                            String.valueOf(fp.raw().get("prompt")))));
        }
    }
}
