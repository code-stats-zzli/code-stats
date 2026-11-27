package com.omni.business.assistance.transfer.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.framework.spring.annotation.Service;

import java.io.*;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTTP 传输：带 token 下载、401/失败自动登录换 token 重试、multipart 上传。
 */
@Service
public class HttpTransferService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /** 下载结果 */
    public static class Downloaded {
        public Path file;
        public String fileName;
        public long size;
        public int status;
        public boolean relogined;
        public String message;
        public long totalBytes;
    }

    /** 传输进度回调（用于执行实例实时显示字节数 / 网速） */
    public interface ProgressListener {
        void onProgress(long done, long total, double speedBps);
    }

    /** 下载到指定目录（不带进度回调） */
    public Downloaded download(TransferConfig.Download cfg, Path targetDir) throws IOException {
        return download(cfg, targetDir, null);
    }

    /** 下载到指定目录（带进度回调） */
    public Downloaded download(TransferConfig.Download cfg, Path targetDir, ProgressListener listener) throws IOException {
        if (cfg.url == null || cfg.url.trim().isEmpty()) throw new IOException("未配置下载地址");
        Files.createDirectories(targetDir);
        String url = fillDate(cfg.url.trim(), cfg.timeFormat);
        Downloaded result = new Downloaded();

        HttpResponse<InputStream> resp = sendDownload(url, cfg);
        if (needLogin(resp.statusCode()) && hasLogin(cfg.loginUrl)) {
            String token = login(cfg.loginUrl, cfg.loginUsername, cfg.loginPassword, cfg.loginTokenField);
            if (token != null && !token.isEmpty()) {
                cfg.token = token;
                result.relogined = true;
                resp = sendDownload(url, cfg);
            }
        }
        result.status = resp.statusCode();
        if (resp.statusCode() / 100 != 2) {
            String body = readSnippet(resp.body());
            throw new IOException("下载失败 HTTP " + resp.statusCode() + (body.isEmpty() ? "" : "：" + body));
        }

        String fileName = cfg.filename != null && !cfg.filename.trim().isEmpty()
                ? cfg.filename.trim()
                : fileNameFrom(resp, url);
        fileName = sanitize(fileName);
        Path target = unique(targetDir.resolve(fileName));
        long contentLength = resp.headers().firstValueAsLong("Content-Length").orElse(-1L);
        result.totalBytes = contentLength > 0 ? contentLength : 0;
        long t0 = System.currentTimeMillis();
        try (InputStream in = resp.body(); OutputStream out = new BufferedOutputStream(Files.newOutputStream(target), 128 * 1024)) {
            byte[] buf = new byte[128 * 1024];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
                if (listener != null) {
                    long ms = Math.max(1, System.currentTimeMillis() - t0);
                    listener.onProgress(total, result.totalBytes, total * 1000.0 / ms);
                }
            }
            result.size = total;
        }
        result.file = target;
        result.fileName = target.getFileName().toString();
        result.message = "已保存 " + result.fileName + " (" + human(result.size) + ")";
        return result;
    }

    /** HTTP multipart 上传（无进度回调） */
    public String upload(Path file, TransferConfig.Upload cfg) throws IOException {
        return upload(file, cfg, null);
    }

    /** HTTP multipart 上传；401 自动登录重试一次；带进度回调 */
    public String upload(Path file, TransferConfig.Upload cfg, ProgressListener listener) throws IOException {
        if (cfg.url == null || cfg.url.trim().isEmpty()) throw new IOException("未配置上传地址");
        boolean inBody = bodyPlacement(cfg.paramPlacement);
        List<TransferConfig.Param> params = inBody ? activeParams(cfg.params) : new ArrayList<>();
        MultipartBody body = buildMultipart(file, cfg.fileField == null ? "file" : cfg.fileField, params);
        long total = 0;
        try { total = Files.size(file); } catch (Exception ignored) {}
        long t0 = System.currentTimeMillis();
        if (listener != null) listener.onProgress(0, total, 0);
        try {
            HttpResponse<String> resp = sendUpload(cfg.url.trim(), body, cfg);
            if (needLogin(resp.statusCode()) && hasLogin(cfg.loginUrl)) {
                String token = login(cfg.loginUrl, cfg.loginUsername, cfg.loginPassword, cfg.loginTokenField);
                if (token != null && !token.isEmpty()) {
                    cfg.token = token;
                    resp = sendUpload(cfg.url.trim(), body, cfg);
                }
            }
            if (resp.statusCode() / 100 != 2) {
                throw new IOException("上传失败 HTTP " + resp.statusCode() + "：" + snippet(resp.body()));
            }
            if (listener != null) {
                long ms = Math.max(1, System.currentTimeMillis() - t0);
                listener.onProgress(total, total, total * 1000.0 / ms);
            }
            return snippet(resp.body());
        } finally {
            Files.deleteIfExists(body.file);
        }
    }

    /** 登录换取 token；支持 token / data.token 字段路径 */
    public String login(String loginUrl, String username, String password, String tokenField) throws IOException {
        if (loginUrl == null || loginUrl.trim().isEmpty()) throw new IOException("未配置登录地址");
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("username", username == null ? "" : username);
        payload.put("password", password == null ? "" : password);
        String json = MAPPER.writeValueAsString(payload);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(loginUrl.trim()))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp;
        try {
            resp = CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("登录请求被中断");
        }
        if (resp.statusCode() / 100 != 2) {
            throw new IOException("登录失败 HTTP " + resp.statusCode() + "：" + snippet(resp.body()));
        }
        String token = extractToken(resp.body(), tokenField);
        if (token == null || token.isEmpty()) throw new IOException("登录成功但未解析到 token，请检查 token 字段名");
        return token;
    }

    private HttpResponse<InputStream> sendDownload(String url, TransferConfig.Download cfg) throws IOException {
        String method = normMethod(cfg.method, "GET");
        List<TransferConfig.Param> params = activeParams(cfg.params);
        boolean inBody = bodyPlacement(cfg.paramPlacement);
        String finalUrl = inBody ? url : appendQuery(url, params);

        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create(finalUrl))
                .timeout(Duration.ofMinutes(10))
                .setHeader("User-Agent", "CodeStats-Transfer/1.0")
                .setHeader("Accept", "*/*");
        applyHeaders(b, cfg.headers, cfg.tokenPlacement, null);

        String bodyStr = null;
        if (cfg.bodyRaw != null && !cfg.bodyRaw.trim().isEmpty()) {
            bodyStr = cfg.bodyRaw;
        } else if (inBody && !params.isEmpty()) {
            if ("form".equalsIgnoreCase(cfg.bodyType)) {
                bodyStr = formEncode(params);
                if (findHeader(cfg.headers, "Content-Type") == null) {
                    b.setHeader("Content-Type", "application/x-www-form-urlencoded; charset=utf-8");
                }
            } else {
                bodyStr = paramsToJson(params);
                if (bodyStr != null && findHeader(cfg.headers, "Content-Type") == null) {
                    b.setHeader("Content-Type", "application/json; charset=utf-8");
                }
            }
        }
        if (bodyStr != null) {
            b.method(method, HttpRequest.BodyPublishers.ofString(bodyStr, StandardCharsets.UTF_8));
        } else {
            // 没有参数体时保持空 body；method() 同时支持 GET / POST
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        applyAuth(b, cfg.tokenPlacement, cfg.tokenName, cfg.tokenPrefix, cfg.token);
        try {
            return CLIENT.send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("下载请求被中断");
        }
    }

    private HttpResponse<String> sendUpload(String url, MultipartBody body, TransferConfig.Upload cfg) throws IOException {
        String method = normMethod(cfg.method, "POST");
        String finalUrl = bodyPlacement(cfg.paramPlacement)
                ? url : appendQuery(url, activeParams(cfg.params));
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create(finalUrl))
                .timeout(Duration.ofMinutes(10))
                .setHeader("Content-Type", "multipart/form-data; boundary=" + body.boundary)
                .setHeader("Accept", "*/*")
                .method(method, HttpRequest.BodyPublishers.ofFile(body.file));
        applyHeaders(b, cfg.headers, cfg.tokenPlacement, "content-type");
        applyAuth(b, cfg.tokenPlacement, cfg.tokenName, cfg.tokenPrefix, cfg.token);
        try {
            return CLIENT.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("上传请求被中断");
        }
    }

    private static class MultipartBody {
        Path file;
        String boundary;
        MultipartBody(Path file, String boundary) { this.file = file; this.boundary = boundary; }
    }

    /** 构造 multipart 请求体到临时文件（大文件不占内存）；请求参数作为普通表单字段一并写入 */
    private MultipartBody buildMultipart(Path file, String field, List<TransferConfig.Param> params) throws IOException {
        String boundary = "----CodeStats" + Long.toHexString(System.nanoTime());
        String fileName = file.getFileName().toString();
        String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8.name()).replace("+", "%20");
        Path tmp = Files.createTempFile("dm-upload-", ".multipart");
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(tmp), 128 * 1024)) {
            // 请求参数默认写入请求体：multipart 的每个文本 field 就是一个参数
            for (TransferConfig.Param p : params) {
                String name = p.name.replace("\"", "_");
                String part = "--" + boundary + "\r\n"
                        + "Content-Disposition: form-data; name=\"" + name + "\"\r\n"
                        + "Content-Type: text/plain; charset=utf-8\r\n\r\n"
                        + (p.value == null ? "" : p.value) + "\r\n";
                out.write(part.getBytes(StandardCharsets.UTF_8));
            }
            String head = "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"" + field + "\"; filename=\"" + fileName.replace("\"", "_") + "\"; filename*=UTF-8''" + encoded + "\r\n"
                    + "Content-Type: application/octet-stream\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.UTF_8));
            Files.copy(file, out);
            out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        }
        return new MultipartBody(tmp, boundary);
    }

    // ==================== 请求方式与参数 ====================

    /** GET / POST 归一化，非法值回退默认 */
    private static String normMethod(String raw, String def) {
        if (raw == null || raw.trim().isEmpty()) return def;
        String m = raw.trim().toUpperCase();
        return ("GET".equals(m) || "POST".equals(m)) ? m : def;
    }

    /** 参数位置：默认 body；仅显式 query 时拼到 URL */
    private static boolean bodyPlacement(String raw) {
        return raw == null || !"query".equalsIgnoreCase(raw.trim());
    }

    /** 取启用且参数名非空的参数 */
    private static List<TransferConfig.Param> activeParams(List<TransferConfig.Param> params) {
        List<TransferConfig.Param> out = new ArrayList<>();
        if (params == null) return out;
        for (TransferConfig.Param p : params) {
            if (p == null || !p.enabled || p.name == null || p.name.trim().isEmpty()) continue;
            out.add(p);
        }
        return out;
    }

    /** 参数写入请求体：JSON object；无有效参数返回 null（表示不带 body） */
    private static String paramsToJson(List<TransferConfig.Param> params) {
        if (params == null || params.isEmpty()) return null;
        ObjectNode node = MAPPER.createObjectNode();
        for (TransferConfig.Param p : params) {
            node.put(p.name.trim(), p.value == null ? "" : p.value);
        }
        try {
            return MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            return null;
        }
    }

    /** 参数拼到 URL 查询串（保留已有 query 与 fragment） */
    private static String appendQuery(String url, List<TransferConfig.Param> params) {
        if (params == null || params.isEmpty()) return url;
        StringBuilder sb = new StringBuilder(url == null ? "" : url);
        String fragment = "";
        int hash = sb.indexOf("#");
        if (hash >= 0) {
            fragment = sb.substring(hash);
            sb.setLength(hash);
        }
        char sep = sb.indexOf("?") >= 0 ? '&' : '?';
        for (TransferConfig.Param p : params) {
            sb.append(sep).append(enc(p.name.trim())).append('=')
                    .append(enc(p.value == null ? "" : p.value));
            sep = '&';
        }
        return sb.append(fragment).toString();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** 导入的请求头中这些由运行时决定，不能沿用 */
    private static final Set<String> SKIP_HEADERS = new HashSet<>(Arrays.asList(
            "content-length", "host", "connection", "accept-encoding", "transfer-encoding", "expect"));

    /** 应用从 curl / HAR / Postman 识别出的额外请求头；同名只保留一个 */
    private void applyHeaders(HttpRequest.Builder b, List<TransferConfig.Param> headers,
                              String tokenPlacement, String skipLowerName) {
        if (headers == null) return;
        Set<String> seen = new HashSet<>();
        for (TransferConfig.Param p : headers) {
            if (p == null || !p.enabled || p.name == null || p.name.trim().isEmpty()) continue;
            String name = p.name.trim();
            String lower = name.toLowerCase(Locale.ROOT);
            if (SKIP_HEADERS.contains(lower)) continue;
            if (skipLowerName != null && skipLowerName.equals(lower)) continue;
            if ("cookie".equals(lower) && "cookie".equalsIgnoreCase(tokenPlacement)) continue;
            if (!seen.add(lower)) continue;
            b.setHeader(name, p.value == null ? "" : p.value);
        }
    }

    private static String findHeader(List<TransferConfig.Param> headers, String name) {
        if (headers == null || name == null) return null;
        for (TransferConfig.Param p : headers) {
            if (p != null && p.enabled && p.name != null && name.equalsIgnoreCase(p.name.trim())) return p.value;
        }
        return null;
    }

    /** form-urlencoded 请求体 */
    private static String formEncode(List<TransferConfig.Param> params) {
        StringBuilder sb = new StringBuilder();
        for (TransferConfig.Param p : params) {
            if (sb.length() > 0) sb.append('&');
            sb.append(enc(p.name.trim())).append('=').append(enc(p.value == null ? "" : p.value));
        }
        return sb.toString();
    }

    private void applyAuth(HttpRequest.Builder b, String placement, String name, String prefix, String token) {
        if (token == null || token.trim().isEmpty()) return;
        String n = (name == null || name.trim().isEmpty()) ? "Authorization" : name.trim();
        if ("cookie".equalsIgnoreCase(placement)) {
            b.setHeader("Cookie", n + "=" + token.trim());
        } else {
            String p = prefix == null ? "" : prefix;
            b.setHeader(n, p + token.trim());
        }
    }

    private boolean needLogin(int status) {
        return status == 401 || status == 403;
    }

    private boolean hasLogin(String url) {
        return url != null && !url.trim().isEmpty();
    }

    /** 从登录响应中提取 token：先按字段路径，再正则兜底 */
    private String extractToken(String body, String field) {
        try {
            JsonNode root = MAPPER.readTree(body);
            String path = (field == null || field.trim().isEmpty()) ? "token" : field.trim();
            JsonNode node = root;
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
        Matcher m = Pattern.compile("\"(?:token|access_token|accessToken|jwt)\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
        return m.find() ? m.group(1) : null;
    }

    /** 从 Content-Disposition / URL 推断文件名 */
    private String fileNameFrom(HttpResponse<?> resp, String url) {
        String cd = resp.headers().firstValue("Content-Disposition").orElse("");
        if (!cd.isEmpty()) {
            Matcher star = Pattern.compile("filename\\*=UTF-8''([^;]+)", Pattern.CASE_INSENSITIVE).matcher(cd);
            if (star.find()) {
                try {
                    return java.net.URLDecoder.decode(star.group(1), StandardCharsets.UTF_8.name());
                } catch (Exception ignored) {
                }
            }
            Matcher plain = Pattern.compile("filename=\"?([^\";]+)\"?", Pattern.CASE_INSENSITIVE).matcher(cd);
            if (plain.find()) return plain.group(1);
        }
        String path = URI.create(url).getPath();
        if (path != null && path.lastIndexOf('/') >= 0 && path.lastIndexOf('/') < path.length() - 1) {
            String name = path.substring(path.lastIndexOf('/') + 1);
            if (!name.isEmpty()) return name;
        }
        return "download-" + System.currentTimeMillis() + ".bin";
    }

    private String fillDate(String url, String timeFormat) {
        if (!url.contains("{date}")) return url;
        String fmt = (timeFormat == null || timeFormat.trim().isEmpty()) ? "yyyyMMdd-HHmmss" : timeFormat.trim();
        String value;
        try {
            value = new java.text.SimpleDateFormat(fmt).format(new java.util.Date());
        } catch (Exception e) {
            value = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date());
        }
        return url.replace("{date}", value);
    }

    private String sanitize(String name) {
        String n = name.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").trim();
        if (n.isEmpty() || ".".equals(n) || "..".equals(n)) n = "download-" + System.currentTimeMillis() + ".bin";
        return n.length() > 180 ? n.substring(n.length() - 180) : n;
    }

    private Path unique(Path p) {
        if (!Files.exists(p)) return p;
        String name = p.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        int i = 1;
        Path c;
        do { c = p.resolveSibling(base + "-" + i + ext); i++; } while (Files.exists(c));
        return c;
    }

    private String readSnippet(InputStream in) {
        try (InputStream i = in) {
            byte[] buf = new byte[512];
            int n = i.read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
        } catch (IOException e) {
            return "";
        }
    }

    private String snippet(String s) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 300 ? t.substring(0, 300) : t;
    }

    private String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1f MB", bytes / 1048576.0);
        return String.format("%.2f GB", bytes / 1073741824.0);
    }
}
