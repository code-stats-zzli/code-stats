package com.omni.business.assistance.workbench.agent.tool.net;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;
import com.omni.framework.ext.swag.SwagHandler;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** API 检索：在整个平台注册的所有 Controller API 中按关键字检索接口清单（Swag 风格 API 能力） */
@Component
public class ApiSearchTool implements AgentTool {

    @Override
    public String name() { return "api_search"; }

    @Override
    public String label() { return "API检索"; }

    @Override
    public String group() { return "net"; }

    @Override
    public String description() {
        return "[网络与API]在整个平台注册的所有 Controller API 中按关键字检索接口清单（Swag 风格 API 能力），用相关关键词查已发布 API 的 ID 后交给 api_call";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("keyword", Map.of("type", "string", "description", "接口关键字，如 chat/agent/sql"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", List.of("keyword"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String keyword = AgentToolRegistry.str(args, "keyword");
        try {
            return AgentToolResult.ok(searchApis(keyword));
        } catch (Exception e) {
            return AgentToolResult.fail("API 检索失败: " + e.getMessage());
        }
    }

    private String searchApis(String keyword) throws Exception {
        StringBuilder sb = new StringBuilder();
        List<SwagHandler.ModuleApiResult> modules = SwagHandler.getModuleApis();
        if (keyword == null || keyword.isEmpty()) keyword = "";
        String kw = keyword.toLowerCase();
        int count = 0;
        for (SwagHandler.ModuleApiResult mod : modules) {
            for (var api : mod.getApis()) {
                boolean hit = kw.isEmpty()
                        || api.getPath().toLowerCase().contains(kw)
                        || (api.getSummary() != null && api.getSummary().toLowerCase().contains(kw))
                        || (mod.getModuleName() != null && mod.getModuleName().toLowerCase().contains(kw));
                if (!hit) continue;
                sb.append(mod.getModuleName()).append(" · ")
                        .append(api.getMethod()).append(" ").append(api.getPath())
                        .append(" — ").append(api.getSummary()).append("\n");
                count++;
                if (count >= 60) break;
            }
            if (count >= 60) break;
        }
        if (count == 0) return "未找到匹配的 API（关键字: " + keyword + "）";
        sb.insert(0, "匹配 " + count + " 个 API：\n");
        return sb.toString();
    }
}
