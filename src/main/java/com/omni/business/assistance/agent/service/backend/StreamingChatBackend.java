package com.omni.business.assistance.agent.service.backend;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 流式聊天后端策略接口。
 * <p>实现该接口的后端可通过 {@code /agent/api/chat/stream} 以 SSE 方式逐字输出。
 * 不实现该接口的后端在流式请求时会被 {@code AIChatService} 回退为全量返回。</p>
 */
public interface StreamingChatBackend {

    /** 后端唯一名称，与 {@link ChatBackend#getName()} 一致 */
    String getName();

    /** 流式读取：onReasoning 回调思考过程，onContent 回调回答正文 */
    void chatStream(String model,
                    List<Map<String, String>> messages,
                    double temperature,
                    String customUrl,
                    String customKey,
                    Consumer<String> onReasoning,
                    Consumer<String> onContent) throws Exception;
}
