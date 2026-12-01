package com.omni.business.assistance.workbench.agent.tool.cmd;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 解压：解压 zip 归档到指定目录，配合 download/pack 完成文件传输闭环 */
@Component
public class UnpackTool implements AgentTool {

    @Override
    public String name() { return "unpack"; }

    @Override
    public String label() { return "解压"; }

    @Override
    public String group() { return "cmd"; }

    @Override
    public String description() {
        return "[命令执行]解压 zip 归档到指定目录，支持 zip；配合 download/pack 完成文件传输闭环；返回解压目标路径";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("src", Map.of("type", "string", "description", "zip 压缩包路径"));
        props.put("to", Map.of("type", "string", "description", "解压目标目录（缺省为压缩包同目录同名目录）"));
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
        Path zip = AgentToolRegistry.resolve(ctx.getRoot(), src.trim(), false);
        if (zip == null || !Files.exists(zip)) return AgentToolResult.fail("压缩包不存在: " + src);
        Path dst;
        try {
            if (to != null && !to.trim().isEmpty()) {
                dst = AgentToolRegistry.resolve(ctx.getRoot(), to.trim(), false);
            } else {
                String fn = zip.getFileName().toString();
                fn = fn.endsWith(".zip") ? fn.substring(0, fn.length() - 4) : fn + "_unzip";
                dst = zip.getParent() != null ? zip.getParent().resolve(fn) : java.nio.file.Paths.get(fn);
            }
            Files.createDirectories(dst);
            int count = 0;
            try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
                    Files.newInputStream(zip))) {
                java.util.zip.ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    Path out = dst.resolve(entry.getName()).normalize();
                    if (!out.startsWith(dst.toAbsolutePath())) continue;  // 防 zip 目录穿越
                    if (entry.isDirectory()) {
                        Files.createDirectories(out);
                    } else {
                        if (out.getParent() != null) Files.createDirectories(out.getParent());
                        Files.copy(zis, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        count++;
                    }
                    zis.closeEntry();
                }
            }
            return AgentToolResult.ok("已解压 " + count + " 个文件到: " + dst);
        } catch (Exception e) {
            return AgentToolResult.fail("解压失败: " + e.getMessage());
        }
    }
}
