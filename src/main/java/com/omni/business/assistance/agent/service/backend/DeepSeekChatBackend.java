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
public class DeepSeekChatBackend implements ChatBackend {
    private static final Logger log = LoggerFactory.getLogger(DeepSeekChatBackend.class);
    private static final String API_URL = "https://api.deepseek.com/v1/chat/completions";

    private final String deepseekApiKey;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DeepSeekChatBackend() {
        this.deepseekApiKey = ConfigLoader.getProperty("deepseek.api.key", "");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Override
    public String getName() {
        return "deepseek";
    }

    @Override
    public String chat(String model, List<Map<String, String>> messages, double temperature,
                       String customUrl, String customKey) throws Exception {
        if (deepseekApiKey == null || deepseekApiKey.isEmpty()) {
            return "DeepSeek API Key 未配置";
        }
        String apiModel = resolveApiModel(model);

        Map<String, Object> request = new HashMap<>();
        request.put("model", apiModel);
        request.put("messages", messages);
        request.put("temperature", temperature);
        request.put("stream", false);

        String json = objectMapper.writeValueAsString(request);
        HttpRequest httpReq = HttpRequest.newBuilder()
                .uri(URI.create(API_URL))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + deepseekApiKey)
                .timeout(Duration.ofSeconds(60))
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        HttpResponse<String> response = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            return "DeepSeek API 错误: " + response.statusCode();
        }
        JsonNode node = objectMapper.readTree(response.body());
        return node.path("choices").get(0).path("message").path("content").asText();
    }

    @Override
    public void chatStream(String model, List<Map<String, String>> messages, double temperature,
                           String customUrl, String customKey, Consumer<String> onToken) throws Exception {
        if (deepseekApiKey == null || deepseekApiKey.isEmpty()) {
            onToken.accept("DeepSeek API Key 未配置");
            return;
        }
        String apiModel = resolveApiModel(model);

        Map<String, Object> request = new HashMap<>();
        request.put("model", apiModel);
        request.put("messages", messages);
        request.put("temperature", temperature);
        request.put("stream", true);

        String json = objectMapper.writeValueAsString(request);
        HttpRequest httpReq = HttpRequest.newBuilder()
                .uri(URI.create(API_URL))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + deepseekApiKey)
                .timeout(Duration.ofSeconds(300))
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        // OpenAI 兼容 SSE：每行形如 data: {"choices":[{"delta":{"content":"..."}}]}，以 data: [DONE] 结束
        HttpResponse<InputStream> response = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            onToken.accept("DeepSeek API 错误: " + response.statusCode());
            return;
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith("data:")) continue;
                String data = line.substring(5).trim();
                if (data.isEmpty() || "[DONE]".equals(data)) continue;
                try {
                    JsonNode node = objectMapper.readTree(data);
                    JsonNode choices = node.path("choices");
                    if (choices.isArray() && choices.size() > 0) {
                        String content = choices.get(0).path("delta").path("content").asText();
                        if (!content.isEmpty()) onToken.accept(content);
                    }
                } catch (Exception ignore) {
                    // 跳过无法解析的帧
                }
            }
        }
    }

    /**
     * 模型名映射从代码中抽出，方便后续改为配置驱动。
     */
    private String resolveApiModel(String model) {
        if (model == null) return "deepseek-chat";
        if (model.startsWith("deepseek-r1:")) return "deepseek-reasoner";
        if (model.startsWith("deepseek-coder:")) return "deepseek-coder";
        return "deepseek-chat";
    }
}