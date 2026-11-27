package com.omni.business.assistance.workbench.agent.tool.ssh;

import com.omni.business.assistance.sys.model.SshConnection;
import com.omni.business.assistance.sys.service.SshConnectionService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** SSH 连接列表：列出系统里已配置好的 SSH 远程连接清单，要远程执行/看目录时必须先用它拿 id */
@Component
public class SshListTool implements AgentTool {

    @Autowired
    private SshConnectionService sshConnService;

    @Override
    public String name() { return "ssh_list"; }

    @Override
    public String label() { return "SSH连接列表"; }

    @Override
    public String group() { return "ssh"; }

    @Override
    public String description() {
        return "[远程SSH]列出系统里已配置好的 SSH 远程连接清单（id/名称/主机/端口/系统）。要远程执行/看目录时必须先用它拿 id，再交给 ssh_exec / ssh_dir";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", Map.of());
        m.put("required", List.of());
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (sshConnService == null) return AgentToolResult.fail("SSH 服务不可用");
        try {
            List<Map<String, Object>> arr = new java.util.ArrayList<>();
            for (SshConnection c : sshConnService.list()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getId());
                m.put("name", c.getName());
                m.put("host", c.getHost());
                m.put("port", c.getPort());
                m.put("username", c.getUsername());
                arr.add(m);
            }
            return AgentToolResult.ok(AgentToolRegistry.json(arr));
        } catch (Exception e) {
            return AgentToolResult.fail("SSH 列表读取失败: " + e.getMessage());
        }
    }
}
