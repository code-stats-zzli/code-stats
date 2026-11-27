package com.omni.business.assistance.workbench.agent.tool.cmd;

import com.omni.business.assistance.workbench.agent.tool.*;
import com.omni.framework.spring.annotation.Component;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 执行命令：在指定工作目录执行本地 shell 命令（cmd.exe / sh），输出回传并校验 */
@Component
public class ExecCommandTool implements AgentTool {

    @Override
    public String name() { return "exec_command"; }

    @Override
    public String label() { return "执行命令"; }

    @Override
    public String group() { return "cmd"; }

    @Override
    public String description() {
        return "[命令执行]在指定工作目录执行本地 shell 命令（cmd.exe / sh），可用于编译、测试、构建、git、启动服务等，输出回传并校验（120s 超时，高危命令拦截）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("cmd", Map.of("type", "string", "description", "要执行的命令"));
        props.put("cwd", Map.of("type", "string", "description", "工作目录，缺省为项目根目录"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("cmd"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String cmd = AgentToolRegistry.str(args, "cmd");
        if (cmd == null || cmd.isEmpty()) return AgentToolResult.fail("缺少 cmd 参数");
        String cwd = AgentToolRegistry.str(args, "cwd");
        Path work = AgentToolRegistry.resolve(ctx.getRoot(), cwd, true);
        ProcessCommandRunner.Result r = ProcessCommandRunner.exec(cmd, work, 120);
        if (r.dangerBlocked) return AgentToolResult.fail(r.output);
        // 输出含致命错误 → 标记失败（触发模型重试/换工具）
        boolean ok = r.success && !looksFailed(r.output);
        AgentToolResult res = new AgentToolResult();
        res.success = ok;
        res.output = r.output;
        if (!ok && r.output != null && r.output.contains("error:")) res.error = "命令输出含错误信息";
        return res;
    }

    /** 通用命令失败迹象：exit!=0 / (error|exception|找不到|not found|cannot) 等 */
    static boolean looksFailed(String out) {
        if (out == null || out.trim().isEmpty()) return true;
        String low = out.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("exit=")) {
            int e = low.indexOf("exit=");
            int end = low.indexOf(' ', e + 5);
            if (end < 0) end = low.indexOf('(', e);
            try {
                String code = low.substring(e + 5, end < 0 ? low.length() : end).trim();
                if (Integer.parseInt(code) != 0) return true;
            } catch (Exception ignored) {}
        }
        if (low.contains("error:") || low.contains("exception") || low.contains("traceback")
                || low.contains("无法解析") || low.contains("not found") || low.contains("cannot find")
                || low.contains("command not found") || low.contains("is not recognized")) {
            return true;
        }
        return false;
    }
}
