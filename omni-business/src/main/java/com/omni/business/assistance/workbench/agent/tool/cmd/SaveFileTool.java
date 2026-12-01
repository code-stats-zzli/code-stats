package com.omni.business.assistance.workbench.agent.tool.cmd;

import com.omni.business.assistance.officesuite.service.FileResourceService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 保存文件：把文本/Base64 内容写入 resources/download/ 下载资源目录，
 * 返回绝对路径与下载链接。用作"生成文件"的统一落盘工具（可被 doc_export 等成果复用）。
 */
@Component
public class SaveFileTool implements AgentTool {

    @Autowired
    private FileResourceService fileResourceService;

    @Override
    public String name() { return "save_file"; }

    @Override
    public String label() { return "保存文件"; }

    @Override
    public String group() { return "cmd"; }

    @Override
    public String description() {
        return "[命令执行]把文本内容或 Base64 二进制写入 resources/download/ 下载目录并返回绝对路径与下载链接；适合生成报表、脚本、数据文件等（无需 doc_export 富文本场景）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("fileName", Map.of("type", "string", "description", "文件名（含扩展名，如 report.csv、script.py）"));
        props.put("content", Map.of("type", "string", "description", "文本内容（UTF-8）"));
        props.put("base64", Map.of("type", "string", "description", "Base64 二进制内容（与 content 二选一，适合图片/压缩包）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("fileName"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String fileName = AgentToolRegistry.str(args, "fileName");
        if (fileName == null || fileName.trim().isEmpty()) {
            return AgentToolResult.fail("fileName 参数必须提供");
        }
        try {
            Map<String, Object> saved;
            String base64 = AgentToolRegistry.str(args, "base64");
            if (base64 != null && !base64.trim().isEmpty()) {
                saved = fileResourceService.storeBase64(base64.trim(), fileName);
            } else {
                String content = AgentToolRegistry.str(args, "content");
                if (content == null) content = "";
                saved = fileResourceService.storeText(content, fileName);
            }
            return AgentToolResult.ok(AgentToolRegistry.json(saved));
        } catch (Exception e) {
            return AgentToolResult.fail("保存文件失败: " + e.getMessage());
        }
    }
}
