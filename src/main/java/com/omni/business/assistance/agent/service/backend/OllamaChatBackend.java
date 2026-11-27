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

    /** 本地 Ollama 默认模型（1.5B，用户当前部署的模型） */
    private static final String DEFAULT_MODEL = "deepseek-r1:1.5b";
    /** 思极智研网关的 DeepSeek V4 Flash */
    private static final String GATEWAY_MODEL = "DeepSeek-V4-Flash-0731";
    private static final String GATEWAY_STREAM_URL =
            "http://dep.sgitg.sgcc.com.cn/gateway_api/sg-ai-model-service/v1/chatStream";

    private final String ollamaUrl;
    private final String gatewayUrl;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public OllamaChatBackend() {
        this.ollamaUrl = ConfigLoader.getProperty("ollama.api.url", "http://localhost:11434/api/chat");
        String configuredGateway = ConfigLoader.getProperty("custom.api.url", "");
        this.gatewayUrl = (configuredGateway == null || configuredGateway.trim().isEmpty())
                ? GATEWAY_STREAM_URL : configuredGateway.trim();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    /** 模型由调用方决定；未指定时读取 ai.model，最后回退本地 1.5B。 */
    private static String resolveModel(String model) {
        if (model != null && !model.trim().isEmpty()) return model.trim();
        String configured = ConfigLoader.getProperty("ai.model", DEFAULT_MODEL);
        return (configured == null || configured.trim().isEmpty()) ? DEFAULT_MODEL : configured.trim();
    }

    /** 只有显式选择 V4 Flash 才走网关；其余（含 1.5B）走本地 Ollama。 */
    private static boolean isGatewayModel(String model) {
        return GATEWAY_MODEL.equalsIgnoreCase(model);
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
        String useModel = resolveModel(model);
        Map<String, Object> request = new HashMap<>();
        request.put("model", useModel);
        request.put("messages", messages);
        request.put("stream", false);
        boolean local = !isGatewayModel(useModel);
        Map<String, Object> options = new HashMap<>();
        options.put("temperature", temperature);
        if (local) {
            options.put("num_ctx", parseInt(ConfigLoader.getProperty("ai.context.window.ollama", "8192"), 8192));
        }
        request.put("options", options);
        if (local) request.put("think", false);

        String json = objectMapper.writeValueAsString(request);
        // 本地模型只走 ollama.api.url；V4 Flash 才走网关（可用 customUrl 覆盖）
        String url = local ? ollamaUrl : ((customUrl == null || customUrl.isEmpty()) ? gatewayUrl : customUrl);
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
            // 本地 Ollama /api/chat 原生格式：回复在 message.content
            if (node.has("message")) {
                String content = strOrEmpty(node.path("message").get("content"));
                if (!content.isEmpty()) return content;
            }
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

    /**
     * 流式调用：
     * <ul>
     *   <li>本地 Ollama（deepseek-r1:1.5b 等）：POST /api/chat，NDJSON 逐行读 message.content / thinking；</li>
     *   <li>DeepSeek V4 Flash：走思极智研网关 /v1/chatStream，SSE data: 事件读 delta.reasoning / delta.content。</li>
     * </ul>
     */
    public void chatStreamInternal(String model, List<Map<String, String>> messages, double temperature,
                           String customUrl, String customKey,
                           Consumer<String> onReasoning,
                           Consumer<String> onContent) throws Exception {
        String useModel = resolveModel(model);
        if (isGatewayModel(useModel)) {
            streamGateway(useModel, messages, customUrl, customKey, onReasoning, onContent);
        } else {
            streamOllama(useModel, messages, temperature, onReasoning, onContent);
        }
    }

    /** 本地 Ollama：/api/chat 返回 NDJSON，每行一个 JSON 对象 */
    private void streamOllama(String useModel, List<Map<String, String>> messages, double temperature,
                              Consumer<String> onReasoning, Consumer<String> onContent) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("model", useModel);
        request.put("messages", messages);
        request.put("stream", true);
        request.put("think", false); // 1.5B 本地 CPU 上关闭 thinking，避免长时间无输出
        Map<String, Object> options = new HashMap<>();
        options.put("temperature", temperature);
        options.put("num_ctx", parseInt(ConfigLoader.getProperty("ai.context.window.ollama", "8192"), 8192));
        request.put("options", options);

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(ollamaUrl))
                .header("Content-Type", "application/json")
                .header("Accept", "application/x-ndjson")
                .timeout(Duration.ofSeconds(300))
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(request)));
        HttpResponse<InputStream> resp = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) {
            String err = new String(resp.body().readAllBytes(), StandardCharsets.UTF_8);
            throw new RuntimeException("本地 Ollama HTTP " + resp.statusCode() + ": " + err);
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(resp.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                JsonNode node;
                try {
                    node = objectMapper.readTree(line);
                } catch (Exception e) {
                    log.warn("忽略无法解析的 Ollama 响应行: {}", line);
                    continue;
                }
                JsonNode msg = node.path("message");
                String thinking = strOrEmpty(msg.get("thinking"));
                String content = strOrEmpty(msg.get("content"));
                if (!thinking.isEmpty() && onReasoning != null) onReasoning.accept(thinking);
                if (!content.isEmpty() && onContent != null) onContent.accept(content);
                if (node.path("done").asBoolean(false)) break;
            }
        }
    }

    /** DeepSeek V4 Flash：网关 SSE 读取（每事件 id/event/data 三行） */
    private void streamGateway(String useModel, List<Map<String, String>> messages,
                               String customUrl, String customKey,
                               Consumer<String> onReasoning, Consumer<String> onContent) throws Exception {
        String url = (customUrl == null || customUrl.isEmpty()) ? gatewayUrl : customUrl;
        Map<String, Object> request = new HashMap<>();
        request.put("model", useModel);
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

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }
}