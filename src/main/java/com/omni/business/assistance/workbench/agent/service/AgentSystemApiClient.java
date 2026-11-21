package com.omni.business.assistance.workbench.agent.service;

import com.omni.framework.spring.annotation.Service;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统内部接口调用器：把 Agent 的函数调用落到「本系统自己的真实方法」上。
 *
 * <p>不给模型提供通用外网/常用工具；每个系统 API 函数最终都由这里按
 * {@code http://127.0.0.1:<server.port><context.path><真实 path>} 回调本系统
 * 的 Controller，走的就是系统里那一段真实业务方法。参数映射遵循 swag 扫描出的
 * path / query / body 契约。</p>
 *
 * <p>独立成服务是为了可注入、可替换（测试里放一个本地桩服务器即可验证），
 * 并且统一超时、路径变量替换、递归接口拦截。</p>
 */
@Service
public class AgentSystemApiClient {

    /** 结果（与 manifest 层解耦，避免依赖框架 DTO） */
    public static final class Result {
        public boolean ok;
        public int status;
        public String body = "";
        public String error = "";
    }

    /** 禁止回调的接口：会造成自递归/长连接，Agent 不应调用 */
    private static final String[] DENY = {
            "/agent/function-loop", "/agent/loop", "/agent/stream", "/agent/plan"
    };

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    /** 供测试注入的基址，为空则根据配置计算 */
    private String baseOverride = "";

    public void setBaseOverride(String base) {
        this.baseOverride = base == null ? "" : base;
    }

    public boolean isDenied(String path) {
        if (path == null) return true;
        String p = path.toLowerCase();
        for (String d : DENY) if (p.contains(d)) return true;
        return false;
    }

    /** 调用本系统接口。path 可含 {var} 路径变量，args 提供变量与 query/body 参数。 */
    public Result call(String method, String path, Map<String, Object> args) {
        Result r = new Result();
        if (isDenied(path)) {
            r.error = "该接口不允许 Agent 回调（递归/流式接口）";
            return r;
        }
        String m = method == null || method.trim().isEmpty() ? "GET" : method.trim().toUpperCase();
        Map<String, Object> params = args == null ? new LinkedHashMap<>() : new LinkedHashMap<>(args);
        try {
            String realPath = substitute(path, params);
            String url = base() + ensureLeadingSlash(realPath);
            boolean query = "GET".equals(m) || "DELETE".equals(m);
            HttpRequest.Builder b;
            if (query) {
                String qs = queryString(params);
                if (!qs.isEmpty()) url += (url.contains("?") ? "&" : "?") + qs;
                b = HttpRequest.newBuilder(URI.create(url)).timeout(timeout()).method(m,
                        HttpRequest.BodyPublishers.noBody());
            } else {
                String body = bodyOf(params);
                b = HttpRequest.newBuilder(URI.create(url)).timeout(timeout())
                        .header("Content-Type", "application/json; charset=utf-8")
                        .method(m, HttpRequest.BodyPublishers.ofString(body));
            }
            HttpResponse<String> resp = http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            r.status = resp.statusCode();
            r.body = resp.body() == null ? "" : resp.body();
            r.ok = r.status >= 200 && r.status < 300;
            if (!r.ok) r.error = "HTTP " + r.status;
        } catch (Exception e) {
            r.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        return r;
    }

    private String base() {
        if (baseOverride != null && !baseOverride.isEmpty()) {
            return baseOverride.endsWith("/") ? baseOverride.substring(0, baseOverride.length() - 1) : baseOverride;
        }
        String port = cfg("server.port", "28080");
        String ctx = cfg("context.path", "/omni");
        if (!ctx.isEmpty() && !ctx.startsWith("/")) ctx = "/" + ctx;
        if (ctx.endsWith("/")) ctx = ctx.substring(0, ctx.length() - 1);
        return "http://127.0.0.1:" + port + ctx;
    }

    private Duration timeout() {
        long s = 30;
        try { s = Long.parseLong(cfg("agent.systemapi.timeout.seconds", "30")); } catch (Exception ignore) {}
        if (s < 3) s = 3;
        if (s > 120) s = 120;
        return Duration.ofSeconds(s);
    }

    /** 替换 {var} 路径变量；用掉的变量从参数表移除 */
    public static String substitute(String path, Map<String, Object> params) {
        if (path == null) return "";
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < path.length()) {
            int open = path.indexOf('{', i);
            if (open < 0) { out.append(path, i, path.length()); break; }
            out.append(path, i, open);
            int close = path.indexOf('}', open + 1);
            if (close < 0) { out.append(path, open, path.length()); break; }
            String key = path.substring(open + 1, close).trim();
            Object v = params.remove(key);
            out.append(v == null ? "" : enc(String.valueOf(v)));
            i = close + 1;
        }
        return out.toString();
    }

    /** query 参数：保留特殊 key body 不进 query */
    static String queryString(Map<String, Object> params) {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Object> e : params.entrySet()) {
            if ("body".equals(e.getKey()) || e.getValue() == null) continue;
            parts.add(enc(e.getKey()) + "=" + enc(String.valueOf(e.getValue())));
        }
        return String.join("&", parts);
    }

    /** 非 GET：优先使用 body 字符串，否则把参数打包成 JSON 对象 */
    static String bodyOf(Map<String, Object> params) {
        Object raw = params.get("body");
        if (raw != null && !String.valueOf(raw).trim().isEmpty()) return String.valueOf(raw);
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : params.entrySet()) {
            if ("body".equals(e.getKey()) || e.getValue() == null) continue;
            if (!first) sb.append(',');
            sb.append('"').append(esc(e.getKey())).append("\":\"").append(esc(String.valueOf(e.getValue()))).append('"');
            first = false;
        }
        return sb.append('}').toString();
    }

    private static String ensureLeadingSlash(String p) {
        return p.startsWith("/") ? p : "/" + p;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '"') sb.append("\\\"");
            else if (c == '\\') sb.append("\\\\");
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else sb.append(c);
        }
        return sb.toString();
    }

    private static String cfg(String key, String def) {
        try {
            String v = com.omni.framework.spring.config.ConfigLoader.getProperty(key, def);
            return v == null || v.trim().isEmpty() ? def : v.trim();
        } catch (Exception e) { return def; }
    }
}
