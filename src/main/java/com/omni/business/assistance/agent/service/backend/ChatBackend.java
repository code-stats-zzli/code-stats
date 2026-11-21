package com.omni.business.assistance.agent.service.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * AI 聊天后端策略接口。
 * 每种后端实现一个类，通过 {@code @Component} 自动注册到 {@link ChatBackendRegistry}，
 * 新增后端只需新增实现类，无需修改 {@code AIChatService}。
 */
public interface ChatBackend {

    /** 后端唯一名称，如 "ollama" / "deepseek" / "custom" */
    String getName();

    /**
     * 执行对话请求。
     * @param model       模型名称
     * @param messages    消息历史
     * @param temperature 温度
     * @param customUrl   自定义 URL（仅 custom 后端使用，其他可忽略）
     * @param customKey   自定义 API Key（同上）
     * @return 回答文本
     */
    String chat(String model,
                List<Map<String, String>> messages,
                double temperature,
                String customUrl,
                String customKey) throws Exception;

    /**
     * 流式对话：逐块把生成文本推送给 onToken 回调。
     * 默认实现退化为一次性返回（兼容未实现流式的后端），子类可覆写为真正的流式输出。
     *
     * @param onToken  每生成一小段文本就回调一次
     */
    default void chatStream(String model,
                            List<Map<String, String>> messages,
                            double temperature,
                            String customUrl,
                            String customKey,
                            Consumer<String> onToken) throws Exception {
        String full = chat(model, messages, temperature, customUrl, customKey);
        if (full != null && !full.isEmpty()) onToken.accept(full);
    }

    /**
     * 带上下文窗口的流式对话（Agent 循环专用）。
     * 默认忽略 contextWindow 退回普通流式；Ollama 等本地后端覆写以注入 num_ctx。
     */
    default void chatStream(String model,
                            List<Map<String, String>> messages,
                            double temperature,
                            String customUrl,
                            String customKey,
                            int contextWindow,
                            Consumer<String> onToken) throws Exception {
        chatStream(model, messages, temperature, customUrl, customKey, onToken);
    }

    /**
     * 完整流式对话（Agent 循环专用）：在上下文窗口之上，额外支持：
     * <ul>
     *   <li>{@code onHeartbeat} — 推理模型的 thinking 片段，用于前端实时显示"正在思考"，避免看起来卡死；</li>
     *   <li>{@code cancelled} — 每读到一段就检测一次，前端停止后能尽快中止 HTTP 流，释放 CPU。</li>
     * </ul>
     * 默认退回不带心跳/取消的版本，只有需要的后端（如 Ollama）覆写。
     */
    default void chatStream(String model,
                            List<Map<String, String>> messages,
                            double temperature,
                            String customUrl,
                            String customKey,
                            int contextWindow,
                            Consumer<String> onToken,
                            Consumer<String> onHeartbeat,
                            BooleanSupplier cancelled) throws Exception {
        chatStream(model, messages, temperature, customUrl, customKey, contextWindow, onToken);
    }

    /**
     * 原生函数调用（Agent function calling 主路径）。
     *
     * <p>支持 tools 的后端（如 Ollama /api/chat 的 tools 参数）应覆写此方法，
     * 直接用结构化 JSON Schema 约束模型输出，并解析 {@code message.tool_calls}。</p>
     *
     * <p>默认实现是没有原生 tools 能力的后端的<b>文本兜底</b>：把 tools 清单作为
     * prompt 注入，解析模型回复中的 {@code {"tool":...,"arguments":{...}}}，
     * 返回 {@code nativeTools=false}，调用方可据此提示用户"该后端不支持原生函数调用"。</p>
     */
    default ToolCallResult chatWithTools(String model,
                                         List<Map<String, Object>> messages,
                                         List<Map<String, Object>> tools,
                                         double temperature,
                                         String customUrl,
                                         String customKey,
                                         int contextWindow,
                                         Consumer<String> onToken,
                                         BooleanSupplier cancelled) throws Exception {
        return chatWithTools(model, messages, tools, temperature, customUrl, customKey,
                contextWindow, onToken, null, cancelled);
    }

