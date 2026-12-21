package com.omni.business.assistance.transfer.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Web 连接器存取 + 测试连接（访问登录地址拿 key）。
 * 持久化：resources/transfer/connectors.json
 */
@Service
public class WebConnectorService {

    private static final Logger log = LoggerFactory.getLogger(WebConnectorService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .enable(SerializationFeature.INDENT_OUTPUT);
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final Path baseDir = Paths.get("resources", "transfer");
    private final Path file = baseDir.resolve("connectors.json");
    private final List<WebConnector> connectors = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean loaded;

    public WebConnectorService() {
        try {
            Files.createDirectories(baseDir);
        } catch (IOException e) {
            log.warn("创建连接器目录失败: {}", e.getMessage());
        }
    }

    private synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(file)) return;
        try {
            List<WebConnector> list = MAPPER.readValue(file.toFile(), new TypeReference<List<WebConnector>>() {});
            if (list != null) connectors.addAll(list);
        } catch (Exception e) {
            log.warn("读取连接器失败: {}", e.getMessage());
        }
    }

    public List<WebConnector> list() {
        ensureLoaded();
        synchronized (connectors) {
            return new ArrayList<>(connectors);
        }
    }

    public WebConnector get(String id) {
        ensureLoaded();
        if (id == null) return null;
        synchronized (connectors) {
            for (WebConnector c : connectors) if (id.equals(c.id)) return c;
        }
        return null;
    }

    public synchronized WebConnector save(WebConnector c) {
        ensureLoaded();
        if (c == null) throw new IllegalArgumentException("连接器为空");
        if (c.id == null || c.id.trim().isEmpty()) c.id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        c.updatedAt = System.currentTimeMillis();
        // 密码统一 SM4 加密落盘；历史明文补加密，已加密不重复处理
        if (c.loginPassword != null && !c.loginPassword.isEmpty()
                && !com.omni.framework.ext.crypto.CryptoKeyStore.isEncrypted(c.loginPassword)) {
            c.loginPassword = com.omni.framework.ext.crypto.CryptoKeyStore.sm4Encrypt(c.loginPassword);
        }
        if (c.cookieHeader != null && !c.cookieHeader.isEmpty()
                && !com.omni.framework.ext.crypto.CryptoKeyStore.isEncrypted(c.cookieHeader)) {
            c.cookieHeader = com.omni.framework.ext.crypto.CryptoKeyStore.sm4Encrypt(c.cookieHeader);
        }
        synchronized (connectors) {
            boolean replaced = false;
            for (int i = 0; i < connectors.size(); i++) {
                if (c.id.equals(connectors.get(i).id)) {
                    connectors.set(i, c);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) connectors.add(c);
        }
        persist();
        return c;
    }

    public synchronized boolean delete(String id) {
        ensureLoaded();
        boolean removed;
        synchronized (connectors) {
            removed = connectors.removeIf(c -> id != null && id.equals(c.id));
        }
        if (removed) persist();
        return removed;
    }

    /**
     * 智能测试：自动探测登录地址 → 用用户名密码登录 → 自动识别 cookie / token 并回填。
     * 成功时全部字段自动回填，无需人工判断；失败时返回 needsInfo 说明还缺什么。
     */
    public synchronized Map<String, Object> test(WebConnector input) {
        Map<String, Object> resp = new LinkedHashMap<>();
        if (input == null) {
            resp.put("success", false);
            resp.put("error", "连接器为空");
            return resp;
        }
        WebConnector c = copyOf(input);
        long begin = System.currentTimeMillis();
        try {
            // ---------- 1. 没有登录地址时先智能探测 ----------
            String probeLoginType = "";
            if (isBlank(c.loginUrl)) {
                String seed = !isBlank(c.homeUrl) ? c.homeUrl : c.baseUrl();
                if (isBlank(seed)) throw new IOException("未配置 IP / 地址 / 首页 / 登录地址");
                com.omni.framework.ext.crawler.AuthProbe.Result pr =
                        com.omni.framework.ext.crawler.AuthProbe.probe(seed, toCrawlHeaders(c.headers), 12, true);
                resp.put("probe", pr.toMap());
                try { c.probeInfo = MAPPER.writeValueAsString(pr.toMap()); } catch (Exception ignored) {}
                if (!isBlank(pr.loginUrl)) c.loginUrl = pr.loginUrl;
                if (!isBlank(pr.actionUrl)) probeLoginType = "form".equals(pr.loginType) ? "form" : "";
                if (!"UNKNOWN".equals(pr.authType) && !"NONE".equals(pr.authType)) {
                    c.authMode = pr.authType;
                }
            }

            // ---------- 2. 登录并收集 Cookie / token ----------
            com.omni.framework.ext.crawler.SessionState session = new com.omni.framework.ext.crawler.SessionState();
            boolean hasCredentials = !isBlank(c.loginUsername) && !isBlank(c.loginPassword);
            boolean loginAttempted = false;
            if (!isBlank(c.loginUrl) && hasCredentials) {
                loginAttempted = true;
                com.omni.framework.ext.crawler.LoginSpec spec = new com.omni.framework.ext.crawler.LoginSpec();
                spec.url = c.fullUrl(c.loginUrl);
                spec.username = c.loginUsername;
                spec.password = c.loginPassword;
                String type = isBlank(c.loginType) || "auto".equalsIgnoreCase(c.loginType)
                        ? probeLoginType : c.loginType;
                spec.type = "form".equalsIgnoreCase(type) ? "form" : "json";
                spec.tokenField = isBlank(c.tokenField) ? "token" : c.tokenField;
                spec.tokenName = isBlank(c.keyName) ? "Authorization" : c.keyName;
                spec.tokenPlacement = isBlank(c.keyPlacement) ? "header" : c.keyPlacement;
                spec.tokenPrefix = c.keyPrefix == null ? "Bearer " : c.keyPrefix;
                spec.presetToken = c.key;
                spec.headers = toCrawlHeaders(c.headers);
                session = com.omni.framework.ext.crawler.LoginHelper.login(spec);
                c.lastVerifyMessage = session.message;
                if (!session.cookies.isEmpty()) c.cookieHeader = joinCookies(session.cookies);
                if (session.hasToken()) c.key = session.token;
                if (!isBlank(session.tokenField)) c.tokenField = session.tokenField;
            }

            // ---------- 3. 验证凭据到底靠 cookie 还是 token ----------
            String verifyUrl = !isBlank(c.homeUrl) ? c.homeUrl : c.baseUrl();
            CredVerify v = verifyCredentials(verifyUrl, c, session, begin);
            c.authMode = v.mode;
            c.lastVerifyMessage = v.message;
            c.lastTestAt = System.currentTimeMillis();

            resp.put("success", true);
            resp.put("connector", c);
            resp.put("elapsedMs", System.currentTimeMillis() - begin);
            resp.put("message", c.lastVerifyMessage);
            resp.put("detected", detectedMap(c, session, v));
            resp.put("needsInfo", v.needsInfo);
            if (loginAttempted && !session.loggedIn) {
                resp.put("warning", "登录接口未返回成功状态，已按现有凭据继续验证；若失败请补充登录接口信息");
            }
        } catch (Exception e) {
            resp.put("success", false);
            resp.put("error", "测试失败: " + brief(e));
            resp.put("elapsedMs", System.currentTimeMillis() - begin);
            resp.put("needsInfo", missingInfo(c));
        }
        return resp;
    }

    /** 用一份临时凭据访问受保护页面，判断是 cookie 生效还是 token 生效 */
    private CredVerify verifyCredentials(String verifyUrl, WebConnector c,
                                         com.omni.framework.ext.crawler.SessionState session, long begin) {
        CredVerify out = new CredVerify();
        if (isBlank(verifyUrl)) {
            out.mode = "none";
            out.message = "连接成功，但未配置首页地址，无法验证凭据类型";
            return out;
        }
        String cookies = joinCookies(session.cookies);
        if (cookies.isEmpty()) cookies = c.plainCookieHeader();
        String token = session.hasToken() ? session.token : c.key;
        String tokenHeader = c.keyName == null || c.keyName.trim().isEmpty() ? "Authorization" : c.keyName.trim();
        String tokenValue = (c.keyPrefix == null ? "" : c.keyPrefix) + (token == null ? "" : token);

        HttpCheck cookieCheck = !cookies.isEmpty() ? check(verifyUrl, cookies, "", "", c.headers) : null;
        HttpCheck tokenCheck = !isBlank(token) ? check(verifyUrl, "", tokenHeader, tokenValue, c.headers) : null;

        boolean cookieOk = cookieCheck != null && cookieCheck.success;
        boolean tokenOk = tokenCheck != null && tokenCheck.success;

        if (cookieOk && tokenOk) {
            out.mode = "both";
            c.keyPlacement = "header";
            if (!isBlank(token)) {
                c.key = token;
                c.keyName = tokenHeader;
            }
        } else if (cookieOk) {
            out.mode = "cookie";
            c.keyPlacement = "cookie";
            c.keyPrefix = "";
            Map<String, String> map = mergeCookies(session.cookies, c.cookieMap());
            String name = pickSessionCookie(map);
            if (name != null) {
                c.keyName = name;
                c.key = map.get(name);
            }
        } else if (tokenOk) {
            out.mode = "token";
            c.keyPlacement = "header";
            c.keyName = tokenHeader;
            c.key = token;
            if ((token.startsWith("eyJ") || token.startsWith("Bearer ")) && isBlank(c.keyPrefix)) {
                c.keyPrefix = "Bearer ";
            }
        } else if (session.loggedIn && (!cookies.isEmpty() || !isBlank(token))) {
            // 登录本身成功，但验证页不是受保护页面（例如首页在未登录时也跳登录页）。
            // 此时按登录响应实际拿到的凭据回填，不要求用户手工识别。
            boolean hasCookie = !cookies.isEmpty();
            boolean hasToken = !isBlank(token);
            if (hasCookie && hasToken) {
                out.mode = "both";
                c.keyPlacement = "header";
                c.key = token;
            } else if (hasCookie) {
                out.mode = "cookie";
                c.keyPlacement = "cookie";
                c.keyPrefix = "";
                Map<String, String> map = mergeCookies(session.cookies, c.cookieMap());
                String name = pickSessionCookie(map);
                if (name != null) { c.keyName = name; c.key = map.get(name); }
            } else {
                out.mode = "token";
                c.keyPlacement = "header";
                c.key = token;
                if (token.startsWith("eyJ") && isBlank(c.keyPrefix)) c.keyPrefix = "Bearer ";
            }
        } else {
            out.mode = "none";
            out.needsInfo = missingInfo(c);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("验证 ").append(verifyUrl).append("：");
        if (cookieCheck != null) sb.append("Cookie ").append(cookieCheck.status).append(cookieOk ? "（可用）" : "（不可用）");
        if (tokenCheck != null) {
            if (cookieCheck != null) sb.append("，");
            sb.append(tokenHeader).append(' ').append(tokenCheck.status).append(tokenOk ? "（可用）" : "（不可用）");
        }
        if (!cookieOk && !tokenOk && cookieCheck == null && tokenCheck == null) {
            sb.append("未获得 Cookie 或 token");
        }
        sb.append("；认证方式=").append(out.mode);
        out.message = sb.toString();
        return out;
    }

    private static class CredVerify {
        String mode = "none";
        String message = "";
        List<String> needsInfo = new ArrayList<>();
    }

    private static class HttpCheck {
        int status;
        boolean success;
        String finalUrl;
    }

    private HttpCheck check(String url, String cookies, String headerName, String headerValue,
                            List<com.omni.business.assistance.transfer.model.TransferConfig.Param> headers) {
        HttpCheck out = new HttpCheck();
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(6))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            HttpRequest.Builder b = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .setHeader("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
                    .setHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36")
                    .GET();
            if (!cookies.isEmpty()) b.setHeader("Cookie", cookies);
            if (!isBlank(headerName) && headerValue != null && !headerValue.trim().isEmpty()
                    && !headerValue.trim().equals("Bearer ")) {
                try { b.setHeader(headerName, headerValue); } catch (Exception ignored) {}
            }
            applyHeaders(b, headers);
            HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            out.status = r.statusCode();
            out.finalUrl = r.headers().firstValue("location").orElse("");
            String body = r.body() == null ? "" : r.body().toLowerCase(Locale.ROOT);
            boolean loginRedirect = out.finalUrl.matches("(?i).*(login|signin|auth|passport|sso|cas).*");
            boolean loginBody = body.contains("type=\"password\"") || body.contains("type='password'");
            out.success = r.statusCode() / 100 == 2 && !loginRedirect && !loginBody;
        } catch (Exception e) {
            out.status = 0;
            out.success = false;
        }
        return out;
    }

    private static Map<String, Object> detectedMap(WebConnector c,
                                                   com.omni.framework.ext.crawler.SessionState s, CredVerify v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("authMode", c.authMode);
        m.put("loginType", c.loginType);
        m.put("loginUrl", c.loginUrl);
        m.put("tokenField", c.tokenField);
        m.put("keyPlacement", c.keyPlacement);
        m.put("keyName", c.keyName);
        m.put("keyPrefix", c.keyPrefix);
        m.put("keyMasked", mask(c.key));
        m.put("cookieCount", c.cookieMap().size());
        m.put("cookieNames", new ArrayList<>(c.cookieMap().keySet()));
        m.put("headerNames", c.headers == null ? new ArrayList<String>() :
                c.headers.stream().filter(p -> p != null && p.enabled && p.name != null)
                        .map(p -> p.name).collect(java.util.stream.Collectors.toList()));
        m.put("needsInfo", v.needsInfo);
        m.put("loginMessage", s.message);
        return m;
    }

    private static List<String> missingInfo(WebConnector c) {
        List<String> miss = new ArrayList<>();
        if (isBlank(c.ip) && isBlank(c.address) && isBlank(c.homeUrl)) miss.add("IP / 根路径 / 首页地址");
        if (isBlank(c.loginUrl)) miss.add("登录地址（可点「智能探测」自动发现）");
        if (isBlank(c.loginUsername)) miss.add("登录账号");
        if (isBlank(c.loginPassword)) miss.add("登录密码");
        return miss;
    }

    /** 智能探测：只发现登录地址 / 接口 / 认证方式，不做登录 */
    public Map<String, Object> probe(String url,
                                     List<com.omni.business.assistance.transfer.model.TransferConfig.Param> headers,
                                     int timeoutSeconds) {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            com.omni.framework.ext.crawler.AuthProbe.Result r = com.omni.framework.ext.crawler.AuthProbe.probe(
                    url, toCrawlHeaders(headers), timeoutSeconds, true);
            resp.put("success", true);
            resp.put("probe", r.toMap());
        } catch (Exception e) {
            resp.put("success", false);
            resp.put("error", brief(e));
        }
        return resp;
    }

    private static WebConnector copyOf(WebConnector input) {
        WebConnector c = new WebConnector();
        c.id = input.id;
        c.name = input.name;
        c.ip = input.ip;
        c.port = input.port;
        c.address = input.address;
        c.homeUrl = input.homeUrl;
        c.loginUrl = input.loginUrl;
        c.loginUsername = input.loginUsername;
        c.loginPassword = input.plainLoginPassword();
        c.tokenField = input.tokenField;
        c.keyPlacement = input.keyPlacement;
        c.keyName = input.keyName;
        c.keyPrefix = input.keyPrefix;
        c.key = input.key;
        c.loginType = input.loginType;
        c.authMode = input.authMode;
        c.cookieHeader = input.plainCookieHeader();
        c.headers = input.headers == null ? new ArrayList<>() : new ArrayList<>(input.headers);
        return c;
    }

    private static List<com.omni.framework.ext.crawler.CrawlOptions.Header> toCrawlHeaders(
            List<com.omni.business.assistance.transfer.model.TransferConfig.Param> headers) {
        List<com.omni.framework.ext.crawler.CrawlOptions.Header> out = new ArrayList<>();
        if (headers == null) return out;
        for (com.omni.business.assistance.transfer.model.TransferConfig.Param p : headers) {
            if (p == null || !p.enabled || isBlank(p.name)) continue;
            out.add(new com.omni.framework.ext.crawler.CrawlOptions.Header(p.name.trim(), p.value));
        }
        return out;
    }

    private static String joinCookies(Map<String, String> cookies) {
        if (cookies == null || cookies.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue() == null ? "" : e.getValue());
        }
        return sb.toString();
    }

    /** 从 Cookie 集合中挑最像会话凭证的那个 */
    private static String pickSessionCookie(Map<String, String> map) {
        if (map == null || map.isEmpty()) return null;
        String[] preferred = {"JSESSIONID", "SESSIONID", "SESSION", "sid", "token", "access_token", "auth"};
        for (String p : preferred) {
            for (String k : map.keySet()) {
                if (k.equalsIgnoreCase(p)) return k;
            }
        }
        for (String k : map.keySet()) {
            if (k.matches("(?i).*(session|token|auth|sid).*")) return k;
        }
        return map.keySet().iterator().next();
    }

    private static Map<String, String> mergeCookies(Map<String, String> a, Map<String, String> b) {
        Map<String, String> out = new LinkedHashMap<>();
        if (a != null) out.putAll(a);
        if (b != null) out.putAll(b);
        return out;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    /** 把连接器 key 注入到配置（供下载/上传执行使用） */
    public void applyKey(WebConnector c, Object downloadCfg, Object uploadCfg) {
        if (c == null || c.key == null || c.key.trim().isEmpty()) return;
        if (downloadCfg instanceof com.omni.business.assistance.transfer.model.TransferConfig.Download) {
            com.omni.business.assistance.transfer.model.TransferConfig.Download d =
                    (com.omni.business.assistance.transfer.model.TransferConfig.Download) downloadCfg;
            d.token = c.key;
            d.tokenPlacement = c.keyPlacement;
            d.tokenName = c.keyName;
            d.tokenPrefix = c.keyPrefix;
        }
        if (uploadCfg instanceof com.omni.business.assistance.transfer.model.TransferConfig.Upload) {
            com.omni.business.assistance.transfer.model.TransferConfig.Upload u =
                    (com.omni.business.assistance.transfer.model.TransferConfig.Upload) uploadCfg;
            u.token = c.key;
            u.tokenPlacement = c.keyPlacement;
            u.tokenName = c.keyName;
            u.tokenPrefix = c.keyPrefix;
        }
    }

    private synchronized void persist() {
        try {
            Files.createDirectories(baseDir);
            Path tmp = baseDir.resolve("connectors.json.tmp");
            MAPPER.writeValue(tmp.toFile(), new ArrayList<>(connectors));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.warn("保存连接器失败: {}", e.getMessage());
        }
    }

    /** 应用识别导入的请求头（跳过 Content-Length 等运行时决定项） */
    private static void applyHeaders(HttpRequest.Builder b, List<com.omni.business.assistance.transfer.model.TransferConfig.Param> headers) {
        if (headers == null) return;
        Set<String> seen = new HashSet<>();
        for (com.omni.business.assistance.transfer.model.TransferConfig.Param p : headers) {
            if (p == null || !p.enabled || p.name == null || p.name.trim().isEmpty()) continue;
            String name = p.name.trim();
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.equals("content-length") || lower.equals("host") || lower.equals("connection")
                    || lower.equals("accept-encoding") || lower.equals("transfer-encoding") || lower.equals("expect")) continue;
            if (!seen.add(lower)) continue;
            b.setHeader(name, p.value == null ? "" : p.value);
        }
    }

    private static String quote(String s) {
        if (s == null) return "\"\"";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String extractToken(String body, String field) {
        try {
            com.fasterxml.jackson.databind.JsonNode root = MAPPER.readTree(body);
            String path = (field == null || field.trim().isEmpty()) ? "token" : field.trim();
            com.fasterxml.jackson.databind.JsonNode node = root;
            for (String seg : path.split("\\.")) {
                if (node == null) break;
                node = node.get(seg);
            }
            if (node != null && !node.isNull()) {
                String v = node.asText();
                if (v != null && !v.isEmpty()) return v;
            }
        } catch (Exception ignored) {
        }
        Matcher m = Pattern.compile("\"(?:token|access_token|accessToken|jwt|key)\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
        return m.find() ? m.group(1) : null;
    }

    private static String mask(String s) {
        if (s == null) return "";
        return s.length() <= 8 ? s : s.substring(0, 4) + "***" + s.substring(s.length() - 4);
    }

    private static String snippet(String s) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 300 ? t.substring(0, 300) : t;
    }

    private static String brief(Exception e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) m = e.getClass().getSimpleName();
        return m.length() > 300 ? m.substring(0, 300) : m;
    }
}
