package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.business.assistance.agent.service.AIChatService;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

import java.util.List;
import java.util.Map;

/**
 * 记忆更新器：每次对话/Agent 结束后，调用 LLM 把本轮内容提取成 JSON，
 * 分别更新：
 * <ul>
 *   <li>长期画像（profile）：作者背景/习惯/偏好/提问方式，增量合并</li>
 *   <li>短期日志（daily/{date}.json）：本轮会话 JSON 摘要（intent/question/conclusion/constraints/facts）</li>
 * </ul>
 * 在 FunctionCallAgentService.run 收尾与 ChatService.chatStream 收尾处调用。
 */
@Service
public class MemoryUpdater {

    private static final Logger log = LoggerFactory.getLogger(MemoryUpdater.class);

    private final ObjectMapper mapper = new ObjectMapper();

    @Autowired private AIChatService aiChatService;
    @Autowired private AgentMemoryService memoryService;

    private String model() {
        return ConfigLoader.getProperty("ai.model", "DeepSeek-V4-Flash-0731");
    }

    /**
     * 对话结束后更新记忆（LLM 提取）。全部失败不阻塞主流程。
     *
     * @param question 用户问题
     * @param answer   最终回答（可为空）
     * @param messages 本轮参与对话的消息（近几轮）
     */
    public void updateAfterTurn(String question, String answer, List<Map<String, String>> messages) {
        if (memoryService == null) return;
        String ip = memoryService.currentIp();
        try {
            // 1) 生成并归档当日会话摘要 JSON
            ObjectNode daily = extractDailySummary(question, answer, messages);
            if (daily != null && daily.size() > 0) {
                memoryService.addDailySummary(ip, daily);
            }
            // 2) 完整对话记录 + 一句话摘要索引（JSON 完整保存，平时只读摘要，需要时按 id 取详情）
            String oneLine = daily != null ? daily.path("intent").asText("") : "";
            if (oneLine.isEmpty() && daily != null) oneLine = daily.path("conclusion").asText("");
            if (oneLine.isEmpty()) oneLine = answer;
            String dlgId = memoryService.saveDialogue(ip, question, answer, messages, oneLine);
            // 3) 更新时间画像（增量合并）
            ObjectNode profile = extractProfile(question, answer, messages);
            if (profile != null && profile.size() > 0) {
                memoryService.updateProfile(ip, profile);
            }
        } catch (Exception e) {
            log.warn("记忆更新失败: {}", e.getMessage());
        }
    }

    /** 让 LLM 从对话中提取"当日会话摘要 JSON" */
    private ObjectNode extractDailySummary(String question, String answer, List<Map<String, String>> messages) {
        try {
            String conv = buildConversationText(question, answer, messages);
            if (conv.length() > 8000) conv = conv.substring(0, 8000);

            String prompt = "# 任务\n"
                    + "你是记忆系统。请从下面这段对话中提取一个** JSON 对象**（不要别的输出），字段：\n"
                    + "{\n"
                    + "  \"intent\": \"用户本轮的核心意图（一句话）\",\n"
                    + "  \"question\": \"用户问题原文（≤80字）\",\n"
                    + "  \"conclusion\": \"本轮结论/结果（≤120字，无则空）\",\n"
                    + "  \"constraints\": [\"提取到的约束或环境事实，如：数据源id、只读限制、路径等\"],\n"
                    + "  \"facts\": [\"这次任务里发现的可复用事实\"]\n"
                    + "}\n"
                    + "只输出 JSON。\n\n"
                    + "# 对话\n" + conv;

            String out = aiChatService.chat(null, prompt, List.of(Map.of("role", "user", "content", prompt)),
                    "ollama", model(), 0.2,
                    ConfigLoader.getProperty("custom.api.url", null),
                    ConfigLoader.getProperty("custom.api.key", null));
            return parseJsonObj(out);
        } catch (Exception e) {
            log.warn("当日摘要提取失败: {}", e.getMessage());
            return null;
        }
    }

