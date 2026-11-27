package com.omni.business.assistance.workbench.agent.tool.fs;

import com.omni.business.assistance.codestat.service.CodeAnalysisService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 代码分析：对项目目录做代码静态分析（行数/文件数/语言统计、依赖关系），返回结构化分析结果。
 */
@Component
public class AnalyzeCodeTool implements AgentTool {

    @Autowired
    private CodeAnalysisService codeAnalysisService;

    @Override
    public String name() { return "analyze_code"; }

    @Override
    public String label() { return "代码分析"; }

    @Override
    public String group() { return "fs"; }

    @Override
    public String description() {
        return "[文件系统]对项目目录做代码静态分析（行数/文件数/语言统计、依赖关系），返回结构化分析结果";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("rootDir", Map.of("type", "string", "description", "要分析的项目根目录，绝对路径"));
        props.put("type", Map.of("type", "string", "description", "分析类型：stats(默认，代码统计) 或 dependencies(依赖关系)"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("rootDir"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String type = AgentToolRegistry.str(args, "type");
        String rootDir = AgentToolRegistry.str(args, "rootDir");
        if (rootDir == null || rootDir.isEmpty()) rootDir = ctx.getRoot();
        if (codeAnalysisService == null) return AgentToolResult.fail("代码分析服务不可用");
        try {
            Map<String, String> p = new LinkedHashMap<>();
            p.put("rootDir", rootDir);
            p.put("mergeEnabled", "false");
            String out;
            if ("dependencies".equalsIgnoreCase(type)) {
                out = codeAnalysisService.analyzeDependencies(p);
            } else {
                out = codeAnalysisService.analyze(p);
            }
            return AgentToolResult.ok(AgentToolRegistry.truncate(String.valueOf(out), 200000));
        } catch (Exception e) {
            return AgentToolResult.fail("代码分析失败: " + e.getMessage());
        }
    }
}
