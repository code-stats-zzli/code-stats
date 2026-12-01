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

/** 读取文件：读取项目内指定文件的文本内容，用于查看源码、配置文件 */
@Component
public class ReadFileTool implements AgentTool {

    @Override
    public String name() { return "read_file"; }

    @Override
    public String label() { return "读取文件"; }

    @Override
    public String group() { return "fs"; }

    @Override
    public String description() {
        return "[文件系统]读取项目内指定文件的文本内容，用于查看源码、配置文件，返回内容（最大 200000 字符）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("path", Map.of("type", "string", "description", "文件绝对或相对项目根路径"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("path"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String path = AgentToolRegistry.str(args, "path");
        if (path == null || path.trim().isEmpty()) return AgentToolResult.fail("path 参数必须提供");
        Path p = AgentToolRegistry.resolve(ctx.getRoot(), path, false);
        if (p == null) return AgentToolResult.fail("path 参数必须提供");
        if (!Files.exists(p)) return AgentToolResult.fail("文件不存在: " + p);
        try {
            byte[] b = Files.readAllBytes(p);
            String content = new String(b, StandardCharsets.UTF_8);
            return AgentToolResult.ok(AgentToolRegistry.truncate(content, 200000));
        } catch (Exception e) {
            return AgentToolResult.fail("读取文件失败: " + e.getMessage());
        }
    }
}
