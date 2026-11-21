package com.omni.business.assistance.agent.service.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Component;
import com.omni.framework.spring.config.ConfigLoader;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class OllamaChatBackend implements ChatBackend {
    private static final Logger log = LoggerFactory.getLogger(OllamaChatBackend.class);

    private String ollamaUrl;
    private final boolean thinkEnabled;
    private final int requestTimeoutSec;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public OllamaChatBackend() {
        this.ollamaUrl = ConfigLoader.getProperty("ollama.api.url", "http://localhost:11434/api/chat");
        this.thinkEnabled = Boolean.parseBoolean(
                ConfigLoader.getProperty("ollama.think.enabled", "true"));
        this.requestTimeoutSec = readInt("agent.model.timeout.seconds", 75);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        log.info("OllamaChatBackend 初始化: url={}, think={}, timeout={}s",
                ollamaUrl, thinkEnabled, requestTimeoutSec);
    }

    /** 测试/本地桩可覆盖 Ollama 地址；生产走 application.properties */
    public void setOllamaUrl(String url) {
        if (url != null && !url.trim().isEmpty()) this.ollamaUrl = url.trim();
    }

    private static int readInt(String key, int def) {
        try {
            String v = ConfigLoader.getProperty(key, "");
            if (v != null && !v.trim().isEmpty()) return Integer.parseInt(v.trim());
        } catch (Exception ignore) {}
        return def;
    }

    @Override
    public String getName() {
        return "ollama";
    }

    /** 统一构造请求体，注入 num_ctx 与 think 开关 */
    private Map<String, Object> buildRequest(String model, List<Map<String, String>> messages,
                                             double temperature, boolean stream, int contextWindow) {
        Map<String, Object> request = new HashMap<>();
        request.put("model", model != null ? model : "deepseek-r1:1.5b");
        request.put("messages", messages);
        request.put("stream", stream);
        Map<String, Object> options = new HashMap<>();
        options.put("temperature", temperature);
        if (contextWindow > 0) options.put("num_ctx", contextWindow);
        request.put("options", options);
        // Ollama 0.4.x：think=false 可关闭推理模型的 thinking 阶段，CPU 上提速数倍
        request.put("think", thinkEnabled);
        return request;
    }

    /**
     * 原生函数调用：把 function list 以 JSON Schema 交给 Ollama，解析 message.tool_calls。
     *
     * <p>1.5B 模型的结构化输出瓶颈在"找"不在"选"——用原生 tools 约束后，
     * 输出合法率接近 100%，且不需要模型自己记 JSON 格式。流式读取仍然保留，
     * content 片段实时回调；tool_calls 的 arguments 按 index 累加后一次性解析。</p>
     */
    @Override
    public ToolCallResult chatWithTools(String model, List<Map<String, Object>> messages,
                                        List<Map<String, Object>> tools, double temperature,
                                        String customUrl, String customKey, int contextWindow,
                                        Consumer<String> onToken, BooleanSupplier cancelled) throws Exception {
        return chatWithTools(model, messages, tools, temperature, customUrl, customKey,
                contextWindow, onToken, null, cancelled);
    }

    @Override
    public ToolCallResult chatWithTools(String model, List<Map<String, Object>> messages,
                                        List<Map<String, Object>> tools, double temperature,
                                        String customUrl, String customKey, int contextWindow,
                                        Consumer<String> onToken, Consumer<String> onProgress,
                                        BooleanSupplier cancelled) throws Exception {
        Map<String, Object> request = buildRequest(model, castMessages(messages), temperature, true, contextWindow);
        if (tools != null && !tools.isEmpty()) request.put("tools", tools);
        String json = objectMapper.writeValueAsString(request);
        StringBuilder content = new StringBuilder();
        List<String> names = new ArrayList<>();
        List<StringBuilder> argBuffers = new ArrayList<>();
        List<Map<String, Object>> directArgs = new ArrayList<>();
        long[] lastToolProgress = {0};
        String[] shownName = {""};

        // 心跳必须在 HTTP 请求之前启动：Ollama 可能到第一个 token 才发响应头，
        // 若等响应头到了再启动，等待阶段依然没有任何 SSE 事件。
        AtomicBoolean reading = new AtomicBoolean(true);
        ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ollama-agent-heartbeat");
            t.setDaemon(true);
            return t;
        });
        ScheduledFuture<?> hbTask = heartbeat.scheduleAtFixedRate(() -> {
            if (reading.get() && onProgress != null) onProgress.accept("[工具] 模型仍在生成，请稍候…");
        }, 3, 3, TimeUnit.SECONDS);
        try {
        HttpRequest httpReq = HttpRequest.newBuilder()
                .uri(URI.create(ollamaUrl))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(requestTimeoutSec))
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        HttpResponse<InputStream> response = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            String body = new String(response.body().readAllBytes(), StandardCharsets.UTF_8);
            // 模型/版本不支持 tools 时 Ollama 返回 400，交给上层退回分层路由，不要在这里伪装成功
            throw new IllegalStateException("Ollama tools 调用失败 " + response.statusCode()
                    + "：" + (body.length() > 300 ? body.substring(0, 300) : body));
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (cancelled != null && cancelled.getAsBoolean()) break;
                if (line.trim().isEmpty()) continue;
                JsonNode node;
                try {
                    node = objectMapper.readTree(line);
                } catch (Exception ignore) {
                    continue;
                }
                JsonNode msg = node.path("message");
                // thinking 片段实时推给前端（不进入最终答案）
                String thinking = msg.path("thinking").asText("");
                if (!thinking.isEmpty() && onProgress != null) onProgress.accept(thinking);
                String piece = msg.path("content").asText("");
                if (!piece.isEmpty()) {
                    content.append(piece);
                    if (onToken != null) onToken.accept(piece);
                }
                JsonNode calls = msg.path("tool_calls");
                if (calls.isArray()) {
                    for (JsonNode call : calls) {
                        int idx = Math.max(0, call.path("index").asInt(0));
                        while (names.size() <= idx) {
                            names.add("");
                            argBuffers.add(new StringBuilder());
                            directArgs.add(null);
                        }
                        JsonNode fn = call.path("function");
                        String nm = fn.path("name").asText("");
                        if (!nm.isEmpty()) {
                            names.set(idx, nm);
                            if (onProgress != null && !nm.equals(shownName[0])) {
                                onProgress.accept("[工具] 正在选择函数 " + nm);
                                shownName[0] = nm;
                                lastToolProgress[0] = System.currentTimeMillis();
                            }
                        }
                        JsonNode args = fn.path("arguments");
                        if (args.isObject()) {
                            Map<String, Object> parsed = new LinkedHashMap<>();
                            args.fields().forEachRemaining(e -> parsed.put(e.getKey(), asScalar(e.getValue())));
                            directArgs.set(idx, parsed);
                            if (onProgress != null && System.currentTimeMillis() - lastToolProgress[0] > 150) {
                                onProgress.accept("[工具] 正在填写参数 " + String.join(",", parsed.keySet()));
                                lastToolProgress[0] = System.currentTimeMillis();
                            }
                        } else {
                            String a = args.asText("");
                            if (!a.isEmpty()) {
                                argBuffers.get(idx).append(a);
                                if (onProgress != null && System.currentTimeMillis() - lastToolProgress[0] > 150) {
                                    String preview = argBuffers.get(idx).toString().replaceAll("\\s+", "");
                                    if (preview.length() > 160) preview = preview.substring(preview.length() - 160);
                                    onProgress.accept("[工具] 正在填写参数 " + preview);
                                    lastToolProgress[0] = System.currentTimeMillis();
                                }
                            }
                        }
                    }
                }
                if (node.path("done").asBoolean(false)) break;
            }
        }
        } finally {
            reading.set(false);
            hbTask.cancel(false);
            heartbeat.shutdownNow();
        }

        List<ToolCallResult.ToolCall> out = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            if (name == null || name.trim().isEmpty()) continue;
            Map<String, Object> args = directArgs.get(i);
            if (args == null) args = parseArgs(argBuffers.get(i).toString());
            out.add(new ToolCallResult.ToolCall(name.trim(), args));
        }
        return new ToolCallResult(content.toString(), out, true);
    }

    private static Object asScalar(JsonNode n) {
        if (n == null || n.isNull()) return "";
        if (n.isNumber()) return n.numberValue();
        if (n.isBoolean()) return n.booleanValue();
        if (n.isTextual()) return n.asText();
        return n.toString();
    }

    private static Map<String, Object> parseArgs(String raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        try {
            JsonNode n = new ObjectMapper().readTree(raw.trim());
            if (n.isObject()) n.fields().forEachRemaining(e -> out.put(e.getKey(), asScalar(e.getValue())));
        } catch (Exception ignore) {
            // 参数不是合法 JSON：留空，交给确定性校验层给出字段级拒绝，不在这里猜
        }
        return out;
    }

    /** Agent 的消息里带 tool 角色；转成 Ollama 能接受的 Map，内容保持不变 */
    @SuppressWarnings("unchecked")
    private static List<Map<String, String>> castMessages(List<Map<String, Object>> messages) {
        List<Map<String, String>> out = new ArrayList<>();
        if (messages == null) return out;
        for (Map<String, Object> m : messages) {
            Map<String, String> x = new LinkedHashMap<>();
            Object role = m.get("role");
            Object content = m.get("content");
            // Ollama 支持 role=tool，额外带 tool_name 标明函数名
            x.put("role", role == null ? "user" : String.valueOf(role));
            x.put("content", content == null ? "" : String.valueOf(content));
            Object toolName = m.get("tool_name");
            if (toolName != null && !String.valueOf(toolName).isEmpty()) {
                x.put("tool_name", String.valueOf(toolName));
            }
            out.add(x);
        }
        return out;
    }

    @Override
    public String chat(String model, List<Map<String, String>> messages, double temperature,
                       String customUrl, String customKey) throws Exception {
        Map<String, Object> request = buildRequest(model, messages, temperature, false, 0);
        String json = objectMapper.writeValueAsString(request);
        HttpRequest httpReq = HttpRequest.newBuilder()
                .uri(URI.create(ollamaUrl))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(requestTimeoutSec))
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        HttpResponse<String> response = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            return "Ollama 错误: " + response.statusCode();
        }
        JsonNode node = objectMapper.readTree(response.body());
        return node.path("message").path("content").asText();
    }

    @Override
    public void chatStream(String model, List<Map<String, String>> messages, double temperature,
                           String customUrl, String customKey, Consumer<String> onToken) throws Exception {
        chatStream(model, messages, temperature, customUrl, customKey, 0, onToken, null, null);
    }

    /** Agent 循环专用：注入 num_ctx，避免提示词超过模型默认窗口被静默截断 */
    @Override
    public void chatStream(String model, List<Map<String, String>> messages, double temperature,
                           String customUrl, String customKey, int contextWindow, Consumer<String> onToken) throws Exception {
        chatStream(model, messages, temperature, customUrl, customKey, contextWindow, onToken, null, null);
    }

    /**
     * 完整版本：thinking 心跳 + 取消检测。
     * Ollama 流式返回 NDJSON，每行 {"message":{"content":"...","thinking":"..."},"done":false}
     */
    @Override
    public void chatStream(String model, List<Map<String, String>> messages, double temperature,
                           String customUrl, String customKey, int contextWindow,
                           Consumer<String> onToken, Consumer<String> onHeartbeat,
                           BooleanSupplier cancelled) throws Exception {
        Map<String, Object> request = buildRequest(model, messages, temperature, true, contextWindow);
        String json = objectMapper.writeValueAsString(request);
        HttpRequest httpReq = HttpRequest.newBuilder()
                .uri(URI.create(ollamaUrl))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(requestTimeoutSec))
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        HttpResponse<InputStream> response = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            onToken.accept("Ollama 错误: " + response.statusCode());
            return;
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            boolean stopped = false;
            while ((line = reader.readLine()) != null) {
                if (cancelled != null && cancelled.getAsBoolean()) {
                    stopped = true;
                    break;
                }
                if (line.trim().isEmpty()) continue;
                try {
                    JsonNode node = objectMapper.readTree(line);
                    JsonNode msg = node.path("message");
                    // thinking 作为心跳推送（不进入最终答案），让前端显示"正在思考"
                    String thinking = msg.path("thinking").asText("");
                    if (!thinking.isEmpty() && onHeartbeat != null) onHeartbeat.accept(thinking);
                    String content = msg.path("content").asText("");
                    if (!content.isEmpty()) onToken.accept(content);
                    if (node.path("done").asBoolean(false)) break;
                } catch (Exception ignore) {
                    // 跳过无法解析的行
                }
            }
            if (stopped) log.info("Ollama 流式生成已被取消，提前中止读取");
        }
    }
}
