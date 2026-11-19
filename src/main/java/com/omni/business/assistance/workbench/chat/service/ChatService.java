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

/** 对话功能域：复用 AIChatService 完成对话，并记录用量。 */
@Service
public class ChatService {

    @Autowired private WbStore store;
    @Autowired private AIChatService chatService;

    public String chat(JsonNode root) {
        long start = System.currentTimeMillis();
        try {
            String sessionId = store.text(root, "sessionId");
            String question = store.text(root, "question");
            String backend = store.text(root, "backend");
            String model = store.text(root, "model");
            String customUrl = store.text(root, "customUrl");
            String customKey = store.text(root, "customKey");
            double temperature = root.has("temperature") ? root.get("temperature").asDouble(0.7) : 0.7;

            List<Map<String, String>> messages = new ArrayList<>();
            if (root.has("messages") && root.get("messages").isArray()) {
                for (JsonNode msg : root.get("messages")) {
                    Map<String, String> m = new LinkedHashMap<>();
                    if (msg.has("role")) m.put("role", msg.get("role").asText());
                    if (msg.has("content")) m.put("content", msg.get("content").asText());
                    messages.add(m);
                }
            }

            String reply = chatService.chat(sessionId, question, messages,
                    backend, model, temperature, customUrl, customKey);

            int promptChars = 0;
            for (Map<String, String> m : messages) promptChars += store.nullToEmpty(m.get("content")).length();
            store.recordUsage(model == null ? "default" : model, promptChars,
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
