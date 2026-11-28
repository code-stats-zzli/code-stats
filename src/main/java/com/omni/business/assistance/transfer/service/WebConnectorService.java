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
                && !com.omni.framework.crypto.CryptoKeyStore.isEncrypted(c.loginPassword)) {
            c.loginPassword = com.omni.framework.crypto.CryptoKeyStore.sm4Encrypt(c.loginPassword);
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

    /** 测试连接：访问登录地址拿 key；没有登录地址时访问基础地址判活 */
    public synchronized Map<String, Object> test(WebConnector input) {
        Map<String, Object> resp = new LinkedHashMap<>();
        if (input == null) {
            resp.put("success", false);
            resp.put("error", "连接器为空");
            return resp;
        }
        WebConnector c = new WebConnector();
        // 复制字段（不改动原对象，测试成功后再由用户保存）
        c.id = input.id;
        c.name = input.name;
        c.ip = input.ip;
        c.port = input.port;
        c.address = input.address;
        c.loginUrl = input.loginUrl;
        c.loginUsername = input.loginUsername;
        c.loginPassword = input.plainLoginPassword();
        c.tokenField = input.tokenField;
        c.keyPlacement = input.keyPlacement;
        c.keyName = input.keyName;
        c.keyPrefix = input.keyPrefix;
        if (input.headers != null) {
            c.headers = new ArrayList<>(input.headers);
        } else {
            c.headers = new ArrayList<>();
        }

        long begin = System.currentTimeMillis();
        try {
            String login = c.loginUrl == null ? "" : c.loginUrl.trim();
            if (!login.isEmpty()) {
                String url = c.fullUrl(login);
                HttpRequest.Builder b = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(20))
                        .setHeader("Accept", "application/json")
                        .setHeader("Content-Type", "application/json; charset=utf-8")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                "{\"username\":" + quote(c.loginUsername) + ",\"password\":" + quote(c.loginPassword) + "}",
                                StandardCharsets.UTF_8));
                applyHeaders(b, c.headers);
                HttpResponse<String> r = CLIENT.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (r.statusCode() / 100 != 2) {
                    throw new IOException("登录失败 HTTP " + r.statusCode() + "：" + snippet(r.body()));
                }
                String key = extractToken(r.body(), c.tokenField);
                if (key == null || key.isEmpty()) throw new IOException("登录成功但未解析到 key，请检查 token 字段路径");
                c.key = key;
                c.lastTestMessage = "登录成功，已获取 key（" + mask(key) + "）";
                resp.put("key", key);
            } else {
                String url = c.baseUrl();
                if (url.isEmpty()) throw new IOException("未配置 IP / 地址 / 登录地址");
                HttpRequest r = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(15))
                        .header("Accept", "*/*")
                        .GET().build();
                HttpResponse<String> res = CLIENT.send(r, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() / 100 != 2) throw new IOException("访问失败 HTTP " + res.statusCode());
                c.lastTestMessage = "连接成功 HTTP " + res.statusCode();
            }
            c.lastTestAt = System.currentTimeMillis();
            resp.put("success", true);
            resp.put("connector", c);
            resp.put("elapsedMs", System.currentTimeMillis() - begin);
            resp.put("message", c.lastTestMessage);
        } catch (Exception e) {
            resp.put("success", false);
            resp.put("error", "测试失败: " + brief(e));
            resp.put("elapsedMs", System.currentTimeMillis() - begin);
        }
        return resp;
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