    /**
     * 带推理进度回调的版本。onProgress 用于把 thinking / 工具选择过程实时推给前端：
     * 支持原生 tools 的后端逐块回调，文本兜底后端至少在等待前后各给一条明确提示。
     */
    default ToolCallResult chatWithTools(String model,
                                         List<Map<String, Object>> messages,
                                         List<Map<String, Object>> tools,
                                         double temperature,
                                         String customUrl,
                                         String customKey,
                                         int contextWindow,
                                         Consumer<String> onToken,
                                         Consumer<String> onProgress,
                                         BooleanSupplier cancelled) throws Exception {
        if (onProgress != null) onProgress.accept("[工具] 当前后端不支持原生函数调用，正在等待一次性文本回复…");
        StringBuilder guide = new StringBuilder();
        guide.append("你可以调用下面这些函数（只能使用列出的名字，不要编造）：\n");
        for (Map<String, Object> t : tools) {
            Object fnObj = t.get("function");
            Map<?, ?> fn = fnObj instanceof Map ? (Map<?, ?>) fnObj : t;
            guide.append("- ").append(fn.get("name")).append(": ")
                    .append(String.valueOf(fn.get("description")).replace('\n', ' '))
                    .append("；参数 schema=").append(String.valueOf(fn.get("parameters")).replace('\n', ' '))
                    .append("\n");
        }
        guide.append("需要调用函数时只输出 JSON：{\"tool\":\"函数名\",\"arguments\":{...}}；")
                .append("不需要调用时只输出 {\"tool\":\"finish\",\"answer\":\"你的回答\"}。\n");

        List<Map<String, String>> plain = new ArrayList<>();
        for (Map<String, Object> m : messages) {
            Map<String, String> x = new LinkedHashMap<>();
            String role = String.valueOf(m.get("role") == null ? "user" : m.get("role"));
            // 文本兜底后端不认识 tool 角色，统一转成 user 观察结果，避免请求被拒
            if ("tool".equals(role)) role = "user";
            x.put("role", role);
            Object c = m.get("content");
            x.put("content", c == null ? "" : String.valueOf(c));
            plain.add(x);
        }
        plain.add(user(guide.toString()));

        String reply = chat(model, plain, temperature, customUrl, customKey);
        if (reply == null) reply = "";
        if (onToken != null && !reply.isEmpty()) onToken.accept(reply);

        List<ToolCallResult.ToolCall> calls = new ArrayList<>();
        String json = extractJson(reply);
        if (!json.isEmpty()) {
            try {
                JsonNode node = new ObjectMapper().readTree(json);
                String name = node.path("tool").asText("");
                if (!name.isEmpty() && !"finish".equals(name)) {
                    Map<String, Object> args = new LinkedHashMap<>();
                    JsonNode a = node.path("arguments");
                    if (a.isObject()) {
                        a.fields().forEachRemaining(e -> args.put(e.getKey(), e.getValue().asText()));
                    }
                    calls.add(new ToolCallResult.ToolCall(name, args));
                }
            } catch (Exception ignore) {
                // 解析不出就当普通回答，交给上层收尾
            }
        }
        if (onProgress != null) onProgress.accept("[工具] 文本回复已到达，正在解析函数调用…");
        return new ToolCallResult(reply, calls, false);
    }

    /** 从模型回复里抽第一个完整 JSON 对象（容忍围栏与前后废话） */
    static String extractJson(String raw) {
        if (raw == null) return "";
        String s = raw.replace("\r", "");
        int start = s.indexOf('{');
        if (start < 0) return "";
        int depth = 0;
        boolean inStr = false;
        boolean esc = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
                continue;
            }
            if (c == '"') { inStr = true; continue; }
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return s.substring(start, i + 1);
            }
        }
        return "";
    }

    static Map<String, String> user(String content) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("role", "user");
        m.put("content", content);
        return m;
    }
}