package com.omni.business.assistance.discover.service;

import com.omni.business.assistance.discover.model.PortFinding;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 服务指纹探测：连上开放端口后读取 banner 或主动发探针，识别真实服务。
 *
 * <p>覆盖 SSH / FTP / SMTP / POP3 / IMAP / HTTP / HTTPS / MySQL / Redis；
 * 其余服务退回端口映射（置信度较低）。置信度用于前端区分"确定"与"疑似"。</p>
 */
public class BannerProbe {

    private static final Logger log = LoggerFactory.getLogger(BannerProbe.class);
    private static final int TIMEOUT_MS = 900;

    private static final Pattern LOGIN_LINK = Pattern.compile(
            "(?i)href=[\"']([^\"']*(?:login|signin|sign-in|logon|auth)[^\"']*)[\"']");
    private static final Pattern SERVER_HDR = Pattern.compile("(?im)^server:\\s*(.+)$");

    private static final X509TrustManager TRUST_ALL = new X509TrustManager() {
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    };

    public void probe(PortFinding f) {
        if (f == null) return;
        applyPortGuess(f);
        try {
            int p = f.port;
            if (isTls(p)) probeTls(f);
            else if (isHttp(p)) probeHttp(f);
            else if (p == 3306) probeMysql(f);
            else if (p == 6379) probeRedis(f);
            else {
                probeText(f);
                // 非标准端口若无被动 banner，再主动试一次 HTTP：大量 Web 服务不在 80/443
                if (f.banner == null || f.banner.isEmpty()) probeHttp(f);
            }
        } catch (Exception e) {
            log.warn("服务指纹探测失败 {}:{} - {}", f.host, f.port, e.getMessage());
        }
    }

    // ==================== 端口猜测（兜底） ====================

    public void applyPortGuess(PortFinding f) {
        int p = f.port;
        if (p == 22) set(f, "SSH", "SSH", "系统服务", 55);
        else if (p == 21) set(f, "FTP", "FTP", "系统服务", 55);
        else if (p == 23) set(f, "Telnet", "CUSTOM", "系统服务", 50);
        else if (p == 25 || p == 587) set(f, "SMTP", "MAIL", "邮箱", 55);
        else if (p == 110) set(f, "POP3", "MAIL", "邮箱", 55);
        else if (p == 143) set(f, "IMAP", "MAIL", "邮箱", 55);
        else if (p == 465) set(f, "SMTP over TLS", "MAIL", "邮箱", 60);
        else if (p == 993) set(f, "IMAP over TLS", "MAIL", "邮箱", 60);
        else if (p == 995) set(f, "POP3 over TLS", "MAIL", "邮箱", 60);
        else if (p == 80 || p == 8000 || p == 8080 || p == 8888 || p == 9000 || p == 3000 || p == 5000)
            set(f, "HTTP", "WEB", "Web", 55);
        else if (p == 443 || p == 8443) set(f, "HTTPS", "WEB", "Web", 60);
        else if (p == 3306) set(f, "MySQL", "DATABASE", "数据库", 60);
        else if (p == 1521) set(f, "Oracle", "DATABASE", "数据库", 55);
        else if (p == 1433) set(f, "SQL Server", "DATABASE", "数据库", 55);
        else if (p == 5432) set(f, "PostgreSQL", "DATABASE", "数据库", 55);
        else if (p == 27017) set(f, "MongoDB", "DATABASE", "数据库", 55);
        else if (p == 6379) set(f, "Redis", "DATABASE", "缓存", 55);
        else if (p == 445) set(f, "SMB", "SMB", "系统服务", 50);
        else if (p == 3389) set(f, "RDP", "RDP", "系统服务", 50);
        else if (p == 2181) set(f, "ZooKeeper", "MQ", "中间件", 50);
        else if (p == 9092) set(f, "Kafka", "MQ", "中间件", 50);
        else if (p == 5672) set(f, "RabbitMQ", "MQ", "中间件", 50);
        else if (p == 9200) set(f, "Elasticsearch", "CUSTOM", "搜索", 50);
    }

    private static void set(PortFinding f, String name, String type, String category, int confidence) {
        f.serviceName = name;
        f.serviceType = type;
        f.serviceCategory = category;
        f.confidence = Math.max(f.confidence, confidence);
    }

    // ==================== 各类协议探针 ====================

