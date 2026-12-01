package com.omni.business.assistance.workbench.agent.tool.ssh;

import com.omni.business.assistance.sys.service.SshConnectionService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** SSH 执行命令：SSH 连接到目标服务器执行远程命令（用 ssh_list 拿到的连接 id） */
@Component
public class SshExecTool implements AgentTool {

    @Autowired
    private SshConnectionService sshConnService;

    @Override
    public String name() { return "ssh_exec"; }

    @Override
    public String label() { return "SSH执行命令"; }

    @Override
    public String group() { return "ssh"; }

    @Override
    public String description() {
        return "[远程SSH]SSH 连接到目标服务器执行远程命令（用 ssh_list 拿到的连接 id）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("id", Map.of("type", "string", "description", "SSH 连接 ID（来自 ssh_list）"));
        props.put("cmd", Map.of("type", "string", "description", "远程命令"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("id", "cmd"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String id = AgentToolRegistry.str(args, "id");
        String cmd = AgentToolRegistry.str(args, "cmd");
        if (id == null || id.isEmpty()) return AgentToolResult.fail("缺少 id 参数（SSH 连接 ID）");
        if (cmd == null || cmd.isEmpty()) return AgentToolResult.fail("缺少 cmd 参数");
        if (sshConnService == null) return AgentToolResult.fail("SSH 服务不可用");
        try {
            Map<String, Object> res = sshConnService.exec(id, cmd);
            Object exit = res.get("exitCode");
            Object out = res.get("stdout");
            AgentToolResult r = new AgentToolResult();
            r.success = (exit == null || ((Number) exit).intValue() == 0);
            r.output = String.valueOf(out == null ? "" : out);
            if (!r.success) {
                Object err = res.get("stderr");
                r.error = err == null ? "远程命令执行失败（exit≠0）" : String.valueOf(err);
            }
            return r;
        } catch (Exception e) {
            return AgentToolResult.fail("SSH 执行异常: " + e.getMessage());
        }
    }
}
