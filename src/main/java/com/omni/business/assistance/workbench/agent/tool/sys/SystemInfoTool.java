package com.omni.business.assistance.workbench.agent.tool.sys;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 系统信息：获取当前运行环境信息（OS / 用户目录 / 工作目录 / JDK 版本） */
@Component
public class SystemInfoTool implements AgentTool {

    @Override
    public String name() { return "system_info"; }

    @Override
    public String label() { return "系统信息"; }

    @Override
    public String group() { return "sys"; }

    @Override
    public String description() {
        return "[系统信息]获取当前运行环境信息（OS / 用户目录 / 工作目录 / JDK 版本 / 项目根）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", Map.of());
        m.put("required", java.util.List.of());
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("os", System.getProperty("os.name"));
        m.put("os_arch", System.getProperty("os.arch"));
        m.put("user_dir", System.getProperty("user.dir"));
        m.put("java_version", System.getProperty("java.version"));
        m.put("project_root", ctx == null ? null : ctx.getRoot());
        return AgentToolResult.ok(AgentToolRegistry.json(m));
    }
}
