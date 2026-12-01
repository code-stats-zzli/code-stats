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

/**
 * 模糊查找文件：在项目里按文件名或路径片段/*通配批量模糊查找多个文件。
 */
@Component
public class FuzzyFindTool implements AgentTool {

    @Override
    public String name() { return "fuzzy_find"; }

    @Override
    public String label() { return "模糊查找文件"; }

    @Override
    public String group() { return "fs"; }

    @Override
    public String description() {
        return "[文件系统]在项目里按文件名或路径片段/*通配批量模糊查找多个文件（支持 * ? 通配与子串匹配），用于定位记不得全名/有一批相似名的文件；返回匹配文件相对路径列表";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("pattern", Map.of("type", "string", "description", "文件名或路径片段，支持 * 通配，如 *Controller*.java / Mapper / service/impl"));
        props.put("ext", Map.of("type", "string", "description", "扩展名过滤（可多个逗号分隔，如 java,ts,vue）"));
        props.put("dir", Map.of("type", "string", "description", "只在指定子目录下搜（相对项目根），缺省全项目"));
        props.put("limit", Map.of("type", "string", "description", "最多返回条数（默认 30，最大 100）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("pattern"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String pattern = AgentToolRegistry.str(args, "pattern");
        if (pattern == null || pattern.trim().isEmpty()) return AgentToolResult.fail("缺少 pattern 参数");
        String ext = AgentToolRegistry.str(args, "ext");
        String dir = AgentToolRegistry.str(args, "dir");
        String limitS = AgentToolRegistry.str(args, "limit");
        int limit = 30;
        if (limitS != null && !limitS.trim().isEmpty()) {
            try { limit = Math.min(100, Integer.parseInt(limitS.trim())); } catch (Exception ignored) {}
        }
        Path base = (dir != null && !dir.trim().isEmpty())
                ? AgentToolRegistry.resolve(ctx.getRoot(), dir.trim(), true) : Paths.get(ctx.getRoot());
        try {
            return AgentToolResult.ok(fuzzyFind(base, pattern.trim(), ext, limit));
        } catch (Exception e) {
            return AgentToolResult.fail("查找失败: " + e.getMessage());
        }
    }

    private String fuzzyFind(Path base, String pattern, String ext, int limit) {
        if (!Files.isDirectory(base)) return "目录不存在: " + base;
        String lower = pattern.toLowerCase();
        final String regex = buildGlobRegex(pattern);
        final java.util.regex.Pattern p = regex != null ? java.util.regex.Pattern.compile(regex) : null;
        final String[] exts = splitExts(ext);

        StringBuilder sb = new StringBuilder();
        final int[] count = {0};
        try (var stream = Files.walk(base).limit(40000)) {
            stream.filter(Files::isRegularFile).forEach(f -> {
                if (count[0] >= limit) return;
                String name = f.getFileName().toString();
                if (exts != null) {
                    boolean ok = false;
                    for (String e : exts) {
                        if (name.toLowerCase().endsWith("." + e)) { ok = true; break; }
                    }
                    if (!ok) return;
                }
                boolean hit;
                if (p != null) {
                    hit = p.matcher(name).find();
                } else {
                    hit = name.toLowerCase().contains(lower);
                }
                if (hit) {
                    count[0]++;
                    String rel;
                    try { rel = base.toAbsolutePath().relativize(f.toAbsolutePath()).toString(); }
                    catch (Exception e) { rel = f.toString(); }
                    sb.append(rel).append("\n");
                }
            });
            if (count[0] == 0) return "未找到匹配文件（pattern: " + pattern + "）";
            sb.insert(0, "匹配 " + count[0] + " 个文件：\n");
            if (count[0] >= limit) sb.append("…（达到返回条数上限 ").append(limit).append("）\n");
            return sb.toString();
        } catch (java.io.IOException e) {
            return "查找失败: " + e.getMessage();
        }
    }

    private String buildGlobRegex(String pattern) {
        if (pattern == null || (!pattern.contains("*") && !pattern.contains("?"))) return null;
        StringBuilder rb = new StringBuilder("(?i).*");
        for (char ch : pattern.toCharArray()) {
            if (ch == '*') rb.append(".*");
            else if (ch == '?') rb.append('.');
            else if ("\\.[]{}()+-^$|".indexOf(ch) >= 0) rb.append('\\').append(ch);
            else rb.append(ch);
        }
        rb.append(".*");
        return rb.toString();
    }

    private String[] splitExts(String ext) {
        if (ext == null || ext.trim().isEmpty()) return null;
        String[] arr = ext.split(",");
        for (int i = 0; i < arr.length; i++) arr[i] = arr[i].trim().toLowerCase();
        return arr;
    }
}
