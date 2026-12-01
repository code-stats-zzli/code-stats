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
 * 项目结构总览：一次返回整个项目的裁剪目录树（目录+文件，忽略噪音目录，默认深度 3）。
 * <p>比逐层 list_directory 高效得多，规则要求"先调它拿全貌再定向 read_file"。</p>
 */
@Component
public class ProjectStructureTool implements AgentTool {

    private static final java.util.Set<String> NOISE_DIRS;
    static {
        java.util.Set<String> s = new java.util.HashSet<>();
        s.add(".git"); s.add(".idea"); s.add(".svn"); s.add(".hg"); s.add("target");
        s.add("node_modules"); s.add("build"); s.add("dist"); s.add(".gradle");
        s.add(".mvn"); s.add("out"); s.add("tmp"); s.add("bin"); s.add("obj");
        s.add(".vscode"); s.add(".cortexkit"); s.add(".sgrdapp"); s.add(".workbuddy");
        s.add(".settings"); s.add("logs"); s.add("coverage");
        NOISE_DIRS = java.util.Collections.unmodifiableSet(s);
    }

    private static final int MAX_OUTPUT = 200000;

    @Override
    public String name() { return "project_structure"; }

    @Override
    public String label() { return "项目结构总览"; }

    @Override
    public String group() { return "fs"; }

    @Override
    public String description() {
        return "[文件系统]一次返回当前项目的裁剪目录树总览（目录+文件，忽略 .git/target/node_modules/.idea 等噪音目录，默认深度 3，最大 6），用于快速理解项目结构；比逐层 list_directory 高效得多，先调它拿全貌再定向 read_file";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("path", Map.of("type", "string", "description", "起始目录（缺省项目根）"));
        props.put("depth", Map.of("type", "string", "description", "递归深度，默认 3，最大 6"));
        props.put("withFiles", Map.of("type", "string", "description", "是否列出文件：true/false，默认 true（false 只列目录）"));
        props.put("ext", Map.of("type", "string", "description", "只关注哪些扩展名（逗号分隔，如 java,xml）；留空全部"));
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

        int depth = 3;
        String depthS = AgentToolRegistry.str(args, "depth");
        if (depthS != null && !depthS.trim().isEmpty()) {
            try {
                int d = Integer.parseInt(depthS.trim().replaceAll("\\.0$", ""));
                if (d >= 1 && d <= 6) depth = d;
            } catch (Exception ignored) {}
        }
        boolean withFiles = !"false".equalsIgnoreCase(AgentToolRegistry.str(args, "withFiles"));
        String ext = AgentToolRegistry.str(args, "ext");

        StringBuilder sb = new StringBuilder();
        sb.append("【项目结构】").append(p).append("\n");
        int[] fileCount = new int[1];
        int[] dirCount = new int[1];
        buildStructureTree(p, 0, depth, withFiles, ext, sb, fileCount, dirCount);
        if (sb.length() > MAX_OUTPUT) {
            sb.setLength(MAX_OUTPUT);
            sb.append("\n…（超出 200000 字展示上限，已裁剪）\n");
        }
        sb.append("（共 ").append(dirCount[0]).append(" 目录 / ").append(fileCount[0]).append(" 文件）\n");
        return AgentToolResult.ok(sb.toString());
    }

    private void buildStructureTree(Path dir, int level, int maxDepth, boolean withFiles,
                                    String ext, StringBuilder sb, int[] fileCount, int[] dirCount) {
        if (level > maxDepth) return;
        if (sb.length() > MAX_OUTPUT) return;
        java.util.List<Path> dirs = new java.util.ArrayList<>();
        java.util.List<Path> files = new java.util.ArrayList<>();
        try (var stream = Files.list(dir)) {
            stream.sorted().forEach(f -> {
                if (Files.isDirectory(f)) {
                    if (!NOISE_DIRS.contains(f.getFileName().toString())) dirs.add(f);
                } else if (Files.isRegularFile(f)) {
                    if (ext == null || ext.trim().isEmpty()
                            || matchesExt(f.getFileName().toString(), ext)) files.add(f);
                }
            });
        } catch (Exception ignored) {}
        for (Path d : dirs) {
            dirCount[0]++;
            indent(sb, level);
            sb.append("▦ ").append(d.getFileName()).append("/\n");
            buildStructureTree(d, level + 1, maxDepth, withFiles, ext, sb, fileCount, dirCount);
        }
        if (withFiles) {
            for (Path f : files) {
                fileCount[0]++;
                indent(sb, level);
                sb.append("  ").append(f.getFileName()).append("\n");
            }
        }
    }

    private boolean matchesExt(String name, String extSpec) {
        String n = name.toLowerCase();
        for (String e : extSpec.split(",")) {
            if (n.endsWith("." + e.trim().toLowerCase())) return true;
        }
        return false;
    }

    private void indent(StringBuilder sb, int level) {
        for (int i = 0; i < level; i++) sb.append("  ");
    }
}
