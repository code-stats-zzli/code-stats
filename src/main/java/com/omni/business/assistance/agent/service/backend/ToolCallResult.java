package com.omni.business.assistance.agent.service.backend;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 原生函数调用的返回结果。
 *
 * <p>与纯文本回答不同，支持 tools 的后端会返回 0..N 个结构化调用：
 * {@code {"name":"tree","arguments":{"path":"src","depth":2}}}。
 * 这里的 {@code arguments} 已经是 Java 对象，调用方直接交给确定性校验层，
 * 不需要也不允许再从字符串里"猜"参数。</p>
 */
public final class ToolCallResult {

    /** 模型除工具调用外产生的文本（可能为空） */
    public final String content;
    /** 工具调用列表（有序） */
    public final List<ToolCall> calls;
    /** 后端是否原生支持 tools；false 表示走的是文本 prompt 兜底 */
    public final boolean nativeTools;

    public ToolCallResult(String content, List<ToolCall> calls, boolean nativeTools) {
        this.content = content == null ? "" : content;
        this.calls = calls == null ? Collections.<ToolCall>emptyList()
                : Collections.unmodifiableList(new ArrayList<>(calls));
        this.nativeTools = nativeTools;
    }

    public boolean hasCalls() {
        return !calls.isEmpty();
    }

    /** 单个函数调用 */
    public static final class ToolCall {
        public final String name;
        public final Map<String, Object> arguments;

        public ToolCall(String name, Map<String, Object> arguments) {
            this.name = name == null ? "" : name;
            this.arguments = arguments == null ? new LinkedHashMap<String, Object>() : arguments;
        }

        @Override
        public String toString() {
            return name + "(" + arguments + ")";
        }
    }
}
