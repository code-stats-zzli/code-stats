package com.omni.business.assistance.workbench.agent.tool.cmd;

import com.omni.business.assistance.workbench.agent.tool.*;
import com.omni.framework.spring.annotation.Component;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/** Git 状态：结构化查看当前目录（或指定项目）的 Git 状态 status/diff/log/branch */
@Component
public class GitStatusTool implements AgentTool {

    @Override
    public String name() { return "git_status"; }

    @Override
    public String label() { return "Git状态"; }

    @Override
    public String group() { return "cmd"; }

    @Override
    public String description() {
        return "[命令执行]查看当前目录（或指定项目）的 Git 状态：status/diff/log/branch，返回结构化文本，替代裸 git 命令";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("cwd", Map.of("type", "string", "description", "项目目录，缺省为项目根"));
        props.put("action", Map.of("type", "string", "description", "操作：status(默认，工作区状态) / diff(未提交差异) / log(最近提交) / branch(分支)"));
        props.put("limit", Map.of("type", "string", "description", "log 条数（默认 10）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of());
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String cwd = AgentToolRegistry.str(args, "cwd");
        Path dir = AgentToolRegistry.resolve(ctx.getRoot(), cwd, true);
        if (dir == null) dir = Paths.get(ctx.getRoot());
        String action = AgentToolRegistry.str(args, "action");
        if (action == null || action.isEmpty()) action = "status";
        String limit = AgentToolRegistry.str(args, "limit");
        String cmd;
        switch (action) {
            case "diff":  cmd = "git diff --stat; echo ---; git diff"; break;
            case "log":   cmd = "git log --oneline -n " + (limit == null || limit.isEmpty() ? "10" : limit); break;
            case "branch":cmd = "git branch -a; echo ---; git status -sb"; break;
            default:      cmd = "git status --porcelain; echo ---; git branch --show-current; echo ---; git log --oneline -n 3 2>nul & git log --oneline -n 3 2>/dev/null"; break;
        }
        ProcessCommandRunner.Result r = ProcessCommandRunner.exec(cmd, dir, 60);
        AgentToolResult res = new AgentToolResult();
        res.output = r.output.trim();
        res.success = !ExecCommandTool.looksFailed(res.output);
        if (!res.success) res.error = "Git 命令输出含错误";
        return res;
    }
}
