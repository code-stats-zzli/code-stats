package com.omni.business.assistance.workbench.chat.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.agent.service.AIChatService;
import com.omni.business.assistance.workbench.common.AttachmentResolver;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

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
    @Autowired private AttachmentResolver attachmentResolver;
    @Autowired private com.omni.business.assistance.workbench.agent.service.AgentMemoryService agentMemoryService;
    @Autowired private com.omni.business.assistance.workbench.agent.service.ConversationCompressor conversationCompressor;
    @Autowired private com.omni.business.assistance.workbench.agent.service.MemoryUpdater memoryUpdater;

    private static final com.omni.framework.log.core.Logger log =
            com.omni.framework.log.LoggerFactory.getLogger(ChatService.class);

    public String chat(JsonNode root) {
        long start = System.currentTimeMillis();
        try {
            String sessionId = store.text(root, "sessionId");
            String question = attachmentResolver.resolve(root, store.text(root, "question"));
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
                    m.put("content", msg.has("content") ? store.nullToEmpty(msg.get("content").asText()) : "");
                    messages.add(m);
                }
            }
            //if(model == null || model.contains("ollama"))model = "";
            logCtx("chat(非流式)", question, messages);
            String curTask2 = "【当前任务】" + (question == null ? "" : question);
            String reply = chatService.chat(sessionId, curTask2, messages,
                    backend, model, temperature, ConfigLoader
                            .getProperty("custom.api.url", customUrl), ConfigLoader
                            .getProperty("custom.api.key", customKey));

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

    /** SSE 流式对话：逐步回调 onReasoning/onContent，完成后再记录用量。 */
    public void chatStream(JsonNode root, Consumer<String> onReasoning, Consumer<String> onContent) {
        long start = System.currentTimeMillis();
        StringBuilder reply = new StringBuilder();
        try {
            String sessionId = store.text(root, "sessionId");
            String question = attachmentResolver.resolve(root, store.text(root, "question"));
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
                    m.put("content", msg.has("content") ? store.nullToEmpty(msg.get("content").asText()) : "");
                    messages.add(m);
                }
            }

            // ---- 历史压缩：窗口化 + 旧对话摘要化（避免上下文污染，保证最近意图最高信噪比） ----
            List<Map<String, String>> compressed = conversationCompressor.compress(messages);
            List<Map<String, String>> sendMessages = compressed.isEmpty() ? messages : compressed;

            // ---- 记忆注入：把当前 IP 的长期记忆作为 system 拼在头部 ----
            List<Map<String, String>> withMemory = new ArrayList<>();
            try {
                String facts = agentMemoryService == null ? "" : agentMemoryService.factsToPrompt("");
                if (facts != null && !facts.trim().isEmpty()) {
                    withMemory.add(Map.of("role", "system",
                            "content", "【用户长期记忆】\n" + facts));
                }
                String profile = agentMemoryService == null ? "" : agentMemoryService.profileToPrompt("");
                if (profile != null && !profile.trim().isEmpty()) {
                    withMemory.add(Map.of("role", "system",
                            "content", "【用户画像】\n" + profile));
                }
                // 一句话历史索引（带 id，供模型回忆历史任务概览）
                String hi = agentMemoryService == null ? "" : agentMemoryService.historyIndexToPrompt("");
                if (hi != null && !hi.trim().isEmpty()) {
                    withMemory.add(Map.of("role", "system",
                            "content", "【历史任务索引】以下是之前对话的一句话摘要（每行含[id]编号）：\n" + hi));
                }
            } catch (Exception ignored) {}
            withMemory.addAll(sendMessages);

            logCtx("chatStream(流式)", question, withMemory);
            String curTask = "【当前任务】" + (question == null ? "" : question);
            chatService.chatStream(sessionId, curTask, withMemory,
                    backend, model, temperature,
                    ConfigLoader.getProperty("custom.api.url", customUrl),
                    ConfigLoader.getProperty("custom.api.key", customKey),
                    chunk -> {
                        if (onReasoning != null) onReasoning.accept(chunk);
                    },
                    chunk -> {
                        reply.append(chunk);
                        onContent.accept(chunk);
                    });

            int promptChars = 0;
            for (Map<String, String> m : messages) promptChars += store.nullToEmpty(m.get("content")).length();
            store.recordUsage(model == null ? "default" : model, promptChars,
                    reply.length(), System.currentTimeMillis() - start);

            // ---- 收尾：后台更新记忆（短期会话 JSON 摘要 + 长期作者画像） ----
            try {
                final String fQuestion = question;
                final String fReply = reply.toString();
                final List<Map<String, String>> fMessages =
                        new ArrayList<>(messages);
                Thread wt = new Thread(() -> {
                    try {
                        if (memoryUpdater != null) memoryUpdater.updateAfterTurn(fQuestion, fReply, fMessages);
                    } catch (Exception ignored) {}
                });
                wt.setDaemon(true);
                wt.start();
            } catch (Exception ignored) {}
        } catch (Exception e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    /** 打印发送到 LLM 的完整上下文（排障用） */
    private void logCtx(String tag, String question, List<Map<String, String>> msgs) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("\n===== [Chat:").append(tag).append("] LLM 上下文（")
                    .append(msgs == null ? 0 : msgs.size()).append(" 条）=====");
            if (question != null && !question.isEmpty()) {
                sb.append("\n-- 问题: ").append(question.length() > 300 ? question.substring(0, 300) + "…" : question);
            }
            if (msgs != null) {
                int idx = 0;
                for (Map<String, String> m : msgs) {
                    idx++;
                    if (m == null) { sb.append("\n[").append(idx).append("] <null>"); continue; }
                    String role = m.get("role");
                    String c = m.get("content");
                    if (c == null) c = "";
                    String head = c.length() > 200 ? c.substring(0, 200) + "…（后略 " + (c.length() - 200) + " 字）" : c;
                    sb.append("\n[").append(idx).append("] ").append(role)
                            .append(" (").append(c.length()).append("字): ").append(head);
                }
            }
            sb.append("\n===== [Chat:").append(tag).append("] 上下文打印结束 =====");
            log.info(sb.toString());
        } catch (Exception ignored) {}
    }
}
