package com.omni.business.assistance.workbench.agent.tool;

/**
 * 工具统一执行结果。
 *
 * <p>所有 Agent 工具通过 {@link AgentTool#execute(ToolContext)} 返回本对象，
 * 由 {@link AgentToolRegistry} 统一回填给 LLM（success/output/error/durationMs）。</p>
 */
public class AgentToolResult {
    public boolean success = false;
    public String output = "";
    public String error;
    public long durationMs;

    public AgentToolResult() {}

    public static AgentToolResult ok(String output) {
        AgentToolResult r = new AgentToolResult();
        r.success = true;
        r.output = output == null ? "" : output;
        return r;
    }

    public static AgentToolResult fail(String error) {
        AgentToolResult r = new AgentToolResult();
        r.success = false;
        r.error = error;
        return r;
    }
}
