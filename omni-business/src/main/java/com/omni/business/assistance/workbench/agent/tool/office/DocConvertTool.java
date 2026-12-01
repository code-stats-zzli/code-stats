package com.omni.business.assistance.workbench.agent.tool.office;

import com.omni.business.assistance.officesuite.model.ExportRequest;
import com.omni.business.assistance.officesuite.model.SuiteFormat;
import com.omni.business.assistance.officesuite.service.OfficeSuiteService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 文档转换：解析 docx/xlsx/pptx/pdf 源文档并导出为目标格式（docx/xlsx/pptx/pdf/html/md/txt），返回下载链接 */
@Component
public class DocConvertTool implements AgentTool {

    @Autowired
    private OfficeSuiteService officeSuiteService;

    @Override
    public String name() { return "doc_convert"; }

    @Override
    public String label() { return "文档转换"; }

    @Override
    public String group() { return "office"; }

    @Override
    public String description() {
        return "[Office办公]解析 docx/xlsx/pptx/pdf 源文档并导出为目标格式（docx/xlsx/pptx/pdf/html/md/txt），返回下载链接与解析摘要。先确认源格式支持解析";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("path", Map.of("type", "string", "description", "源文档路径（绝对或相对项目根）"));
        props.put("target", Map.of("type", "string", "description", "目标格式：docx/xlsx/pptx/pdf/html/md/txt"));
        props.put("title", Map.of("type", "string", "description", "新文档标题（可留空）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("path", "target"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (officeSuiteService == null) return AgentToolResult.fail("OfficeSuite 服务不可用");
        String path = AgentToolRegistry.str(args, "path");
        if (path == null || path.trim().isEmpty()) return AgentToolResult.fail("缺少 path 参数");
        String target = AgentToolRegistry.str(args, "target");
        if (target == null || target.isEmpty()) return AgentToolResult.fail("缺少 target 参数");
        Path p = AgentToolRegistry.resolve(ctx.getRoot(), path, false);
        if (p == null || !Files.exists(p)) return AgentToolResult.fail("文件不存在: " + path);
        try {
            String name = p.getFileName().toString();
            int dot = name.lastIndexOf('.');
            String ext = dot >= 0 ? name.substring(dot + 1) : "";
            SuiteFormat fmt = SuiteFormat.ofExt(ext);
            if (fmt == null || !fmt.parseable) {
                return AgentToolResult.fail("源格式不受解析支持: " + ext + "（支持 docx/xlsx/pptx/pdf）");
            }
            byte[] bytes = Files.readAllBytes(p);
            ExportRequest req = new ExportRequest();
            req.setTarget(target);
            String title = AgentToolRegistry.str(args, "title");
            req.setTitle(title == null || title.isEmpty() ? name : title);
            req.getOptions().setFontSize(11);
            Map<String, Object> result = officeSuiteService.convert(bytes, ext, req);
            return AgentToolResult.ok(AgentToolRegistry.json(result));
        } catch (Exception e) {
            return AgentToolResult.fail("文档转换失败: " + e.getMessage());
        }
    }
}
