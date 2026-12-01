package com.omni.business.assistance.workbench.agent.tool;

import java.util.Map;

/**
 * Agent 工具基准接口（统一工具注册表契约）。
 *
 * <p>每个工具都是独立的 {@code @Component} 类，实现本接口即可被
 * {@link AgentToolRegistry} 自动发现并注册到 Agent 工具清单。</p>
 *
 * <p>工具元信息（name / label / group / description / parameters）一方面是
 * {@code /functions}、{@code /tools} 端点的数据源，另一方面被组装进 System Prompt
 * 作为 LLM 的"可用工具清单"；{@link #execute(ToolContext)} 是唯一执行入口，
 * 所有工具经由 {@link AgentToolRegistry#execute} 统一调用。</p>
 */
public interface AgentTool {

    /** 工具编码（唯一，LLM 以它发起调用，如 read_file / db_query） */
    String name();

    /** 界面中文名称（tool_call / tool_result 事件与列表展示用，如 读取文件） */
    String label();

    /** 工具分组（fs / cmd / net / ssh / db / sys / mem / office / disk / transfer） */
    String group();

    /** 功能描述（注入 System Prompt，说明适用场景与用法） */
    String description();

    /**
     * 完整参数描述（JSON Schema：type / properties / required），
     * 供 LLM 了解每个参数的类型、含义与必填性。
     */
    Map<String, Object> parameters();

    /**
     * 统一执行方法：工具真正做的事都在这。
     *
     * @param ctx 执行上下文（工作目录 + 写权限）
     * @param args 调用参数（已从 JSON 转换为 Java 对象）
     * @return 统一结果（success / output / error）
     */
    AgentToolResult execute(ToolContext ctx, Map<String, Object> args);
}
