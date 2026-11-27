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
 * 内容批量搜索：按内容关键字/正则/多条件组合批量搜索代码（支持 AND 组合、忽略大小写、上下文）。
 */
@Component
public class GrepSearchTool implements AgentTool {

    @Override
    public String name() { return "grep_search"; }

    @Override
    public String label() { return "内容批量搜索"; }

    @Override
    public String group() { return "fs"; }

    @Override
    public String description() {
        return "[文件系统]在项目里按内容关键字/正则/多条件组合批量搜索（支持多个关键字同时出现、忽略大小写、显示命中行号与上下文），用于找函数定义/报错位置/配置项在哪用到；比 search_code 更强";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("pattern", Map.of("type", "string", "description", "搜索的正则/关键字（如 @Autowired / public.*save.*\\("));
        props.put("ext", Map.of("type", "string", "description", "扩展名过滤（可多个逗号分隔）"));
        props.put("dir", Map.of("type", "string", "description", "限定子目录（相对项目根）"));
        props.put("mustContain", Map.of("type", "string", "description", "可选：必须同时包含的另一个关键字（多条件 AND 组合）"));
        props.put("caseSensitive", Map.of("type", "string", "description", "是否区分大小写（true/false，默认 false）"));
        props.put("context", Map.of("type", "string", "description", "命中行前后各带几行上下文（默认 0）"));
        props.put("limit", Map.of("type", "string", "description", "最多命中文件数（默认 30，最大 60）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("pattern"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String pat = AgentToolRegistry.str(args, "pattern");
        if (pat == null || pat.trim().isEmpty()) return AgentToolResult.fail("缺少 pattern 参数");
        String ext = AgentToolRegistry.str(args, "ext");
        String dir = AgentToolRegistry.str(args, "dir");
        String must = AgentToolRegistry.str(args, "mustContain");
        String cs = AgentToolRegistry.str(args, "caseSensitive");
        String ctxS = AgentToolRegistry.str(args, "context");
        String limitS = AgentToolRegistry.str(args, "limit");
        boolean caseSensitive = "true".equalsIgnoreCase(cs);
        int cctx = 0;
        if (ctxS != null && !ctxS.trim().isEmpty()) {
            try { cctx = Math.min(5, Integer.parseInt(ctxS.trim())); } catch (Exception ignored) {}
        }
        int limit = 30;
        if (limitS != null && !limitS.trim().isEmpty()) {
            try { limit = Math.min(60, Integer.parseInt(limitS.trim())); } catch (Exception ignored) {}
        }
        Path base = (dir != null && !dir.trim().isEmpty())
                ? AgentToolRegistry.resolve(ctx.getRoot(), dir.trim(), true) : Paths.get(ctx.getRoot());
        try {
            return AgentToolResult.ok(grepSearch(base, pat.trim(), ext, must, caseSensitive, cctx, limit));
        } catch (Exception e) {
            return AgentToolResult.fail("搜索失败: " + e.getMessage());
        }
    }

    private String grepSearch(Path base, String pattern, String ext, String must,
                              boolean caseSensitive, int ctx, int limit) {
        if (!Files.isDirectory(base)) return "目录不存在: " + base;
        final java.util.regex.Pattern p;
        try {
            p = caseSensitive
                    ? java.util.regex.Pattern.compile(pattern)
                    : java.util.regex.Pattern.compile(pattern, java.util.regex.Pattern.CASE_INSENSITIVE);
        } catch (Exception e) {
            return "正则非法: " + e.getMessage();
        }
        final java.util.regex.Pattern mustP = (must != null && !must.trim().isEmpty())
                ? java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(must.trim()),
                        caseSensitive ? 0 : java.util.regex.Pattern.CASE_INSENSITIVE)
                : null;
        final String[] exts = splitExts(ext);

        StringBuilder sb = new StringBuilder();
        final int[] files = {0};
        final int[] lines = {0};
        try (var stream = Files.walk(base).limit(40000)) {
            stream.filter(Files::isRegularFile).forEach(f -> {
                if (files[0] >= limit) return;
                String name = f.getFileName().toString();
                if (exts != null) {
                    boolean ok = false;
                    for (String e : exts) {
                        if (name.toLowerCase().endsWith("." + e)) { ok = true; break; }
                    }
                    if (!ok) return;
                }
                try {
                    java.util.List<String> list = Files.readAllLines(f, java.nio.charset.StandardCharsets.UTF_8);
                    if (list.size() > 100000) return;
                    boolean fileHit = false;
                    StringBuilder fileLines = new StringBuilder();
                    for (int i = 0; i < list.size(); i++) {
                        String line = list.get(i);
                        if (!p.matcher(line).find()) continue;
                        if (mustP != null && !mustP.matcher(line).find()) continue;
                        fileHit = true;
                        int startLn = Math.max(0, i - ctx);
                        int endLn = Math.min(list.size() - 1, i + ctx);
                        if (ctx == 0) {
                            fileLines.append("  ").append(i + 1).append(": ").append(truncate(line, 300)).append("\n");
                        } else {
                            fileLines.append("  行 ").append(i + 1).append(": ").append(truncate(line, 300)).append("\n");
                            for (int j = startLn; j <= endLn; j++) {
                                if (j == i) continue;
                                fileLines.append("      …").append(j + 1).append(": ")
                                        .append(truncate(list.get(j), 150)).append("\n");
                            }
                        }
                        lines[0]++;
                        if (lines[0] >= 200) break;
                    }
                    if (fileHit) {
                        files[0]++;
                        String rel;
                        try { rel = base.toAbsolutePath().relativize(f.toAbsolutePath()).toString(); }
                        catch (Exception e) { rel = f.toString(); }
                        sb.append("=== ").append(rel).append(" ===\n");
                        sb.append(fileLines);
                        if (lines[0] >= 200) sb.append("…（命中行达到 200 上限）\n");
                    }
                } catch (Exception ignored) {}
            });
            if (files[0] == 0) return "未命中内容（pattern: " + pattern
                    + (must != null && !must.isEmpty() ? "，且含: " + must : "") + "）";
            sb.insert(0, "命中 " + files[0] + " 个文件、共 " + lines[0] + " 行：\n\n");
            if (files[0] >= limit) sb.append("…（达到文件数上限 ").append(limit).append("）\n");
            return AgentToolRegistry.truncate(sb.toString(), 200000);
        } catch (java.io.IOException e) {
            return "搜索失败: " + e.getMessage();
        }
    }

    private String truncate(String s, int max) {
        return AgentToolRegistry.truncate(s, max);
    }

    private String[] splitExts(String ext) {
        if (ext == null || ext.trim().isEmpty()) return null;
        String[] arr = ext.split(",");
        for (int i = 0; i < arr.length; i++) arr[i] = arr[i].trim().toLowerCase();
        return arr;
    }
}
