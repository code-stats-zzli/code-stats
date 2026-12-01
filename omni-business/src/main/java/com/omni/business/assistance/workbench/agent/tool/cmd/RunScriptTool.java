package com.omni.business.assistance.workbench.agent.tool.cmd;

import com.omni.business.assistance.scriptengine.service.ScriptExecutionService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 执行脚本：运行一段脚本代码（python/java/js/shell…），适合数据处理、算法验证、公式计算等一次性任务 */
@Component
public class RunScriptTool implements AgentTool {

    @Autowired
    private ScriptExecutionService scriptExecutionService;

    @Override
    public String name() { return "run_script"; }

    @Override
    public String label() { return "执行脚本"; }

    @Override
    public String group() { return "cmd"; }

    @Override
    public String description() {
        return "[命令执行]运行一段脚本代码（python/java/js/shell…），适合做数据处理、算法验证、公式计算等一次性任务，返回脚本输出";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("scriptContent", Map.of("type", "string", "description", "脚本源码文本"));
        props.put("language", Map.of("type", "string", "description", "脚本语言，默认 python"));
        props.put("executionMode", Map.of("type", "string", "description", "执行方式，默认 source"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("scriptContent"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String script = AgentToolRegistry.str(args, "scriptContent");
        if (script == null || script.isEmpty()) return AgentToolResult.fail("缺少 scriptContent 参数");
        if (scriptExecutionService == null) return AgentToolResult.fail("脚本执行服务不可用");
        try {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("scriptContent", script);
            p.put("language", AgentToolRegistry.str(args, "language") != null ? AgentToolRegistry.str(args, "language") : "python");
            p.put("executionMode", AgentToolRegistry.str(args, "executionMode") != null ? AgentToolRegistry.str(args, "executionMode") : "source");
            p.put("rootDir", ctx.getRoot());
            String out = scriptExecutionService.execute(p);
            return AgentToolResult.ok(AgentToolRegistry.truncate(String.valueOf(out), 200000));
        } catch (Exception e) {
            return AgentToolResult.fail("脚本执行失败: " + e.getMessage());
        }
    }
}
