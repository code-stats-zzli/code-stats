package com.omni.business.assistance.workbench.agent.tool.cmd;

import com.omni.business.assistance.workbench.agent.tool.*;
import com.omni.framework.spring.annotation.Component;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Maven 构建：对当前项目执行 Maven 构建（compile / package / install / test），依据输出断言结果 */
@Component
public class MavenBuildTool implements AgentTool {

    @Override
    public String name() { return "maven_build"; }

    @Override
    public String label() { return "Maven构建"; }

    @Override
    public String group() { return "cmd"; }

    @Override
    public String description() {
        return "[命令执行]对当前项目执行 Maven 构建（compile / package / install / test），依据 BUILD SUCCESS/FAILURE 断言结果";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("goal", Map.of("type", "string", "description", "Maven 目标，如 compile/package/install/test"));
        props.put("cwd", Map.of("type", "string", "description", "项目目录，缺省为项目根"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("goal"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String goal = AgentToolRegistry.str(args, "goal");
        if (goal == null || goal.isEmpty()) goal = "compile";
        String cwd = AgentToolRegistry.str(args, "cwd");
        Path work = AgentToolRegistry.resolve(ctx.getRoot(), cwd, true);
        String mvn = AgentToolRegistry.isWindows() ? "mvn.cmd" : "mvn";
        ProcessCommandRunner.Result r = ProcessCommandRunner.exec(mvn + " " + goal + " -q", work, 300);
        AgentToolResult res = new AgentToolResult();
        res.output = r.output;
        // 验证闭环：根据 Maven 输出断言结果（BUILD SUCCESS/FAILURE/error），而非只看 exitCode
        res.success = verifyMavenOutput(r.output);
        if (!res.success) res.error = "Maven 构建失败（BUILD FAILURE/ERROR）";
        return res;
    }

    /** Maven 输出验证：BUILD FAILURE / ERROR / 编译错误 → false */
    private boolean verifyMavenOutput(String out) {
        if (out == null || out.trim().isEmpty()) return false;
        String u = out.toUpperCase(java.util.Locale.ROOT);
        if (u.contains("BUILD FAILURE") || u.contains("BUILD ERROR")) return false;
        if (u.contains("COMPILATION ERROR") || (u.contains("ERROR]") && u.contains("COMPILER"))) return false;
        if (out.trim().startsWith("exit=")) {
            int e = out.indexOf("exit=");
            int end = out.indexOf(' ', e + 5);
            if (end < 0) end = out.indexOf('(', e);
            try {
                String code = out.substring(e + 5, end < 0 ? out.length() : end).trim();
                if (Integer.parseInt(code) != 0) return false;
            } catch (Exception ignored) {}
        }
        if (u.contains("BUILD SUCCESS")) return true;
        return true;
    }
}
