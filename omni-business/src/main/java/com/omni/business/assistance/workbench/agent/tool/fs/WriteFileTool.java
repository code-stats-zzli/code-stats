package com.omni.business.assistance.workbench.agent.tool.fs;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 写入文件：把内容写入项目内文件（自动创建父目录，仅 allowWrite=true 时可用） */
@Component
public class WriteFileTool implements AgentTool {

    @Override
    public String name() { return "write_file"; }

    @Override
    public String label() { return "写入文件"; }

    @Override
    public String group() { return "fs"; }

    @Override
    public String description() {
        return "[文件系统]把内容写入项目内文件（自动创建父目录，仅 allowWrite=true 时可用）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("path", Map.of("type", "string", "description", "文件绝对或相对项目根路径"));
        props.put("content", Map.of("type", "string", "description", "写入的内容"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("path", "content"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (ctx == null || !ctx.isAllowWrite()) {
            return AgentToolResult.fail("当前权限不允许写入文件（allowWrite=false）");
        }
        String path = AgentToolRegistry.str(args, "path");
        if (path == null || path.trim().isEmpty()) return AgentToolResult.fail("path 参数必须提供");
        Path p = AgentToolRegistry.resolve(ctx.getRoot(), path, false);
        if (p == null) return AgentToolResult.fail("path 参数必须提供");
        String content = AgentToolRegistry.str(args, "content");
        if (content == null) content = "";
        try {
            Path parent = p.getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.write(p, content.getBytes(StandardCharsets.UTF_8));
            return AgentToolResult.ok("已写入 " + p + "（" + content.length() + " 字符）");
        } catch (Exception e) {
            return AgentToolResult.fail("写入文件失败: " + e.getMessage());
        }
    }
}
