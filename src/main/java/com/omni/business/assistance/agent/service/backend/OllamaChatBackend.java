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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

@Component
public class OllamaChatBackend implements ChatBackend {
    private static final Logger log = LoggerFactory.getLogger(OllamaChatBackend.class);

    private final String ollamaUrl;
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
