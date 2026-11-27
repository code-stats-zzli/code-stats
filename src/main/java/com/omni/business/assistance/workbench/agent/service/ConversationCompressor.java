package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.agent.service.AIChatService;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

import java.util.List;
import java.util.Map;

/**
 * 对话压缩：把超出窗口的旧对话压缩成"摘要"（模拟大模型 Long Context 的压缩策略）。
 *
 * <p>策略：
 * <ol>
 *   <li>保留最近的 KEEP_RECENT 条原始消息（最高信噪比，保证最新意图不被污染）；</li>
 *   <li>更早的消息（首次出现时）交给 LLM 生成一段中文摘要：
 *       只保留"用户在做什么 + 关键结论/约束"，丢弃工具输出/格式噪音；</li>
 *   <li>摘要按 IP 记忆持久化，下一次会话直接注入，无需重复压缩。</li>
 * </ol>
 *
 * <p>这样"后面提问"永远以原始形态出现在窗口尾部，旧对话只以摘要形式存在，意图识别干净。
 */
@Service
public class ConversationCompressor {

    private static final Logger log = LoggerFactory.getLogger(ConversationCompressor.class);

    private final ObjectMapper mapper = new ObjectMapper();

    /** 最近消息条数（保留原文的最多数量） */
    private static final int KEEP_RECENT = 10;
    /** 摘要的最长字符 */
    private static final int MAX_SUMMARY_LEN = 600;

    @Autowired
    private AIChatService aiChatService;

    @Autowired
    private AgentMemoryService memoryService;

    /**
     * 压缩对话历史：
     * @return 压缩后的消息列表（含 system/记忆/最近消息 + 摘要）
     */
    public List<Map<String, String>> compress(List<Map<String, String>> messages) {
        java.util.ArrayList<Map<String, String>> out = new java.util.ArrayList<>();
        if (messages == null || messages.isEmpty()) return out;

        // 1. 提取 system（若有）
        Map<String, String> sys = null;
        java.util.Iterator<Map<String, String>> it = messages.iterator();
        while (it.hasNext()) {
            Map<String, String> m = it.next();
            if (m != null && "system".equals(m.get("role"))) { sys = m; it.remove(); break; }
        }
        if (sys != null) out.add(sys);

        // 2. 尾部最近 KEEP_RECENT 条保留原文
        int start = Math.max(0, messages.size() - KEEP_RECENT);
        List<Map<String, String>> tail = messages.subList(start, messages.size());
        List<Map<String, String>> head = messages.subList(0, start);

        // 3. 头部旧消息 → 生成/复用摘要
        if (!head.isEmpty()) {
            String summary = buildOrReuseSummary(head);
            if (summary != null && !summary.isEmpty()) {
                Map<String, String> sumMsg = new java.util.LinkedHashMap<>();
                sumMsg.put("role", "system");
                sumMsg.put("content", "【历史对话摘要】\n" + summary);
                out.add(sumMsg);
            }
        }

        out.addAll(tail);
        return out;
    }

    /** 生成摘要：有记忆里已有的缓存直接用；否则调用 LLM，并把新摘要持久化 */
    private String buildOrReuseSummary(List<Map<String, String>> head) {
        // 复用 IP 记忆中的最近摘要（跨会话长期记忆）
        String cached = memoryService == null ? "" : memoryService.summariesToPrompt(""); // 当前 IP
        if (cached != null && !cached.trim().isEmpty()) return cached.trim();

        // 组装待压缩历史（join 成一段）
        StringBuilder sb = new StringBuilder();
        for (Map<String, String> m : head) {
            String role = m.get("role");
            String content = m.get("content");
            if (content == null || content.trim().isEmpty()) continue;
            sb.append("[").append(role).append("] ").append(content).append("\n");
        }
        if (sb.length() == 0) return null;
        String historyText = sb.toString();
        if (historyText.length() > 6000) historyText = historyText.substring(0, 6000);

        try {
            List<Map<String, String>> prompt = List.of(
                    Map.of("role", "user",
                            "content", historyText +
                                    "\n\n请用一段中文（≤200字）概括上面这段对话：用户最终想要什么、做了什么、有哪些关键结论或约束。只输出概括，不要别的。"));
            // 用非流式 chat 生成摘要（避免复杂性）
            String summary = aiChatService.chat(null, buildCompressQuestion(historyText), prompt,
                    "ollama", ConfigLoader.getProperty("ai.model", "DeepSeek-V4-Flash-0731"), 0.2,
                    ConfigLoader.getProperty("custom.api.url", null),
                    ConfigLoader.getProperty("custom.api.key", null));
            if (summary == null || summary.isEmpty() || summary.startsWith("调用 AI")) return null;
            if (summary.length() > MAX_SUMMARY_LEN) summary = summary.substring(0, MAX_SUMMARY_LEN);
            // 持久化到 IP 记忆
            if (memoryService != null) {
                try { memoryService.addSummary(summary); } catch (Exception ignored) {}
            }
            return summary.trim();
        } catch (Exception e) {
            log.warn("对话压缩摘要生成失败: {}，回退丢弃头部", e.getMessage());
            return null;
        }
    }

