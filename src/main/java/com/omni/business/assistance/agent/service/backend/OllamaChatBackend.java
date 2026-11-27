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
import java.util.function.Consumer;

@Component
public class OllamaChatBackend implements ChatBackend, StreamingChatBackend {
    private static final Logger log = LoggerFactory.getLogger(OllamaChatBackend.class);

    private final String ollamaUrl;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public OllamaChatBackend() {
        this.ollamaUrl = ConfigLoader.getProperty("ollama.api.url", "http://localhost:11434/api/chat");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Override
    public String getName() {
        return "ollama";
    }

    @Override
    public void chatStream(String model, List<Map<String, String>> messages, double temperature,
                           String customUrl, String customKey,
                           Consumer<String> onReasoning,
                           Consumer<String> onContent) throws Exception {
        chatStreamInternal(model, messages, temperature, customUrl, customKey, onReasoning, onContent);
    }

    @Override
    public String chat(String model, List<Map<String, String>> messages, double temperature,
                       String customUrl, String customKey) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("model", "DeepSeek-V4-Flash-0731");
        request.put("messages", messages);
        request.put("stream", false);
        request.put("options", Map.of("temperature", temperature));

        String json = objectMapper.writeValueAsString(request);
        // customUrl 未显式指定时回退到 ollama.api.url（memory：默认思极智研网关 /v1/chat）
        String url = (customUrl == null || customUrl.isEmpty()) ? ollamaUrl : customUrl;
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(300))
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (customKey != null && !customKey.isEmpty()) {
            builder.header("Authorization", "Bearer " + customKey);
            builder.header("token", customKey);
        }
        HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            return "ollma: " + response.statusCode();
        }
        //JsonNode node = objectMapper.readTree();
        return extractResponse(response.body());
    }
    private String extractResponse(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node.has("choices")) {
                return node.path("choices").get(0).path("message").path("content").asText();
            }
            if (node.has("data")) {
                return node.path("data").path("choices").get(0).path("message").path("content").asText();
            }
            if (node.has("response")) {
                return node.get("response").asText();
            }
            return json;
        } catch (Exception e) {
            return json;
        }
    }

    /** 流式调用：思极智研 /v1/chatStream，SSE 读取（每事件 id/event/data 三行） */
    public void chatStreamInternal(String model, List<Map<String, String>> messages, double temperature,
                           String customUrl, String customKey,
                           Consumer<String> onReasoning,
                           Consumer<String> onContent) throws Exception {
        String url = (customUrl == null || customUrl.isEmpty())
                ? "http://dep.sgitg.sgcc.com.cn/gateway_api/sg-ai-model-service/v1/chatStream"
                : customUrl;

        Map<String, Object> request = new HashMap<>();
        request.put("model", "DeepSeek-V4-Flash-0731");
        request.put("messages", messages);
        request.put("stream", true);

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .timeout(Duration.ofSeconds(300))
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(request)));
        if (customKey != null && !customKey.isEmpty()) {
            builder.header("token", customKey);
        }

        HttpResponse<InputStream> resp = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) {
            String err = new String(resp.body().readAllBytes(), StandardCharsets.UTF_8);
            throw new RuntimeException("HTTP " + resp.statusCode() + ": " + err);
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(resp.body(), StandardCharsets.UTF_8))) {
            StringBuilder event = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                // SSE 事件以空行结束
                if (line.isEmpty()) {
                    handleSseEvent(event.toString(), onReasoning, onContent);
                    event.setLength(0);
                } else {
                    event.append(line).append('\n');
                }
            }
            if (event.length() > 0) {
                handleSseEvent(event.toString(), onReasoning, onContent);
            }
        }
    }

    private void handleSseEvent(String event, Consumer<String> onReasoning, Consumer<String> onContent) {
        for (String l : event.split("\n")) {
            if (!l.startsWith("data:")) continue;
            JsonNode node;
            try {
                node = objectMapper.readTree(l.substring(5).trim());
            } catch (Exception e) {
                log.error(e.getMessage(), e);
                continue;
            }
            // chatStream 事件格式：{"code":"1000","message":...} 错误 / {choices:[{delta:{...}}]}
            if (node.has("code") && node.path("code").asInt() != 200) {
                log.warn("stream error: {}", node);
                continue;
            }
            // 完成标志
            if (node.has("finished") && node.get("finished").isBoolean() && node.get("finished").asBoolean()) {
                continue;
            }
            JsonNode choices = node.path("choices");
            if (!choices.isArray() || choices.isEmpty()) continue;
            JsonNode delta = choices.get(0).path("delta");
            // chatStream 用 reasoning（思考）与 content（正文）；reasoning_content 恒为 null，忽略
            String reasoning = strOrEmpty(delta.get("reasoning"));
            String content = strOrEmpty(delta.get("content"));
            if (!reasoning.isEmpty() && onReasoning != null) onReasoning.accept(reasoning);
            if (!content.isEmpty() && onContent != null) onContent.accept(content);
        }
    }

    /** 取字符串字段：缺省/null 时返回 ""（避免 asText() 对 null 返回 "null" 文本） */
    private static String strOrEmpty(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) return "";
        return node.asText();
    }
}