package com.omni.business.assistance.workbench.agent.tool.fs;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/** 搜索代码：在项目目录内按关键字/扩展名搜索文件或代码片段 */
@Component
public class SearchCodeTool implements AgentTool {

    @Override
    public String name() { return "search_code"; }

    @Override
    public String label() { return "搜索代码"; }

    @Override
    public String group() { return "fs"; }

    @Override
    public String description() {
        return "[文件系统]在项目目录内按关键字/扩展名搜索文件或代码片段，返回包含关键字的文件位置（文件>200KB 跳过，最多 4000 文件/40 命中）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("keyword", Map.of("type", "string", "description", "搜索关键字"));
        props.put("ext", Map.of("type", "string", "description", "文件扩展名过滤，如 java/ts/vue"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("keyword"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String keyword = AgentToolRegistry.str(args, "keyword");
        if (keyword == null || keyword.isEmpty()) return AgentToolResult.fail("缺少 keyword 参数");
        String ext = AgentToolRegistry.str(args, "ext");
        Path root = Paths.get(ctx.getRoot());
        try {
            return AgentToolResult.ok(searchProject(root, keyword, ext));
        } catch (Exception e) {
            return AgentToolResult.fail("搜索失败: " + e.getMessage());
        }
    }

    private String searchProject(Path root, String keyword, String ext) throws java.io.IOException {
        StringBuilder sb = new StringBuilder();
        final int[] count = {0};
        if (!Files.isDirectory(root)) return "目录不存在: " + root;
        Files.walk(root)
                .limit(4000)
                .filter(Files::isRegularFile)
                .filter(p -> ext == null || ext.isEmpty()
                        || p.getFileName().toString().toLowerCase().endsWith("." + ext.toLowerCase()))
                .forEach(p -> {
                    if (count[0] >= 40) return;
                    try {
                        byte[] b = Files.readAllBytes(p);
                        if (b.length > 200000) return;
                        String text = new String(b, StandardCharsets.UTF_8);
                        if (text.contains(keyword)) {
                            count[0]++;
                            sb.append(p.getFileName()).append(" (")
                                    .append(p.toAbsolutePath().getParent()).append(")\n");
                        }
                    } catch (Exception ignored) {}
                });
        sb.append("共 ").append(count[0]).append(" 处相关文件");
        return sb.toString();
    }
}