    private String buildCompressQuestion(String historyText) {
        return historyText;
    }

    /**
     * 为"历史任务"生成精确摘要（≤20000 字）：把一组游对话(user+assistant 配对)用 LLM 提炼成摘要，
     * 作为【历史任务·已完成】注入。返回 null 表示无历史可摘要。
     */
    public String compressToSummary(List<Map<String, String>> history) {
        if (history == null || history.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (Map<String, String> m : history) {
            if (m == null || m.get("content") == null) continue;
            String role = m.get("role");
            String c = m.get("content").trim();
            if (c.isEmpty()) continue;
            String label = "user".equals(role) ? "用户" : ("assistant".equals(role) ? "助手" : role);
            sb.append("[").append(label).append("] ").append(c).append("\n");
        }
        if (sb.length() == 0) return null;
        String historyText = sb.toString();
        if (historyText.length() > 60000) historyText = historyText.substring(0, 60000);

        try {
            List<Map<String, String>> prompt = List.of(
                    Map.of("role", "user",
                            "content", "下面是一组已经完成的对话（用户提问 + 助手回答）。\n"
                                    + "请生成一份**精确、完整**的总结摘要（≤20000 字），包含：\n"
                                    + "1. 每个任务：用户想做什么、做了哪些步骤、使用了哪些数据源/服务器/文件/命令；\n"
                                    + "2. 关键结论和最终结果；\n"
                                    + "3. 关键约束、发现的坑、可复用的 ID/路径/连接信息。\n"
                                    + "用中文 Markdown 分段输出，可量化的一定保留原值（ID、路径、命令、错误信息）。\n"
                                    + "只输出摘要正文，不要前言和结语。\n\n"
                                    + "--- 对话 ---\n" + historyText));
            String summary = aiChatService.chat(null, "请生成精确对话摘要",
                    prompt, "ollama", ConfigLoader.getProperty("ai.model", "DeepSeek-V4-Flash-0731"), 0.2,
                    ConfigLoader.getProperty("custom.api.url", null),
                    ConfigLoader.getProperty("custom.api.key", null));
            if (summary == null || summary.trim().isEmpty() || summary.startsWith("调用 AI")
                    || looksLikeSseChunk(summary)) {
                // ★ 降级：LLM 摘要失败 / 返回 SSE chunk 原文时，取历史消息逐条截断做机械摘要，
                //   绝不把原始长文本或 chunk 噪音透传回上下文。
                return truncatedFallback(history);
            }
            if (summary.length() > 20000) summary = summary.substring(0, 20000);
            // 摘要持久化到 IP 记忆（summary 数组），供跨会话复用
            if (memoryService != null) {
                try {
                    memoryService.addSummary("[历史任务] " + summary.substring(0, Math.min(summary.length(), 800)));
                } catch (Exception ignored) {}
            }
            return summary.trim();
        } catch (Exception e) {
            log.warn("历史任务摘要生成失败: {}", e.getMessage());
            return truncatedFallback(history);
        }
    }

    /** 检测 LLM 返回的是不是 SSE chunk 原文（没真正摘要完） */
    private boolean looksLikeSseChunk(String s) {
        if (s == null || s.isEmpty()) return false;
        // 原始 SSE：含 "event:add" 或大量 "data:{...}" 或 "reasoning" 单字 chunk
        if (s.contains("event:add") || s.contains("data:{")) return true;
        int idCount = 0, dataCount = 0;
        String[] lines = s.split("\\r?\\n");
        for (String ln : lines) {
            String t = ln.trim();
            if (t.startsWith("id:")) idCount++;
            if (t.startsWith("event:") || t.startsWith("data:")) dataCount++;
        }
        return (idCount >= 3 && dataCount >= 10);
    }

    /** 降级摘要：把历史消息逐条截断（≤120字/条）合并，最多 40 条，避免原始长文本透传 */
    private String truncatedFallback(List<Map<String, String>> history) {
        StringBuilder sb = new StringBuilder("（摘要生成失败，以下为压缩后的历史要点）\n");
        int n = 0;
        for (Map<String, String> m : history) {
            if (m == null || m.get("content") == null) continue;
            String c = m.get("content").trim();
            if (c.isEmpty()) continue;
            // 跳过明显的原始 SSE/JSON chunk 噪音
            if (c.startsWith("id:") || c.startsWith("event:") || c.startsWith("data:{")) continue;
            String role = "user".equals(m.get("role")) ? "用户" : ("assistant".equals(m.get("role")) ? "助手" : "系统");
            String one = c.replaceAll("[\\r\\n]+", " ").trim();
            if (one.length() > 120) one = one.substring(0, 120) + "…";
            sb.append("- ").append(role).append(": ").append(one).append("\n");
            n++;
            if (n >= 40) break;
        }
        return sb.length() <= "（摘要生成失败，以下为压缩后的历史要点）\n".length()
                ? "（历史内容无可提取要点）" : sb.toString().trim();
    }
}
