package com.omni.framework.ext.zprobe.replay;

import com.omni.framework.ext.zprobe.conn.ReplayExchange;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 内置常见服务回放样本：真实协议字节片段的等价格式，确保 demo 每次结果一致。
 * 与 live 模式共用同一套探针与提取器，只替换字节来源。
 */
public final class ReplayCatalog {

    private ReplayCatalog() {}

    public static final List<ReplaySample> SAMPLES = build();

    private static List<ReplaySample> build() {
        List<ReplaySample> list = new ArrayList<>();

        // ---------- 数据库 / 缓存 ----------
        list.add(sample("redis-open", "Redis 7（无密码）", "缓存", "10.0.0.11", 6379,
                "Redis PING → +PONG，INFO → 7.0.15",
                ReplayExchange.on("PING", a("+PONG\r\n")),
                ReplayExchange.on("INFO", a("$87\r\n# Server\r\nredis_version:7.0.15\r\nredis_mode:standalone\r\n"))));

        list.add(sample("redis-auth", "Redis 6（requirepass）", "缓存", "10.0.0.12", 6379,
                "Redis PING → -NOAUTH",
                ReplayExchange.on("PING", a("-NOAUTH Authentication required.\r\n"))));

        list.add(sample("mysql8", "MySQL 8.0.35", "数据库", "10.0.0.21", 3306,
                "握手 auth_plugin_name=caching_sha2_password",
                passive(mysqlHeader(mysqlHandshake("8.0.35", "caching_sha2_password", false))),
                passive(mysqlHandshake("8.0.35", "caching_sha2_password", false))));

        list.add(sample("mysql57", "MySQL 5.7.42", "数据库", "10.0.0.22", 3306,
                "握手 auth_plugin_name=mysql_native_password",
                passive(mysqlHeader(mysqlHandshake("5.7.42", "mysql_native_password", false))),
                passive(mysqlHandshake("5.7.42", "mysql_native_password", false))));

        list.add(sample("mariadb", "MariaDB 10.11", "数据库", "10.0.0.23", 3307,
                "握手含 mariadb",
                passive(mysqlHeader(mysqlHandshake("10.11.6-MariaDB", "mysql_native_password", true))),
                passive(mysqlHandshake("10.11.6-MariaDB", "mysql_native_password", true))));

        list.add(sample("mysql-odd", "MySQL 8（非标准端口 13306）", "数据库", "10.0.0.24", 13306,
                "主动探针识别，不依赖端口",
                passive(mysqlHeader(mysqlHandshake("8.0.36", "caching_sha2_password", false))),
                passive(mysqlHandshake("8.0.36", "caching_sha2_password", false))));

        list.add(sample("pg-scram", "PostgreSQL 15.4（SCRAM）", "数据库", "10.0.0.31", 5432,
                "SSLRequest→S，AuthCode=10",
                passive(a("S")),
                ReplayExchange.on("user", concat(pgAuth(10), a("server_version=15.4\n")))));

        list.add(sample("pg-md5", "PostgreSQL 13（MD5）", "数据库", "10.0.0.32", 5432,
                "AuthCode=5",
                passive(a("S")),
                ReplayExchange.on("user", concat(pgAuth(5), a("server_version=13.12\n")))));

        list.add(sample("pg-trust", "PostgreSQL 15（trust）", "数据库", "10.0.0.33", 5432,
                "AuthCode=0 AuthenticationOk",
                passive(a("S")),
                ReplayExchange.on("user", concat(pgAuth(0), a("server_version=15.4\n")))));

        list.add(sample("mongo", "MongoDB 6.0", "数据库", "10.0.0.41", 27017,
                "hello OP_MSG + saslSupportedMechs",
                ReplayExchange.on("hello", a("{\"isWritablePrimary\": true, \"version\": \"6.0.5\","
                        + " \"saslSupportedMechs\": [\"SCRAM-SHA-256\",\"SCRAM-SHA-1\"]}"))));

        // ---------- 远程 / 目录 / 邮件 ----------
        list.add(sample("ssh", "SSH OpenSSH 8.9", "远程", "10.0.0.51", 22,
                "banner + USERAUTH_FAILURE 方法列表",
                passive(a("SSH-2.0-OpenSSH_8.9\r\n")),
                passive(a("authMethods=publickey,password,keyboard-interactive\n"))));

        list.add(sample("ssh-pass", "SSH（仅口令）", "远程", "10.0.0.52", 22,
                "USERAUTH_FAILURE → password",
                passive(a("SSH-2.0-OpenSSH_8.9\r\n")),
                passive(a("authMethods=password\n"))));

        list.add(sample("ldap-sasl", "LDAP（禁匿名 + SASL）", "目录", "10.0.0.61", 389,
                "anonymous bind resultCode=49，SASL=PLAIN,SCRAM-SHA-256",
                passive(concat(bytes(0x30, 0x0c, 0x02, 0x01, 0x01, 0x61, 0x07,
                        0x0a, 0x01, 49, 0x04, 0x00, 0x04, 0x00),
                        a(" SASL: PLAIN,SCRAM-SHA-256")))));

        list.add(sample("ldap-anon", "LDAP（允许匿名）", "目录", "10.0.0.62", 389,
                "anonymous bind resultCode=0",
                passive(bytes(0x30, 0x0c, 0x02, 0x01, 0x01, 0x61, 0x07,
                        0x0a, 0x01, 0, 0x04, 0x00, 0x04, 0x00))));

        list.add(sample("smtp", "SMTP Postfix", "邮件", "10.0.0.71", 25,
                "220 + EHLO AUTH PLAIN LOGIN",
                passive(a("220 mail.example.com ESMTP Postfix\r\n")),
                ReplayExchange.on("EHLO", a("250-mail.example.com\r\n250-AUTH PLAIN LOGIN\r\n250 STARTTLS\r\n"))));

        list.add(sample("imap", "IMAP Dovecot", "邮件", "10.0.0.72", 143,
                "* OK + CAPABILITY AUTH=PLAIN",
                passive(a("* OK [CAPABILITY IMAP4rev1] Dovecot ready.\r\n")),
                ReplayExchange.on("CAPABILITY", a("* CAPABILITY IMAP4rev1 AUTH=PLAIN STARTTLS\r\na001 OK done\r\n"))));

        list.add(sample("pop3", "POP3 Dovecot", "邮件", "10.0.0.73", 110,
                "+OK + CAPA SASL PLAIN",
                passive(a("+OK Dovecot ready.\r\n")),
                ReplayExchange.on("CAPA", a("SASL PLAIN\r\nUSER\r\n.\r\n"))));

        list.add(sample("ftp", "FTP vsftpd", "文件", "10.0.0.74", 21,
                "220 + FEAT AUTH TLS",
                passive(a("220 (vsFTPd 3.0.5)\r\n")),
                ReplayExchange.on("FEAT", a("211-Features:\r\n AUTH TLS\r\n UTF8\r\n211 End\r\n"))));

        list.add(sample("telnet", "Telnet", "远程", "10.0.0.75", 23,
                "login: 提示符",
                passive(a("Ubuntu 22.04 LTS\r\nlogin: "))));

        // ---------- 消息 / 搜索 ----------
        list.add(sample("memcached", "Memcached 1.6", "缓存", "10.0.0.81", 11211,
                "version → VERSION 1.6.21",
                ReplayExchange.on("version", a("VERSION 1.6.21\r\n"))));

        list.add(sample("rabbitmq", "RabbitMQ 3.12", "消息", "10.0.0.82", 5672,
                "AMQP start.mechanisms=PLAIN AMQPLAIN",
                passive(concat(a("AMQP"), bytes(0, 1, 0, 9),
                        a(" PLAIN AMQPLAIN version=3.12.10"), bytes(0)))));

        list.add(sample("kafka", "Kafka 3.5（SASL）", "消息", "10.0.0.83", 9092,
                "ApiVersions correlationId=1 + SASL PLAIN",
                ReplayExchange.on("zprobe", concat(bytes(0, 0, 0, 1), a("PLAIN,SCRAM-SHA-256")))));

        list.add(sample("mqtt", "MQTT Mosquitto", "消息", "10.0.0.84", 1883,
                "CONNECT → CONNACK 0x00",
                ReplayExchange.on("MQTT", bytes(0x20, 0x02, 0x00, 0x00))));

        list.add(sample("es", "Elasticsearch 8.x", "搜索", "10.0.0.85", 9200,
                "GET / 含 X-Pack 信号",
                ReplayExchange.on("GET", a("HTTP/1.1 200 OK\r\nX-Elastic-Product: Elasticsearch\r\n"
                        + "Content-Type: application/json\r\n\r\n"
                        + "{\"name\":\"node-1\",\"tagline\":\"You Know, for Search\","
                        + "\"version\":{\"number\":\"8.11.0\",\"build_flavor\":\"default\"},"
                        + "\"xpack\":{\"security\":{\"enabled\":true}}}"))));

        list.add(sample("unknown", "未知 TCP 服务", "其他", "10.0.0.99", 9999,
                "无匹配横幅，允许 UNKNOWN",
                passive(a("?? binary noise ??\r\n"))));

        // ---------- Web（L4 尽力照） ----------
        list.add(sample("web-basic", "Web · Basic（nginx）", "Web", "10.0.1.11", 80,
                "WWW-Authenticate: Basic",
                ReplayExchange.on("GET", a("HTTP/1.1 401 Unauthorized\r\nServer: nginx/1.24.0\r\n"
                        + "WWW-Authenticate: Basic realm=\"admin\"\r\nContent-Length: 0\r\n\r\n"))));

        list.add(sample("web-ntlm", "Web · NTLM（IIS）", "Web", "10.0.1.12", 80,
                "WWW-Authenticate: NTLM",
                ReplayExchange.on("GET", a("HTTP/1.1 401 Unauthorized\r\nServer: Microsoft-IIS/10.0\r\n"
                        + "WWW-Authenticate: NTLM\r\n\r\n"))));

        list.add(sample("web-cas", "Web · 自建 CAS", "Web", "10.0.1.13", 8080,
                "302 → /cas/login?service，抽取六步握手关键字段（loginUrl/service/validate/hidden）",
                ReplayExchange.on("GET", a("HTTP/1.1 302 Found\r\nServer: nginx\r\n"
                        + "Location: https://sso.example.com/cas/login?service=http%3A%2F%2F10.0.1.13%3A8080%2Fapp\r\n\r\n")),
                // 跟随 CAS 登录页：动态 hidden 字段 execution / lt / _eventId + 凭据字段
                ReplayExchange.on("GET", a("HTTP/1.1 200 OK\r\nServer: nginx\r\n"
                        + "Set-Cookie: CASTGC=TGT-8f3a; Path=/cas\r\n\r\n"
                        + "<html><head><title>CAS Central Login</title></head><body>"
                        + "<form action=\"/cas/login\" method=\"post\">"
                        + "<input type=\"text\" name=\"username\">"
                        + "<input type=\"password\" name=\"password\">"
                        + "<input type=\"hidden\" name=\"execution\" value=\"e2s1\">"
                        + "<input type=\"hidden\" name=\"_eventId\" value=\"submit\">"
                        + "<input type=\"hidden\" name=\"lt\" value=\"LT-9c2b1\"></form></body></html>"))));

        list.add(sample("web-oauth", "Web · Google OAuth2", "Web", "10.0.1.14", 443,
                "302 → accounts.google.com/o/oauth2/auth",
                ReplayExchange.on("GET", a("HTTP/1.1 302 Found\r\n"
                        + "Location: https://accounts.google.com/o/oauth2/auth?client_id=xxx&response_type=code\r\n\r\n"))));

        list.add(sample("web-saml", "Web · Keycloak SAML", "Web", "10.0.1.15", 8080,
                "响应含 SAMLRequest",
                ReplayExchange.on("GET", a("HTTP/1.1 200 OK\r\nServer: nginx\r\n\r\n"
                        + "<form action=\"https://idp.example.com/sso\" method=\"post\">"
                        + "<input type=\"hidden\" name=\"SAMLRequest\" value=\"fZJNb9swDIb\" /></form>"))));

        list.add(sample("web-form", "Web · 表单登录", "Web", "10.0.1.16", 8080,
                "input[type=password] + JSESSIONID",
                ReplayExchange.on("GET", a("HTTP/1.1 200 OK\r\nServer: nginx\r\n"
                        + "Set-Cookie: JSESSIONID=ABC123; Path=/\r\n\r\n"
                        + "<html><form action=\"/login\" method=\"post\">"
                        + "<input name=\"username\" type=\"text\"><input name=\"password\" type=\"password\">"
                        + "</form></html>"))));

        list.add(sample("web-mfa", "Web · MFA 中间态", "Web", "10.0.1.17", 8080,
                "DOM 含验证码 / MFA",
                ReplayExchange.on("GET", a("HTTP/1.1 200 OK\r\nServer: nginx\r\n"
                        + "Set-Cookie: JSESSIONID=XYZ; Path=/\r\n\r\n"
                        + "<html><input name=\"password\" type=\"password\">"
                        + "<label>验证码 / MFA 双重验证</label></html>"))));

        list.add(sample("web-unknown", "Web · 无明确信号", "Web", "10.0.1.18", 8080,
                "静态无命中，返回 WEB_UNKNOWN",
                ReplayExchange.on("GET", a("HTTP/1.1 200 OK\r\nServer: nginx\r\n\r\n"
                        + "<html><body>Welcome</body></html>"))));

        // ---------- Web 交互式探测：登录接口 / 授权方式 / 来源可信度 ----------
        // JS 真实交互接口：form 无 action，靠同源 JS 的 fetch(apiUrl(...)) 提取
        list.add(sample("web-js-login", "Web · JS 真实登录接口", "Web", "10.0.1.19", 8080,
                "同源 JS fetch(apiUrl('/api/v2/auth/login')) → JS 来源",
                ReplayExchange.on("GET / HTTP", a("HTTP/1.1 200 OK\r\nServer: nginx\r\n"
                        + "Set-Cookie: JSESSIONID=JS1; Path=/\r\n\r\n"
                        + "<html><head><title>Ops Console</title>"
                        + "<script src=\"/static/app.js\"></script></head><body>"
                        + "<form method=\"post\"><input name=\"account\" type=\"text\">"
                        + "<input name=\"passwd\" type=\"password\"></form></body></html>")),
                ReplayExchange.on("GET /static/app.js", a("HTTP/1.1 200 OK\r\n"
                        + "Content-Type: application/javascript\r\n\r\n"
                        + "function login(){return fetch(apiUrl('/api/v2/auth/login'),"
                        + "{method:'POST',body:JSON.stringify(d)})}"))));

        // 交叉验证：填写值与表单 action 一致 → CROSS 96%
        list.add(sample("web-cross", "Web · 交叉验证登录接口", "Web", "10.0.1.20", 8080,
                "填写 /login × 探测 /login 一致 → CROSS 96%",
                ReplayExchange.on("GET", a("HTTP/1.1 200 OK\r\nServer: nginx\r\n\r\n"
                        + "<html><head><title>Admin Portal</title></head><body>"
                        + "<!-- zprobe:supplied-login=/login -->"
                        + "<form action=\"/login\" method=\"post\">"
                        + "<input name=\"username\" type=\"text\">"
                        + "<input name=\"password\" type=\"password\"></form></body></html>"))));

        // 登录链接：无密码表单，靠 <a href> 疑似登录链接提取 → LINK 70%
        list.add(sample("web-link", "Web · 登录链接发现", "Web", "10.0.1.21", 8080,
                "页面 <a href=/signin>登录</a> → LINK 来源",
                ReplayExchange.on("GET", a("HTTP/1.1 200 OK\r\nServer: nginx\r\n\r\n"
                        + "<html><head><title>Portal Home</title></head><body>"
                        + "<a href=\"/signin\">登录 / Sign In</a></body></html>"))));

        // 匿名可访问：200 且无登录表单 → none 80%
        list.add(sample("web-anon", "Web · 匿名可访问", "Web", "10.0.1.22", 8080,
                "HTTP 200 且无登录表单 → none（匿名）",
                ReplayExchange.on("GET", a("HTTP/1.1 200 OK\r\nServer: nginx\r\n\r\n"
                        + "<html><head><title>Public Docs</title></head><body>"
                        + "<h1>Documentation</h1><p>Public access</p></body></html>"))));

        // 填写值与探测值冲突：以 JS 探测为准，标注分歧
        list.add(sample("web-conflict", "Web · 填写与探测冲突", "Web", "10.0.1.23", 8080,
                "填写 /old/login × JS /api/auth/login 冲突 → 以探测为准",
                ReplayExchange.on("GET / HTTP", a("HTTP/1.1 200 OK\r\nServer: nginx\r\n\r\n"
                        + "<html><head><title>Admin v2</title>"
                        + "<script src=\"/app.js\"></script></head><body>"
                        + "<!-- zprobe:supplied-login=/old/login -->"
                        + "</body></html>")),
                ReplayExchange.on("GET /app.js", a("HTTP/1.1 200 OK\r\n\r\n"
                        + "axios.post(apiUrl('/api/auth/login'), data)"))));

        return List.copyOf(list);
    }

