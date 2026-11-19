package com.omni.business.assistance.workbench.chat.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.agent.service.AIChatService;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** 对话功能域：复用 AIChatService 完成对话，并记录用量。 */
@Service
public class ChatService {

    @Autowired private WbStore store;
    @Autowired private AIChatService chatService;

    /** 解析请求体为对话参数（供普通与流式接口共用） */
    private static class ChatParams {
        String sessionId, question, backend, model, customUrl, customKey;
        double temperature;
        List<Map<String, String>> messages;
    }

    private ChatParams parse(JsonNode root) {
        ChatParams p = new ChatParams();
        p.sessionId = store.text(root, "sessionId");
        p.question = store.text(root, "question");
        p.backend = store.text(root, "backend");
        p.model = store.text(root, "model");
        p.customUrl = store.text(root, "customUrl");
        p.customKey = store.text(root, "customKey");
        p.temperature = root != null && root.has("temperature") ? root.get("temperature").asDouble(0.7) : 0.7;
        p.messages = new ArrayList<>();
        if (root != null && root.has("messages") && root.get("messages").isArray()) {
            for (JsonNode msg : root.get("messages")) {
                Map<String, String> m = new LinkedHashMap<>();
                if (msg.has("role")) m.put("role", msg.get("role").asText());
                if (msg.has("content")) m.put("content", msg.get("content").asText());
                p.messages.add(m);
            }
        }
        return p;
    }

    /**
     * 流式对话：逐块推送回答，结束后记录用量。返回完整回答文本。
     */
    public String chatStream(JsonNode root, Consumer<String> onToken) {
        long start = System.currentTimeMillis();
        ChatParams p = parse(root);
        StringBuilder full = new StringBuilder();
        // 包装 onToken：累积完整文本，同时转发给下游
        chatService.chatStream(p.sessionId, p.question, p.messages,
                p.backend, p.model, p.temperature, p.customUrl, p.customKey,
                token -> {
                    if (token != null && !token.isEmpty()) {
                        full.append(token);
                        onToken.accept(token);
                    }
                });
        int promptChars = 0;
        for (Map<String, String> m : p.messages) promptChars += store.nullToEmpty(m.get("content")).length();
        store.recordUsage(p.model == null ? "default" : p.model, promptChars,
                full.length(), System.currentTimeMillis() - start);
        return full.toString();
    }

    public String chat(JsonNode root) {
        long start = System.currentTimeMillis();
        try {
            ChatParams p = parse(root);

            String reply = chatService.chat(p.sessionId, p.question, p.messages,
                    p.backend, p.model, p.temperature, p.customUrl, p.customKey);

            int promptChars = 0;
            for (Map<String, String> m : p.messages) promptChars += store.nullToEmpty(m.get("content")).length();
            store.recordUsage(p.model == null ? "default" : p.model, promptChars,
                    reply == null ? 0 : reply.length(), System.currentTimeMillis() - start);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("response", reply == null ? "" : reply);
            result.put("durationMs", System.currentTimeMillis() - start);
            return com.omni.framework.util.JsonUtil.toJson(result);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }
}
