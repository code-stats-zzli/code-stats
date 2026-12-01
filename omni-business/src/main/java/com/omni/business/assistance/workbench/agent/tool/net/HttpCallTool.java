package com.omni.business.assistance.workbench.agent.tool.net;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** HTTP 请求：直接发送 HTTP GET/POST 请求到任意 URL，设置 headers/body，返回状态码与响应体 */
@Component
public class HttpCallTool implements AgentTool {

    @Override
    public String name() { return "http_call"; }

    @Override
    public String label() { return "HTTP请求"; }

    @Override
    public String group() { return "net"; }

    @Override
    public String description() {
        return "[网络与API]直接发送 HTTP GET/POST 请求到任意 URL，设置 headers/body，返回状态码与响应体；适合调用外部 REST API、测试接口（不受系统 API 注册限制）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("url", Map.of("type", "string", "description", "请求完整 URL"));
        props.put("method", Map.of("type", "string", "description", "GET(默认) / POST / PUT / DELETE"));
        props.put("headers", Map.of("type", "object", "description", "请求头 Map，如 {\"Authorization\":\"Bearer xxx\"}"));
        props.put("body", Map.of("type", "string", "description", "POST/PUT 的请求体（文本）"));
        props.put("contentType", Map.of("type", "string", "description", "Content-Type，缺省 application/json"));
        props.put("timeoutMs", Map.of("type", "string", "description", "超时毫秒（默认 10000）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("url"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String url = AgentToolRegistry.str(args, "url");
        if (url == null || url.isEmpty()) return AgentToolResult.fail("缺少 url 参数");
        String method = AgentToolRegistry.str(args, "method");
        if (method == null || method.isEmpty()) method = "GET";
        String body = AgentToolRegistry.str(args, "body");
        String contentType = AgentToolRegistry.str(args, "contentType");
        if (contentType == null || contentType.isEmpty()) contentType = "application/json";
        int timeout = 10000;
        String ts = AgentToolRegistry.str(args, "timeoutMs");
        if (ts != null && !ts.trim().isEmpty()) {
            try { timeout = Integer.parseInt(ts.trim()); } catch (Exception ignored) {}
        }
        try {
            java.net.HttpURLConnection conn =
                    (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            conn.setRequestMethod(method.toUpperCase(Locale.ROOT));
            conn.setConnectTimeout(timeout);
            conn.setReadTimeout(timeout);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 OmniCode-Agent");
            Object headers = args.get("headers");
            if (headers instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) headers).entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        conn.setRequestProperty(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                    }
                }
            }
            if (!"GET".equalsIgnoreCase(method) && !"DELETE".equalsIgnoreCase(method)) {
                if (body != null) {
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", contentType);
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(body.getBytes(StandardCharsets.UTF_8));
                    }
                }
            }
            int code = conn.getResponseCode();
            String resp;
            try (InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream()) {
                if (in == null) {
                    resp = "";
                } else {
                    byte[] buf = new byte[16384];
                    int read;
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    while ((read = in.read(buf)) > 0) bo.write(buf, 0, read);
                    resp = new String(bo.toByteArray(), StandardCharsets.UTF_8);
                }
            }
            String out = "HTTP " + code + "\n" + AgentToolRegistry.truncate(resp, 200000);
            AgentToolResult r = new AgentToolResult();
            r.output = out;
            r.success = code < 400;
            if (!r.success) r.error = "HTTP " + code;
            return r;
        } catch (Exception e) {
            return AgentToolResult.fail("HTTP 请求失败: " + e.getMessage());
        }
    }
}
