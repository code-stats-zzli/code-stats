package com.omni.business.assistance.workbench.agent.tool.office;

import com.omni.business.assistance.officesuite.service.OfficeSuiteService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** Office 格式能力清单：列出系统支持的文档格式及 parse/export 能力 */
@Component
public class DocCapabilitiesTool implements AgentTool {

    @Autowired
    private OfficeSuiteService officeSuiteService;

    @Override
    public String name() { return "doc_capabilities"; }

    @Override
    public String label() { return "Office能力清单"; }

    @Override
    public String group() { return "office"; }

    @Override
    public String description() {
        return "[Office办公]列出系统支持的文档格式（docx/xlsx/pptx/pdf/html/md/txt）及各自是否支持解析/导出，用于确定 doc_convert / doc_export 可用格式";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", Map.of());
        m.put("required", java.util.List.of());
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (officeSuiteService == null) return AgentToolResult.fail("OfficeSuite 服务不可用");
        try {
            return AgentToolResult.ok(AgentToolRegistry.json(officeSuiteService.capabilities()));
        } catch (Exception e) {
            return AgentToolResult.fail("读取 Office 能力清单失败: " + e.getMessage());
        }
    }
}
