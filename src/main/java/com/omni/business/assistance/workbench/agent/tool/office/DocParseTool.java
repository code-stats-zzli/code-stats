package com.omni.business.assistance.workbench.agent.tool.office;

import com.omni.business.assistance.officesuite.model.SuiteDoc;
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

/** 文档解析：解析 docx/xlsx/pptx/pdf 等办公文档，返回结构化内容（标题/段落/表格等）摘要 */
@Component
public class DocParseTool implements AgentTool {

    @Autowired
    private OfficeSuiteService officeSuiteService;

    @Override
    public String name() { return "doc_parse"; }

    @Override
    public String label() { return "文档解析"; }

    @Override
    public String group() { return "office"; }

    @Override
    public String description() {
        return "[Office办公]解析 docx/xlsx/pptx/pdf 等办公文档，返回结构化内容摘要（标题、段落、表格、元信息），用于快速了解文档内容而不必打开";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("path", Map.of("type", "string", "description", "文档文件路径（绝对或相对项目根）"));
        props.put("maxBlocks", Map.of("type", "string", "description", "最多返回内容块数（默认 50）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("path"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (officeSuiteService == null) return AgentToolResult.fail("OfficeSuite 服务不可用");
        String path = AgentToolRegistry.str(args, "path");
        if (path == null || path.trim().isEmpty()) return AgentToolResult.fail("缺少 path 参数");
        Path p = AgentToolRegistry.resolve(ctx.getRoot(), path, false);
        if (p == null || !Files.exists(p)) return AgentToolResult.fail("文件不存在: " + path);
        try {
            String name = p.getFileName().toString();
            int dot = name.lastIndexOf('.');
            String ext = dot >= 0 ? name.substring(dot + 1) : "";
            SuiteFormat fmt = SuiteFormat.ofExt(ext);
            if (fmt == null || !fmt.parseable) {
                return AgentToolResult.fail("格式不受解析支持: " + ext + "（支持 docx/xlsx/pptx/pdf）");
            }
            byte[] bytes = Files.readAllBytes(p);
            SuiteDoc doc = officeSuiteService.parse(bytes, ext);
            int maxBlocks = 50;
            String mb = AgentToolRegistry.str(args, "maxBlocks");
            if (mb != null && !mb.trim().isEmpty()) {
                try { maxBlocks = Math.max(1, Math.min(200, Integer.parseInt(mb.trim()))); } catch (Exception ignored) {}
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("title", doc.getTitle());
            out.put("sourceFormat", doc.getSourceFormat() == null ? ext : doc.getSourceFormat());
            out.put("blockCount", doc.getBlocks().size());
            out.put("meta", doc.getMeta());
            java.util.List<Map<String, Object>> blocks = new java.util.ArrayList<>();
            for (int i = 0; i < doc.getBlocks().size() && i < maxBlocks; i++) {
                com.omni.business.assistance.officesuite.model.SuiteBlock b = doc.getBlocks().get(i);
                Map<String, Object> bm = new LinkedHashMap<>();
                bm.put("type", b.getType());
                bm.put("text", AgentToolRegistry.truncate(b.getText(), 200000));
                if (b.getItems() != null && !b.getItems().isEmpty()) {
                    bm.put("items", b.getItems().size() > 10 ? b.getItems().subList(0, 10) : b.getItems());
                }
                if (b.getRows() != null && !b.getRows().isEmpty()) {
                    bm.put("rows", b.getRows().size() > 10 ? b.getRows().subList(0, 10) + "…(" + b.getRows().size() + " 行)" : b.getRows());
                }
                blocks.add(bm);
            }
            out.put("blocks", blocks);
            if (doc.getBlocks().size() > maxBlocks) out.put("truncatedBlocks", doc.getBlocks().size() - maxBlocks);
            return AgentToolResult.ok(AgentToolRegistry.json(out));
        } catch (Exception e) {
            return AgentToolResult.fail("文档解析失败: " + e.getMessage());
        }
    }
}
