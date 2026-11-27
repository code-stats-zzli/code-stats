package com.omni.business.assistance.workbench.agent.tool.cmd;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 压缩打包：把目录或文件压缩成 zip 包，用于备份、导出、归档 */
@Component
public class PackTool implements AgentTool {

    @Override
    public String name() { return "pack"; }

    @Override
    public String label() { return "压缩打包"; }

    @Override
    public String group() { return "cmd"; }

    @Override
    public String description() {
        return "[命令执行]把目录或文件压缩成 zip 包，用于备份、导出、归档；返回生成的压缩包路径";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("src", Map.of("type", "string", "description", "要压缩的目录或文件路径（可多个，逗号分隔）"));
        props.put("to", Map.of("type", "string", "description", "输出 zip 路径（缺省为 src 同目录同名 .zip）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("src"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String src = AgentToolRegistry.str(args, "src");
        String to = AgentToolRegistry.str(args, "to");
        if (src == null || src.isEmpty()) return AgentToolResult.fail("缺少 src 参数");
        Path outZip;
        try {
            String[] items = src.split(",");
            java.util.List<Path> srcs = new java.util.ArrayList<>();
            for (String it : items) {
                Path p = AgentToolRegistry.resolve(ctx.getRoot(), it.trim(), false);
                if (p != null && Files.exists(p)) srcs.add(p);
            }
            if (srcs.isEmpty()) return AgentToolResult.fail("src 目标不存在");
            if (to != null && !to.trim().isEmpty()) {
                outZip = AgentToolRegistry.resolve(ctx.getRoot(), to.trim(), false);
            } else {
                outZip = java.nio.file.Paths.get(String.valueOf(srcs.get(0).toAbsolutePath().normalize()) + ".zip");
            }
            if (outZip.getParent() != null) Files.createDirectories(outZip.getParent());
            try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(
                    Files.newOutputStream(outZip))) {
                byte[] buf = new byte[8192];
                for (Path p : srcs) {
                    packZip(p, p.getFileName().toString(), zos, buf);
                }
            }
            return AgentToolResult.ok("已打包: " + outZip + "（" + Files.size(outZip) + " 字节）");
        } catch (Exception e) {
            return AgentToolResult.fail("打包失败: " + e.getMessage());
        }
    }

    private void packZip(Path src, String baseName, java.util.zip.ZipOutputStream zos, byte[] buf) throws IOException {
        if (Files.isDirectory(src)) {
            try (var stream = Files.list(src)) {
                var list = stream.sorted().collect(java.util.stream.Collectors.toList());
                for (Path child : list) {
                    packZip(child, baseName + "/" + child.getFileName(), zos, buf);
                }
            }
        } else {
            zos.putNextEntry(new java.util.zip.ZipEntry(baseName));
            try (InputStream in = Files.newInputStream(src)) {
                int n;
                while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
            }
            zos.closeEntry();
        }
    }
}