    private void probeText(PortFinding f) throws Exception {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(f.host, f.port), TIMEOUT_MS);
            s.setSoTimeout(TIMEOUT_MS);
            String text = readText(s.getInputStream(), 1024);
            String line = firstLine(text);
            f.banner = line;
            if (text.startsWith("SSH-")) {
                set(f, "SSH", "SSH", "系统服务", 95);
                String[] parts = text.split("-", 3);
                if (parts.length >= 3) f.version = firstLine(parts[2]);
            } else if (text.startsWith("220")) {
                if (f.port == 21) set(f, "FTP", "FTP", "系统服务", 90);
                else set(f, "SMTP", "MAIL", "邮箱", 90);
            } else if (text.startsWith("+OK")) {
                set(f, "POP3", "MAIL", "邮箱", 90);
            } else if (text.startsWith("* OK")) {
                set(f, "IMAP", "MAIL", "邮箱", 90);
            }
        }
    }

    private void probeHttp(PortFinding f) throws Exception {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(f.host, f.port), TIMEOUT_MS);
            s.setSoTimeout(TIMEOUT_MS);
            OutputStream out = s.getOutputStream();
            String req = "GET / HTTP/1.0\r\nHost: " + f.host
                    + "\r\nUser-Agent: CodeStats-Discover/1.0\r\nConnection: close\r\n\r\n";
            out.write(req.getBytes(StandardCharsets.UTF_8));
            out.flush();
            String body = readText(s.getInputStream(), 8192);
            if (body.startsWith("HTTP/")) {
                set(f, "HTTP", "WEB", "Web", 85);
                f.banner = firstLine(body);
                f.homeUrl = "http://" + f.host + ":" + f.port + "/";
                // 首页 GET 成功即说明无需凭据；只有探测到登录入口时才要求填账号密码
                f.needsCredential = false;
                Matcher sm = SERVER_HDR.matcher(body);
                if (sm.find()) f.product = sm.group(1).trim();
                Matcher lm = LOGIN_LINK.matcher(body);
                if (lm.find()) {
                    String link = lm.group(1).trim();
                    if (!link.startsWith("http")) link = "/" + link.replaceFirst("^/+", "");
                    f.loginUrl = link;
                    f.needsCredential = true;
                }
            }
        }
    }

    private void probeTls(PortFinding f) throws Exception {
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[]{TRUST_ALL}, new SecureRandom());
        try (SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket()) {
            s.connect(new InetSocketAddress(f.host, f.port), TIMEOUT_MS);
            s.setSoTimeout(TIMEOUT_MS);
            s.startHandshake();
            java.security.cert.Certificate[] certs = s.getSession().getPeerCertificates();
            if (certs != null && certs.length > 0 && certs[0] instanceof X509Certificate) {
                String dn = ((X509Certificate) certs[0]).getSubjectX500Principal().getName();
                f.product = cn(dn);
                f.banner = "TLS " + dn;
            }
            if (f.port == 993 || f.port == 995) {
                set(f, f.port == 993 ? "IMAP over TLS" : "POP3 over TLS", "MAIL", "邮箱", 90);
            } else if (f.port == 465) {
                set(f, "SMTP over TLS", "MAIL", "邮箱", 90);
            } else {
                set(f, "HTTPS", "WEB", "Web", 85);
                f.homeUrl = "https://" + f.host + ":" + f.port + "/";
                f.needsCredential = false;
            }
        }
    }

    private void probeMysql(PortFinding f) throws Exception {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(f.host, f.port), TIMEOUT_MS);
            s.setSoTimeout(TIMEOUT_MS);
            InputStream in = s.getInputStream();
            byte[] head = readN(in, 5);
            if (head != null && head.length == 5) {
                int len = (head[0] & 0xFF) | ((head[1] & 0xFF) << 8) | ((head[2] & 0xFF) << 16);
                if (len > 0 && len < 8192) {
                    byte[] payload = readN(in, len);
                    if (payload != null && payload.length > 1) {
                        int idx = 1;
                        StringBuilder sb = new StringBuilder();
                        while (idx < payload.length && payload[idx] != 0) {
                            sb.append((char) (payload[idx++] & 0xFF));
                        }
                        f.version = sb.toString();
                        f.product = "MySQL";
                        set(f, "MySQL", "DATABASE", "数据库", 95);
                        f.banner = "MySQL " + f.version;
                    }
                }
            }
        }
    }

    private void probeRedis(PortFinding f) throws Exception {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(f.host, f.port), TIMEOUT_MS);
            s.setSoTimeout(TIMEOUT_MS);
            s.getOutputStream().write("PING\r\n".getBytes(StandardCharsets.UTF_8));
            s.getOutputStream().flush();
            String r = readText(s.getInputStream(), 256);
            f.banner = firstLine(r);
            if (r.startsWith("+PONG")) set(f, "Redis", "DATABASE", "缓存", 95);
            else if (r.startsWith("-NOAUTH") || r.startsWith("-ERR")) set(f, "Redis", "DATABASE", "缓存", 90);
        }
    }

    // ==================== 工具 ====================

    private static boolean isTls(int p) {
        return p == 443 || p == 8443 || p == 465 || p == 993 || p == 995;
    }

    private static boolean isHttp(int p) {
        return p == 80 || p == 8000 || p == 8080 || p == 8888 || p == 9000
                || p == 3000 || p == 5000 || p == 7001 || p == 9090 || p == 15672;
    }

    private static String readText(InputStream in, int max) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        try {
            while (bos.size() < max) {
                int n = in.read(buf, 0, Math.min(buf.length, max - bos.size()));
                if (n < 0) break;
                bos.write(buf, 0, n);
                if (n < buf.length) break;
            }
        } catch (Exception ignored) {
            // 读超时按已读内容处理
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static byte[] readN(InputStream in, int n) throws Exception {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) break;
            off += r;
        }
        return Arrays.copyOf(b, off);
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int i = s.indexOf('\n');
        return (i < 0 ? s : s.substring(0, i)).replace("\r", "").trim();
    }

    private static String cn(String dn) {
        if (dn == null) return "";
        for (String part : dn.split(",")) {
            String p = part.trim();
            if (p.startsWith("CN=")) return p.substring(3);
        }
        return dn;
    }
}
