package com.omni.business.assistance.agent.service;

import com.omni.business.assistance.agent.service.backend.ChatBackend;
import com.omni.business.assistance.agent.service.backend.ChatBackendRegistry;
import com.omni.business.assistance.agent.service.backend.StreamingChatBackend;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

@Service
public class AIChatService {
    private static final Logger log = LoggerFactory.getLogger(AIChatService.class);

    public static final String BACKEND_OLLAMA   = "ollama";
    public static final String BACKEND_DEEPSEEK = "deepseek";
    public static final String BACKEND_CUSTOM   = "custom";
    public static final String BACKEND_PROJECT  = "project";

    private final String defaultBackend;

    @Autowired
    private ChatBackendRegistry backendRegistry;

    @Autowired
    private ProjectAssistantService projectAssistant;

    public AIChatService() {
        this.defaultBackend = ConfigLoader.getProperty("ai.backend.default", BACKEND_OLLAMA);
        log.info("AIChatService 初始化完成，默认后端: {}", defaultBackend);
    }

    /**
     * 统一聊天入口。
     * 不再使用 switch-case 硬编码后端类型，而是通过 {@link ChatBackendRegistry} 策略分发。
     * 新增后端只需新增一个 {@link ChatBackend} 实现类。
     */
    public String chat(String sessionId, String question, List<Map<String, String>> messages,
                       String backend, String model, double temperature,
                       String customUrlOverride, String customKeyOverride) {
        String useBackend = (backend != null && !backend.isEmpty()) ? backend : defaultBackend;

        // 项目助手分支（有状态，走专门服务）
        if (BACKEND_PROJECT.equals(useBackend)) {
            String userInput = (messages != null && !messages.isEmpty())
                    ? toJsonLastMessage(messages) : question;
            return projectAssistant.chat(sessionId, userInput);
        }

        // 其他后端统一策略分发
        ChatBackend backendImpl = backendRegistry.get(useBackend);
        if (backendImpl == null) {
            return "不支持的后端类型: " + useBackend;
        }

        // 校验用户问题非空
        String userQuestion = extractLastUserMessage(messages, question);
        if (userQuestion == null || userQuestion.trim().isEmpty()) {
            return "请提供有效的问题内容。";
        }

        // 网关要求 messages 至少含一条 user；为空时把 question 补进
        patchUserMessage(messages, userQuestion);

        logFullRequest("chat", useBackend, model, messages);
        try {
            return backendImpl.chat(model, messages, temperature,
                    customUrlOverride, customKeyOverride);
        } catch (Exception e) {
            log.error("调用 ChatBackend[{}] 失败", useBackend, e);
            return "调用 AI 服务失败: " + e.getMessage();
        }
    }

    public void closeSession(String sessionId) {
        projectAssistant.closeSession(sessionId);
    }

    /**
     * 流式聊天入口。
     * <ul>
     *   <li>project 分支：知识库为一次性全量答案，直接回调 onContent（可按长度分段模拟打字机）</li>
     *   <li>支持 {@link StreamingChatBackend} 的后端：透传真实流式输出</li>
     *   <li>不支持流式的后端：回退为全量返回在 onContent 一次回调</li>
     * </ul>
     */
    public void chatStream(String sessionId, String question, List<Map<String, String>> messages,
                           String backend, String model, double temperature,
                           String customUrlOverride, String customKeyOverride,
                           Consumer<String> onReasoning, Consumer<String> onContent) {
        String useBackend = (backend != null && !backend.isEmpty()) ? backend : defaultBackend;

        if (BACKEND_PROJECT.equals(useBackend)) {
            String userInput = (messages != null && !messages.isEmpty())
                    ? toJsonLastMessage(messages) : question;
            String answer = projectAssistant.chat(sessionId, userInput);
            emitChunked(answer, onContent);
            return;
        }

        ChatBackend backendImpl = backendRegistry.get(useBackend);
        if (backendImpl == null) {
            onContent.accept("不支持的后端类型: " + useBackend);
            return;
        }

        String userQuestion = extractLastUserMessage(messages, question);
        if (userQuestion == null || userQuestion.trim().isEmpty()) {
            onContent.accept("请提供有效的问题内容。");
            return;
        }

        // 网关要求 messages 至少含一条 user；为空时把 question 补进
        patchUserMessage(messages, userQuestion);

        if (backendImpl instanceof StreamingChatBackend) {
            try {
                logFullRequest("chatStream", useBackend, model, messages);
                ((StreamingChatBackend) backendImpl).chatStream(model, messages, temperature,
                        customUrlOverride, customKeyOverride, onReasoning, onContent);
                return;
            } catch (Exception e) {
                log.error("流式调用 ChatBackend[{}] 失败", useBackend, e);
                onContent.accept("流式调用 AI 服务失败: " + e.getMessage());
                return;
            }
        }

        // 该后端不支持流式：回退为一次性全量返回
        onContent.accept("当前后端不支持流式输出，已切换为全量返回。\n");
        try {
            String full = backendImpl.chat(model, messages, temperature,
                    customUrlOverride, customKeyOverride);
            emitChunked(full, onContent);
        } catch (Exception e) {
            log.error("调用 ChatBackend[{}] 失败", useBackend, e);
            onContent.accept("调用 AI 服务失败: " + e.getMessage());
        }
    }

