package com.omni.business.assistance.agent.service;

import com.omni.business.assistance.agent.service.backend.ChatBackend;
import com.omni.business.assistance.agent.service.backend.ChatBackendRegistry;
import com.omni.business.assistance.agent.service.backend.ToolCallResult;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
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

        try {
            return backendImpl.chat(model, messages, temperature,
                    customUrlOverride, customKeyOverride);
        } catch (Exception e) {
            log.error("调用 ChatBackend[{}] 失败", useBackend, e);
            return "调用 AI 服务失败: " + e.getMessage();
        }
    }

    /**
     * 流式聊天入口：逐块把文本通过 onToken 推送。
     * project 后端为本地一次性生成，采用“伪流式”分段吐出，保证一致的打字机体验。
     */
    public void chatStream(String sessionId, String question, List<Map<String, String>> messages,
                           String backend, String model, double temperature,
                           String customUrlOverride, String customKeyOverride,
                           Consumer<String> onToken) {
        String useBackend = (backend != null && !backend.isEmpty()) ? backend : defaultBackend;

        if (BACKEND_PROJECT.equals(useBackend)) {
            String userInput = (messages != null && !messages.isEmpty())
                    ? toJsonLastMessage(messages) : question;
            String answer = projectAssistant.chat(sessionId, userInput);
            emitPseudoStream(answer == null ? "" : answer, onToken);
            return;
        }

        ChatBackend backendImpl = backendRegistry.get(useBackend);
        if (backendImpl == null) {
            onToken.accept("不支持的后端类型: " + useBackend);
            return;
        }
        String userQuestion = extractLastUserMessage(messages, question);
        if (userQuestion == null || userQuestion.trim().isEmpty()) {
            onToken.accept("请提供有效的问题内容。");
            return;
        }
        try {
            backendImpl.chatStream(model, messages, temperature,
                    customUrlOverride, customKeyOverride, onToken);
        } catch (Exception e) {
            log.error("流式调用 ChatBackend[{}] 失败", useBackend, e);
            onToken.accept("\n\n[调用 AI 服务失败: " + e.getMessage() + "]");
        }
    }

    /**
     * Agent 循环专用：走流式通道收集完整回答。
     * 相比 chat() 的非流式 60s 硬超时，流式路径有 300s 预算并支持注入上下文窗口，
     * 且能读到逐块到达的首字节（避免长提示词 prefill 阶段被误判为超时）。
     */
    public String chatCollect(String sessionId, String question, List<Map<String, String>> messages,
                              String backend, String model, double temperature,
                              String customUrlOverride, String customKeyOverride,
                              int contextWindow) {
        return chatCollect(sessionId, question, messages, backend, model, temperature,
                customUrlOverride, customKeyOverride, contextWindow, null, null);
    }

    /**
     * 完整版：额外接收 thinking 心跳回调与取消检测。
     * @param onHeartbeat 推理模型的思考片段（可为 null）
     * @param cancelled   每读到一段就检测；返回 true 时尽快中止（可为 null）
     */
    public String chatCollect(String sessionId, String question, List<Map<String, String>> messages,
                              String backend, String model, double temperature,
                              String customUrlOverride, String customKeyOverride,
                              int contextWindow, Consumer<String> onHeartbeat,
                              BooleanSupplier cancelled) {
        return chatCollect(sessionId, question, messages, backend, model, temperature,
                customUrlOverride, customKeyOverride, contextWindow, onHeartbeat, cancelled, null);
    }

    /**
     * 全量版：在收集完整回答的同时，把模型正文逐块通过 {@code onContent} 推给调用方，
     * 实现"边生成边显示"，不再等到整段生成完才出结果。
     * @param onHeartbeat 推理模型的思考片段（可为 null）
     * @param cancelled   取消检测（可为 null）
     * @param onContent   模型正文片段（可为 null），每收到一块立即回调
     */
    public String chatCollect(String sessionId, String question, List<Map<String, String>> messages,
                              String backend, String model, double temperature,
                              String customUrlOverride, String customKeyOverride,
                              int contextWindow, Consumer<String> onHeartbeat,
                              BooleanSupplier cancelled, Consumer<String> onContent) {
        String useBackend = (backend != null && !backend.isEmpty()) ? backend : defaultBackend;
        ChatBackend impl = backendRegistry.get(useBackend);
        if (impl == null) return "不支持的后端类型: " + useBackend;
        StringBuilder sb = new StringBuilder();
        try {
            impl.chatStream(model, messages, temperature, customUrlOverride, customKeyOverride,
                    contextWindow, chunk -> {
                        sb.append(chunk);
                        if (onContent != null) onContent.accept(chunk);
                    }, onHeartbeat, cancelled);
        } catch (Exception e) {
            log.error("流式收集 ChatBackend[{}] 失败", useBackend, e);
            if (sb.length() == 0) return "调用 AI 服务失败: " + e.getMessage();
        }
        return sb.toString();
    }

    /** 把一次性文本按小块吐出，模拟打字机效果 */
    /**
     * 原生函数调用：把 tools 清单交给后端，拿到结构化的 function_call 列表。
     * 与 chatCollect 的区别是模型输出受 JSON Schema 约束，不再靠"猜 JSON"。
     */
    public ToolCallResult chatWithTools(String model, List<Map<String, Object>> messages,
                                        List<Map<String, Object>> tools, String backend,
                                        double temperature, int contextWindow,
                                        Consumer<String> onToken, BooleanSupplier cancelled) {
        return chatWithTools(model, messages, tools, backend, temperature, contextWindow,
                onToken, null, cancelled);
    }

    /** 带推理/工具选择进度回调：让 Agent 循环期间也能持续发出 SSE 事件 */
    public ToolCallResult chatWithTools(String model, List<Map<String, Object>> messages,
                                        List<Map<String, Object>> tools, String backend,
                                        double temperature, int contextWindow,
                                        Consumer<String> onToken, Consumer<String> onProgress,
                                        BooleanSupplier cancelled) {
        String useBackend = (backend != null && !backend.isEmpty()) ? backend : defaultBackend;
        ChatBackend impl = backendRegistry.get(useBackend);
        if (impl == null) return new ToolCallResult("不支持的后端类型: " + useBackend, null, false);
        try {
            return impl.chatWithTools(model, messages, tools, temperature, null, null,
                    contextWindow, onToken, onProgress, cancelled);
        } catch (Exception e) {
            log.error("函数调用 ChatBackend[{}] 失败", useBackend, e);
            return new ToolCallResult("调用 AI 服务失败: " + e.getMessage(), null, false);
        }
    }

    private void emitPseudoStream(String text, Consumer<String> onToken) {
        if (text == null || text.isEmpty()) return;
        int len = text.length();
        int i = 0;
        while (i < len) {
            int step = Math.min(3 + (int) (Math.random() * 4), len - i); // 每块 3~6 字符
            onToken.accept(text.substring(i, i + step));
            i += step;
            try {
                Thread.sleep(18);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    public void closeSession(String sessionId) {
        projectAssistant.closeSession(sessionId);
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