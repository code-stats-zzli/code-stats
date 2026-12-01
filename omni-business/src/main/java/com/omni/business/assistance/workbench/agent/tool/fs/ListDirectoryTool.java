package com.omni.business.assistance.workbench.agent.tool.fs;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/** 列出目录：列出目录下的文件与子目录（单层） */
@Component
public class ListDirectoryTool implements AgentTool {

    @Override
    public String name() { return "list_directory"; }

    @Override
    public String label() { return "列出目录"; }

    @Override
    public String group() { return "fs"; }

    @Override
    public String description() {
        return "[文件系统]列出目录下的文件与子目录（单层，用于展开项目局部结构）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("path", Map.of("type", "string", "description", "目录绝对或相对项目根路径，缺省为项目根"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of());
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String path = AgentToolRegistry.str(args, "path");
        Path p = AgentToolRegistry.resolve(ctx.getRoot(), path, true);
        if (p == null) p = Paths.get(ctx.getRoot());
        if (!Files.isDirectory(p)) return AgentToolResult.fail("目录不存在: " + p);
        try {
            StringBuilder sb = new StringBuilder();
            try (var stream = Files.list(p)) {
                stream.sorted().forEach(f -> sb.append(Files.isDirectory(f) ? "[DIR] " : "      ")
                        .append(f.getFileName()).append("\n"));
            }
            return AgentToolResult.ok(sb.toString());
        } catch (Exception e) {
            return AgentToolResult.fail("列目录失败: " + e.getMessage());
        }
    }
}
