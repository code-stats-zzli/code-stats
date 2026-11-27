package com.omni.business.assistance.workbench.agent.tool;

/**
 * 工具执行上下文：当前任务的工作目录（文件系统根）与写权限开关。
 *
 * <p>由 Agent 核心循环（FunctionCallAgentService）在每次调用时构建，
 * 工具类无需自行解析工作目录，统一从上下文中取。</p>
 */
public class ToolContext {

    /** 当前项目工作目录（LLM 的"文件系统根"，相对路径一律基于它解析） */
    private String root;

    /** 是否允许写文件（write_file 等破坏性工具依赖此开关） */
    private boolean allowWrite;

    public ToolContext() {}

    public ToolContext(String root, boolean allowWrite) {
        this.root = root;
        this.allowWrite = allowWrite;
    }

    public String getRoot() {
        return root;
    }

    public void setRoot(String root) {
        this.root = root;
    }

    public boolean isAllowWrite() {
        return allowWrite;
    }

    public void setAllowWrite(boolean allowWrite) {
        this.allowWrite = allowWrite;
    }
}