    /** 将完整答案按固定长度切块回调，模拟打字机流式效果 */
    private void emitChunked(String text, Consumer<String> onContent) {
        if (text == null || text.isEmpty()) {
            onContent.accept("");
            return;
        }
        int chunkSize = 24;
        for (int i = 0; i < text.length(); i += chunkSize) {
            onContent.accept(text.substring(i, Math.min(text.length(), i + chunkSize)));
            try {
                Thread.sleep(20);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /** 在真正发送给网关前，打印完整请求上下文（后端/模型/messages 全部内容） */
    private void logFullRequest(String tag, String backend, String model, List<Map<String, String>> messages) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("\n========== [AI:").append(tag).append("] 发送给模型的完整请求 ==========");
            sb.append("\nbackend=").append(backend).append("  model=").append(model)
                    .append("  消息数=").append(messages == null ? 0 : messages.size());
            if (messages != null) {
                int idx = 0;
                for (Map<String, String> m : messages) {
                    idx++;
                    if (idx > 120) { sb.append("\n…（超过 120 条，截断打印）"); break; }
                    if (m == null) { sb.append("\n[").append(idx).append("] <null>"); continue; }
                    String role = m.get("role");
                    String c = m.get("content");
                    sb.append("\n\n----- [").append(idx).append("] role=").append(role)
                            .append(" len=").append(c == null ? 0 : c.length()).append(" -----\n")
                            .append(c == null ? "" : c);
                }
            }
            sb.append("\n========== [AI:").append(tag).append("] 完整请求打印结束 ==========");
            log.info(sb.toString());
        } catch (Exception ignored) {}
    }

    private String extractLastUserMessage(List<Map<String, String>> messages, String question) {
        if (messages != null && !messages.isEmpty()) {
            for (int i = messages.size() - 1; i >= 0; i--) {
                if ("user".equals(messages.get(i).get("role"))) {
                    return messages.get(i).get("content");
                }
            }
        }
        return question;
    }

    /**
     * 网关要求 messages 至少含一条 user；且**最后一条必须是当前问题**。
     * 历史里的最后一条 user 可能是旧提问（前一次任务），若不处理会被模型误当当前任务，
     * 导致"后面提问和前面对话毫无关系、意图识别错"。
     */
    private void patchUserMessage(List<Map<String, String>> messages, String userQuestion) {
        if (messages == null) return;
        // 移除末尾空消息（异常残留）
        while (!messages.isEmpty()) {
            Map<String, String> last = messages.get(messages.size() - 1);
            String c = last == null ? null : last.get("content");
            if (last == null || (c == null || c.trim().isEmpty())) {
                messages.remove(messages.size() - 1);
            } else {
                break;
            }
        }
        // 末尾若已是当前问题（内容相同），保持不变
        if (!messages.isEmpty()) {
            Map<String, String> last = messages.get(messages.size() - 1);
            if ("user".equals(last.get("role")) && userQuestion != null
                    && userQuestion.trim().equals(String.valueOf(last.get("content")).trim())) {
                return;
            }
        }
        // 否则强制追加当前问题为最后一条 user（不依赖前端顺序）
        messages.add(Map.of("role", "user", "content",
                userQuestion == null ? "" : userQuestion));
    }

    private String toJsonLastMessage(List<Map<String, String>> messages) {
        // 简化处理：取最后一条消息的 JSON 表达，供项目助手解析
        try {
            Map<String, String> last = messages.get(messages.size() - 1);
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<String, String> e : last.entrySet()) {
                if (!first) sb.append(",");
                sb.append("\"").append(escape(e.getKey())).append("\":\"")
                        .append(escape(e.getValue())).append("\"");
                first = false;
            }
            sb.append("}");
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}