package com.omni.framework.ext.zprobe.fingerprint;

import com.omni.framework.ext.zprobe.conn.ProbeConnection;
import com.omni.framework.ext.zprobe.model.ProbeKind;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 主动问候类协议：SSH / SMTP / IMAP / POP3 / FTP / Telnet / Memcached。 */
public final class BannerProbes {

    private BannerProbes() {}

    /** SSH：banner 直接给实现与版本；再尝试读认证方法清单（回放样本里有，live 多为 KEX 二进制）。 */
    public static final class SshProbe implements ProtocolProbe {
        @Override public String protocol() { return "ssh"; }
        @Override public ProbeKind kind() { return ProbeKind.PASSIVE_BANNER; }
        @Override public int defaultPort() { return 22; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            String banner = conn.readLine(1500);
            if (banner == null || !banner.startsWith("SSH-2.0-")) {
                return ProbeMatch.no();
            }
            String implementation = banner.replace("SSH-2.0-", "").replace('_', ' ');
            java.util.regex.Matcher vm = java.util.regex.Pattern
                    .compile("([0-9]+\\.[0-9]+(?:\\.[0-9]+)?)$").matcher(implementation);
            String version = vm.find() ? vm.group(1) : null;
            String extra = new String(conn.readSome(600), StandardCharsets.ISO_8859_1);
            List<String> methods = List.of("publickey", "password", "keyboard-interactive");
            int at = extra.indexOf("authMethods=");
            if (at >= 0) {
                String line = extra.substring(at + "authMethods=".length()).split("\\r?\\n")[0].trim();
                if (!line.isBlank()) {
                    methods = List.of(line.split("\\s*,\\s*"));
                }
            }
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("authMethods", methods);
            raw.put("banner", banner);
            return ProbeMatch.of(true, banner, version, raw, banner + " | methods=" + methods);
        }
    }

    /** SMTP：220 问候 + EHLO 的 AUTH 行。 */
    public static final class SmtpProbe implements ProtocolProbe {
        @Override public String protocol() { return "smtp"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_READ; }
        @Override public int defaultPort() { return 25; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            String banner = conn.readLine(1500);
            if (banner == null || !banner.startsWith("220")
                    || banner.toLowerCase().contains("ftp")) {
                return ProbeMatch.no();
            }
            conn.write(("EHLO zprobe\r\n").getBytes(StandardCharsets.ISO_8859_1));
            String ehlo = new String(conn.readSome(1500), StandardCharsets.ISO_8859_1);
            String implementation = banner.contains("ESMTP") ? "SMTP/ESMTP" : "SMTP";
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("banner", banner);
            raw.put("authLine", authLine(ehlo));
            raw.put("startTls", ehlo.toUpperCase().contains("STARTTLS"));
            return ProbeMatch.of(true, implementation, null, raw, banner + " | " + authLine(ehlo));
        }

        private static String authLine(String ehlo) {
            for (String line : ehlo.split("\\r?\\n")) {
                // SMTP 多行响应带 250-/250 前缀，先剥掉再判定 AUTH
                String value = line.trim();
                if (value.startsWith("250-")) {
                    value = value.substring(4).trim();
                } else if (value.startsWith("250 ")) {
                    value = value.substring(4).trim();
                }
                if (value.toUpperCase().startsWith("AUTH ")) {
                    return value;
                }
            }
            return "";
        }
    }

    /** IMAP：* OK 问候 + CAPABILITY。 */
    public static final class ImapProbe implements ProtocolProbe {
        @Override public String protocol() { return "imap"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_READ; }
        @Override public int defaultPort() { return 143; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            String banner = conn.readLine(1500);
            if (banner == null || !banner.toUpperCase().startsWith("* OK")) {
                return ProbeMatch.no();
            }
            conn.write("a001 CAPABILITY\r\n".getBytes(StandardCharsets.ISO_8859_1));
            String cap = new String(conn.readSome(1500), StandardCharsets.ISO_8859_1);
            String auth = "";
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("AUTH=([A-Z0-9-]+)").matcher(cap);
            if (m.find()) {
                auth = m.group(1);
            }
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("banner", banner);
            raw.put("authMechanisms", auth);
            return ProbeMatch.of(true, "IMAP" + (banner.contains("Dovecot") ? " Dovecot" : ""),
                    null, raw, banner + " | AUTH=" + auth);
        }
    }

    /** POP3：+OK 问候 + CAPA。 */
    public static final class Pop3Probe implements ProtocolProbe {
        @Override public String protocol() { return "pop3"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_READ; }
        @Override public int defaultPort() { return 110; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            String banner = conn.readLine(1500);
            if (banner == null || !banner.startsWith("+OK")) {
                return ProbeMatch.no();
            }
            conn.write("CAPA\r\n".getBytes(StandardCharsets.ISO_8859_1));
            String cap = new String(conn.readSome(1500), StandardCharsets.ISO_8859_1);
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("banner", banner);
            raw.put("capa", cap);
            return ProbeMatch.of(true, "POP3", null, raw, banner + " | " + cap.replace('\n', ' '));
        }
    }

    /** FTP：220 问候 + FEAT。 */
    public static final class FtpProbe implements ProtocolProbe {
        @Override public String protocol() { return "ftp"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_READ; }
        @Override public int defaultPort() { return 21; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            String banner = conn.readLine(1500);
            if (banner == null || !banner.startsWith("220")) {
                return ProbeMatch.no();
            }
            conn.write("FEAT\r\n".getBytes(StandardCharsets.ISO_8859_1));
            String feat = new String(conn.readSome(1500), StandardCharsets.ISO_8859_1);
            boolean isFtp = banner.toLowerCase().contains("ftp")
                    || feat.startsWith("211") || feat.toUpperCase().contains("AUTH TLS");
            if (!isFtp) {
                return ProbeMatch.no();
            }
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("banner", banner);
            raw.put("feat", feat);
            raw.put("authTls", feat.toUpperCase().contains("AUTH TLS"));
            return ProbeMatch.of(true, banner.contains("vsftpd") ? "vsftpd" : "FTP",
                    null, raw, banner + " | " + feat.replace('\n', ' '));
        }
    }

    /** Telnet：banner + 登录提示符。 */
    public static final class TelnetProbe implements ProtocolProbe {
        @Override public String protocol() { return "telnet"; }
        @Override public ProbeKind kind() { return ProbeKind.PASSIVE_BANNER; }
        @Override public int defaultPort() { return 23; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            String text = new String(conn.readSome(1500), StandardCharsets.ISO_8859_1);
            String lower = text.toLowerCase();
            if (!lower.contains("login:") && !lower.contains("username:")
                    && !lower.contains("user name")) {
                return ProbeMatch.no();
            }
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("prompt", text);
            return ProbeMatch.of(true, "Telnet", null, raw, text);
        }
    }

    /** Memcached：version 命令。 */
    public static final class MemcachedProbe implements ProtocolProbe {
        @Override public String protocol() { return "memcached"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_READ; }
        @Override public int defaultPort() { return 11211; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            conn.write("version\r\n".getBytes(StandardCharsets.ISO_8859_1));
            String line = conn.readLine(1500);
            if (line == null || !line.startsWith("VERSION ")) {
                return ProbeMatch.no();
            }
            String version = line.substring("VERSION ".length()).trim();
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("versionLine", line);
            return ProbeMatch.of(true, "Memcached " + version, version, raw, line);
        }
    }
}
