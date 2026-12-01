package com.omni.business.assistance.workbench.agent.tool.office;

import com.omni.business.assistance.officesuite.model.ExportRequest;
import com.omni.business.assistance.officesuite.model.SuiteBlock;
import com.omni.business.assistance.officesuite.service.OfficeSuiteService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 文档导出：按内容块（标题/段落/列表/表格）生成 docx/xlsx/pptx/pdf/html/md/txt 文档 */
@Component
public class DocExportTool implements AgentTool {

    @Autowired
    private OfficeSuiteService officeSuiteService;

    @Override
    public String name() { return "doc_export"; }

    @Override
    public String label() { return "文档导出"; }

    @Override
    public String group() { return "office"; }

    @Override
    public String description() {
        return "[Office办公]按内容块（标题/段落/列表/表格）生成 docx/xlsx/pptx/pdf/html/md/txt 文档并落盘。blocks 传 JSON 数组，元素格式 {\"type\":\"title|heading|paragraph|list|table|code|quote\",...}；返回下载链接";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("target", Map.of("type", "string", "description", "目标格式：docx/xlsx/pptx/pdf/html/md/txt"));
        props.put("title", Map.of("type", "string", "description", "文档标题"));
        props.put("blocks", Map.of("type", "object", "description", "内容块 JSON 数组：[{\"type\":\"paragraph\",\"text\":\"...\"},{\"type\":\"heading\",\"level\":1,\"text\":\"...\"},{\"type\":\"list\",\"items\":[\"a\",\"b\"]},{\"type\":\"table\",\"rows\":[[\"h1\",\"h2\"],[\"a\",\"b\"]],\"headerRow\":true}]"));
        props.put("fileName", Map.of("type", "string", "description", "文件名（可不填）"));
        props.put("landscape", Map.of("type", "string", "description", "是否横向（true/false，默认 false）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", List.of("target", "blocks"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (officeSuiteService == null) return AgentToolResult.fail("OfficeSuite 服务不可用");
        String target = AgentToolRegistry.str(args, "target");
        if (target == null || target.isEmpty()) return AgentToolResult.fail("缺少 target 参数");
        String title = AgentToolRegistry.str(args, "title");
        if (title == null || title.isEmpty()) title = "文档";
        Object blocksObj = args.get("blocks");
        List<SuiteBlock> blocks = parseBlocks(blocksObj);
        if (blocks.isEmpty()) return AgentToolResult.fail("blocks 为空或格式无法解析，请提供内容块 JSON 数组");
        try {
            ExportRequest req = new ExportRequest();
            req.setTarget(target);
            req.setTitle(title);
            req.setBlocks(blocks);
            req.getOptions().setFontSize(11);
            String ls = AgentToolRegistry.str(args, "landscape");
            if ("true".equalsIgnoreCase(ls)) req.getOptions().setLandscape(true);
            String fileName = AgentToolRegistry.str(args, "fileName");
            if (fileName != null && !fileName.isEmpty()) req.setFileName(fileName);
            Map<String, Object> result = officeSuiteService.export(req);
            return AgentToolResult.ok(AgentToolRegistry.json(result));
        } catch (Exception e) {
            return AgentToolResult.fail("文档导出失败: " + e.getMessage());
        }
    }

    /** 把 LLM 传入的 blocks（List<Map> 或 JSON 字符串）转为 SuiteBlock 列表 */
    @SuppressWarnings("unchecked")
    static List<SuiteBlock> parseBlocks(Object blocksObj) {
        List<SuiteBlock> blocks = new ArrayList<>();
        List<?> list = null;
        if (blocksObj instanceof List) {
            list = (List<?>) blocksObj;
        } else if (blocksObj instanceof String) {
            try {
                var arr = new com.fasterxml.jackson.databind.ObjectMapper().readTree((String) blocksObj);
                if (arr.isArray()) {
                    List<Object> l2 = new ArrayList<>();
                    for (com.fasterxml.jackson.databind.JsonNode n : arr) l2.add(n);
                    list = l2;
                }
            } catch (Exception ignored) {}
        }
        if (list == null) return blocks;
        for (Object o : list) {
            SuiteBlock b = fromAny(o);
            if (b != null) blocks.add(b);
        }
        return blocks;
    }

    private static SuiteBlock fromAny(Object o) {
        try {
            Map<String, Object> m;
            if (o instanceof Map) {
                m = (Map<String, Object>) o;
            } else if (o instanceof com.fasterxml.jackson.databind.JsonNode) {
                com.fasterxml.jackson.databind.JsonNode n = (com.fasterxml.jackson.databind.JsonNode) o;
                if (!n.isObject()) {
                    return n.isTextual() ? fromAny(n.asText()) : SuiteBlock.paragraph(n.toString());
                }
                m = new LinkedHashMap<>();
                n.fields().forEachRemaining(e -> m.put(e.getKey(), nodeToJava(e.getValue())));
            } else if (o instanceof String) {
                // 字符串元素：若本身是 JSON 对象文本，先解析成 Map 再走结构化分支；
                // 否则当普通段落文本
                String s = ((String) o).trim();
                if (s.startsWith("{")) {
                    try {
                        com.fasterxml.jackson.databind.JsonNode n = new com.fasterxml.jackson.databind.ObjectMapper().readTree(s);
                        if (n.isObject()) {
                            m = new LinkedHashMap<>();
                            n.fields().forEachRemaining(e -> m.put(e.getKey(), nodeToJava(e.getValue())));
                        } else {
                            return SuiteBlock.paragraph(s);
                        }
                    } catch (Exception ignored) {
                        return SuiteBlock.paragraph(((String) o));
                    }
                } else {
                    return SuiteBlock.paragraph(((String) o));
                }
            } else {
                return SuiteBlock.paragraph(String.valueOf(o));
            }
            String type = String.valueOf(m.getOrDefault("type", "paragraph")).trim().toLowerCase();
            // 兼容 content / text 两种字段名
            Object txtVal = m.get("text");
            if (txtVal == null) txtVal = m.get("content");
            if (txtVal == null) txtVal = m.get("value");
            String text = txtVal == null ? "" : String.valueOf(txtVal);
            switch (type) {
                case "title":
                    return SuiteBlock.title(text);
                case "h1": case "h2": case "h3": case "h4": case "h5": case "h6": {
                    int level = Integer.parseInt(type.substring(1));
                    return SuiteBlock.heading(Math.max(1, Math.min(6, level)), text);
                }
                case "heading": {
                    int level = 1;
                    if (m.get("level") != null) {
                        try { level = Math.max(1, Math.min(6, Integer.parseInt(String.valueOf(m.get("level"))))); } catch (Exception ignored) {}
                    }
                    return SuiteBlock.heading(level, text);
                }
                case "code": return SuiteBlock.code(text);
                case "quote": return SuiteBlock.quote(text);
                case "list": {
                    List<String> items = new ArrayList<>();
                    Object it = m.get("items");
                    if (it instanceof List) {
                        for (Object x : (List<?>) it) if (x != null) items.add(String.valueOf(x));
                    } else if (it instanceof com.fasterxml.jackson.databind.JsonNode) {
                        for (var x : (com.fasterxml.jackson.databind.JsonNode) it) items.add(x.asText());
                    }
                    return SuiteBlock.list(items);
                }
                case "table": {
                    List<List<String>> rows = new ArrayList<>();
                    Object hd = m.get("headers");
                    if (hd instanceof List) {
                        List<String> r0 = new ArrayList<>();
                        for (Object h : (List<?>) hd) if (h != null) r0.add(String.valueOf(h));
                        rows.add(r0);
                    }
                    Object rt = m.get("rows");
                    if (rt instanceof List) {
                        for (Object row : (List<?>) rt) {
                            List<String> r = new ArrayList<>();
                            if (row instanceof List) {
                                for (Object cell : (List<?>) row) if (cell != null) r.add(String.valueOf(cell));
                            } else if (row != null) {
                                r.add(String.valueOf(row));
                            }
                            rows.add(r);
                        }
                    }
                    if (rows.isEmpty()) rows.add(new ArrayList<>());
                    // 显式 headers 时第一行即表头；否则默认第一行为表头
                    boolean header = hd instanceof List ? true : !Boolean.FALSE.equals(m.get("headerRow"));
                    return SuiteBlock.table(rows, header);
                }
                default: {
                    // 未知类型：保正文不丢，按段落输出（纯文本或 {} 包裹都提取 text）
                    String t = text;
                    if (t.isEmpty() && m.size() > 1 && o instanceof Map) {
                        for (Map.Entry<String, Object> en : m.entrySet()) {
                            if (en.getValue() != null && !en.getKey().equals("type")) {
                                t = String.valueOf(en.getValue());
                                break;
                            }
                        }
                    }
                    return SuiteBlock.paragraph(t);
                }
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static Object nodeToJava(com.fasterxml.jackson.databind.JsonNode n) {
        if (n == null || n.isNull()) return null;
        if (n.isTextual()) return n.asText();
        if (n.isBoolean()) return n.asBoolean();
        if (n.isIntegralNumber()) return n.asLong();
        if (n.isFloatingPointNumber()) return n.asDouble();
        if (n.isArray()) {
            List<Object> l = new ArrayList<>();
            n.forEach(x -> l.add(nodeToJava(x)));
            return l;
        }
        return n.toString();
    }
}
