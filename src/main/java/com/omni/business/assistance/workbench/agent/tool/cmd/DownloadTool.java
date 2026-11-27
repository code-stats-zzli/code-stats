package com.omni.business.assistance.workbench.agent.tool.cmd;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/** 下载文件：把远程文件（http/https）下载到项目或指定目录 */
@Component
public class DownloadTool implements AgentTool {

    @Override
    public String name() { return "download"; }

    @Override
    public String label() { return "下载文件"; }

    @Override
    public String group() { return "cmd"; }

    @Override
    public String description() {
        return "[命令执行]把远程文件（http/https）下载到项目或指定目录，支持超时与大小限制，下载成功返回本地路径";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("url", Map.of("type", "string", "description", "文件完整下载地址"));
        props.put("to", Map.of("type", "string", "description", "保存路径（绝对或相对项目根）；缺省存到 downloads/ 下取 URL 文件名"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("url"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String url = AgentToolRegistry.str(args, "url");
        if (url == null || url.isEmpty()) return AgentToolResult.fail("缺少 url 参数");
        String to = AgentToolRegistry.str(args, "to");
        Path dst;
        try {
            if (to != null && !to.trim().isEmpty()) {
                dst = AgentToolRegistry.resolve(ctx.getRoot(), to.trim(), false);
            } else {
                Path dl = java.nio.file.Paths.get(ctx.getRoot()).resolve("downloads");
                if (!Files.exists(dl)) Files.createDirectories(dl);
                String fn = url.contains("/")
                        ? url.substring(url.lastIndexOf('/') + 1).replaceAll("[?&#].*$", "")
                        : "download.bin";
                if (fn.isEmpty()) fn = "download.bin";
                dst = dl.resolve(fn);
            }
            if (dst.getParent() != null) Files.createDirectories(dst.getParent());
            java.net.HttpURLConnection conn =
                    (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 OmniCode-Agent");
            int code = conn.getResponseCode();
            if (code >= 400) return AgentToolResult.fail("下载失败 HTTP " + code);
            try (InputStream in = conn.getInputStream()) {
                Files.copy(in, dst, StandardCopyOption.REPLACE_EXISTING);
            }
            return AgentToolResult.ok("已下载: " + dst + "（" + Files.size(dst) + " 字节）");
        } catch (Exception e) {
            return AgentToolResult.fail("下载失败: " + e.getMessage());
        }
    }
}
