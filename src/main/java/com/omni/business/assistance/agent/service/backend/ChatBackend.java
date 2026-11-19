package com.omni.business.assistance.agent.service.backend;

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
}