    /** 让 LLM 提取/更新作者画像 JSON */
    private ObjectNode extractProfile(String question, String answer, List<Map<String, String>> messages) {
        try {
            String conv = buildConversationText(question, answer, messages);
            if (conv.length() > 8000) conv = conv.substring(0, 8000);
            // 带上已有画像，便于增量
            String existing = memoryService.profileToPrompt("");
            if (existing.length() > 1500) existing = existing.substring(0, 1500);

            String prompt = "# 任务\n"
                    + "你是用户画像系统。根据下面对话，更新这位开发者的作者画像。\n"
                    + "输出一个 JSON 对象（不要别的），可能的字段（按需）:\n"
                    + "{\n"
                    + "  \"background\": \"职业/角色/关注点\",\n"
                    + "  \"preferences\": \"工具/语言/风格偏好\",\n"
                    + "  \"habits\": \"行为习惯，如喜欢先看目录、用中文提问\",\n"
                    + "  \"project_focus\": \"近期项目/技术栈关注\",\n"
                    + "  \"typical_questions\": \"常用提问方式示例，1-3条\"\n"
                    + "}\n"
                    + "只输出新增/变化的信息，没变化就输出 {}\n"
                    + (existing.isEmpty() ? "" : "# 已有画像（增量合并，不重复已有内容）\n" + existing + "\n")
                    + "# 本次对话\n" + conv;

            String out = aiChatService.chat(null, prompt, List.of(Map.of("role", "user", "content", prompt)),
                    "ollama", model(), 0.2,
                    ConfigLoader.getProperty("custom.api.url", null),
                    ConfigLoader.getProperty("custom.api.key", null));
            return parseJsonObj(out);
        } catch (Exception e) {
            log.warn("画像提取失败: {}", e.getMessage());
            return null;
        }
    }

    private String buildConversationText(String question, String answer, List<Map<String, String>> messages) {
        StringBuilder sb = new StringBuilder();
        if (messages != null) {
            for (Map<String, String> m : messages) {
                if (m == null) continue;
                String role = m.get("role");
                String content = m.get("content");
                if (content == null || content.trim().isEmpty()) continue;
                if ("system".equals(role)) continue;
                if ("tool".equals(role)) continue;
                sb.append("[").append(role).append("] ").append(content).append("\n");
            }
        }
        if (answer != null && !answer.trim().isEmpty() && sb.indexOf(answer.trim()) < 0) {
            sb.append("[assistant-final] ").append(answer).append("\n");
        }
        return sb.toString();
    }

    private static final java.util.Set<String> PROFILE_FIELDS = java.util.Set.of(
            "background", "preferences", "habits", "project_focus", "typical_questions");
    private static final java.util.Set<String> SUMMARY_FIELDS = java.util.Set.of(
            "intent", "question", "conclusion", "constraints", "facts");

    private ObjectNode parseJsonObj(String s) {
        if (s == null) return null;
        String t = s.trim();
        // 剥代码围栏
        if (t.startsWith("```")) {
            int first = t.indexOf('\n');
            if (first > 0) t = t.substring(first + 1);
            int last = t.lastIndexOf("```");
            if (last > 0) t = t.substring(0, last);
            t = t.trim();
        }
        // SSE chunk 特征检测：返回的是流原文（data: 中嵌套 JSON），不是我们要求的画像/摘要 JSON
        if (t.contains("event:") || t.contains("data:") || t.contains("\"choices\"")
                || t.contains("\"delta\"") || t.contains("request_id") || t.contains("chatcmpl")) {
            return null;
        }
        int start = t.indexOf('{');
        int end = t.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        try {
            JsonNode node = mapper.readTree(t.substring(start, end + 1));
            if (!node.isObject()) return null;
            ObjectNode obj = (ObjectNode) node;
            // 字段白名单校验：只保留画像/摘要字段，其他（如 chunk 残留）丢弃
            ObjectNode cleaned = mapper.createObjectNode();
            boolean hasValid = false;
            java.util.Iterator<Map.Entry<String, JsonNode>> it = obj.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                String k = e.getKey();
                if (PROFILE_FIELDS.contains(k) || SUMMARY_FIELDS.contains(k)) {
                    cleaned.set(k, e.getValue());
                    hasValid = true;
                }
            }
            return hasValid ? cleaned : null;
        } catch (Exception e) {
            return null;
        }
    }
}
