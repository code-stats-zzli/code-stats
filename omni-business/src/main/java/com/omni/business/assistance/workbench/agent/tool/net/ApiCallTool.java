package com.omni.business.assistance.workbench.agent.tool.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.apipublisher.service.ApiExecuteService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** 调用 API：调用并执行系统里已发布的 API 接口（企业应用快捷操作） */
@Component
public class ApiCallTool implements AgentTool {

    @Autowired
    private ApiExecuteService apiExecuteService;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public String name() { return "api_call"; }

    @Override
    public String label() { return "调用API"; }

    @Override
    public String group() { return "net"; }

    @Override
    public String description() {
        return "[网络与API]调用并执行系统里已发布的 API 接口（企业应用快捷操作）。先查 api_search 拿到 apiId，再传入参数执行，返回真实数据结果";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("apiId", Map.of("type", "string", "description", "已发布 API 的唯一 ID"));
        props.put("params", Map.of("type", "object", "description", "接口参数 Map，如 {\"page\":1}"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("apiId"));
        return m;
    }

    @Override
    @SuppressWarnings("unchecked")
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String apiId = AgentToolRegistry.str(args, "apiId");
        if (apiId == null || apiId.isEmpty()) {
            return AgentToolResult.fail("缺少 apiId 参数（先用 api_search 查已发布 API 的 ID）");
        }
        if (apiExecuteService == null) return AgentToolResult.fail("API 执行服务不可用");
        try {
            Map<String, Object> params = args.get("params") instanceof Map
                    ? (Map<String, Object>) args.get("params") : new HashMap<>();
            Map<String, Object> result = apiExecuteService.execute(apiId, params);
            String out = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(result);
            AgentToolResult r = new AgentToolResult();
            r.output = out;
            r.success = Boolean.TRUE.equals(result.get("success"));
            if (!r.success) {
                Object err = result.get("error");
                r.error = err == null ? "API 执行失败" : String.valueOf(err);
            }
            return r;
        } catch (Exception e) {
            return AgentToolResult.fail("API 调用失败: " + e.getMessage());
        }
    }
}