    private static ReplaySample sample(String id, String label, String category,
                                       String host, int port, String note,
                                       ReplayExchange... exchanges) {
        return new ReplaySample(id, label, category, host, port, List.of(exchanges), note);
    }

    private static ReplayExchange passive(byte[] response) {
        return ReplayExchange.passive(response);
    }

    private static byte[] a(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = (byte) values[i];
        }
        return out;
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            for (byte[] p : parts) {
                out.write(p);
            }
        } catch (IOException ignored) {
            // ByteArrayOutputStream 不会抛
        }
        return out.toByteArray();
    }

    private static byte[] mysqlHeader(byte[] payload) {
        int len = payload.length;
        return bytes(len & 0xff, (len >> 8) & 0xff, (len >> 16) & 0xff, 0);
    }

    private static byte[] mysqlHandshake(String version, String plugin, boolean maria) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x0a);
        out.writeBytes(a(version));
        out.write(0);
        out.writeBytes(bytes(0x0a, 0x00, 0x00, 0x00));          // connection id
        out.writeBytes(a("abcdefgh"));                          // auth-plugin-data part 1
        out.write(0);
        out.writeBytes(bytes(0xff, 0xf7));                      // capability flags low
        out.writeBytes(bytes(0x21, 0x02, 0x00));                // charset + status
        out.writeBytes(bytes(0xff, 0x81));                      // capability flags high
        out.write(21);                                          // auth plugin data len
        out.writeBytes(new byte[10]);                           // reserved
        out.writeBytes(a("ABCDEFGHIJKL"));                      // auth-plugin-data part 2
        out.writeBytes(a(maria ? "mysql_native_password" : plugin));
        out.write(0);
        return out.toByteArray();
    }

    private static byte[] pgAuth(int code) {
        return bytes(0x52, 0, 0, 0, 0x08, 0, 0, 0, code);
    }
}
