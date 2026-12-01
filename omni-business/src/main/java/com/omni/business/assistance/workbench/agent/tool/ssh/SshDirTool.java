package com.omni.business.assistance.workbench.agent.tool.ssh;

import com.omni.business.assistance.sys.model.RemoteFile;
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

/** 远程目录列表：列出远程服务器目录下的内容（用 ssh_list 拿到的连接 id） */
@Component
public class SshDirTool implements AgentTool {

    @Autowired
    private SshConnectionService sshConnService;

    @Override
    public String name() { return "ssh_dir"; }

    @Override
    public String label() { return "远程目录列表"; }

    @Override
    public String group() { return "ssh"; }

    @Override
    public String description() {
        return "[远程SSH]列出远程服务器目录下的内容（用 ssh_list 拿到的连接 id）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("id", Map.of("type", "string", "description", "SSH 连接 ID（来自 ssh_list）"));
        props.put("path", Map.of("type", "string", "description", "远程目录路径，缺省为家目录/当前目录"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", List.of("id"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String id = AgentToolRegistry.str(args, "id");
        String path = AgentToolRegistry.str(args, "path");
        if (id == null || id.isEmpty()) return AgentToolResult.fail("缺少 id 参数（先用 ssh_list 拿连接 ID）");
        if (sshConnService == null) return AgentToolResult.fail("SSH 服务不可用");
        try {
            List<RemoteFile> files = sshConnService.listDir(id, path);
            StringBuilder sb = new StringBuilder();
            for (RemoteFile f : files) {
                sb.append(f.isDirectory() ? "[DIR] " : "      ");
                if (f.getSize() > 0) sb.append(f.getSize()).append(' ');
                sb.append(f.getName()).append("\n");
            }
            return AgentToolResult.ok(sb.toString());
        } catch (Exception e) {
            return AgentToolResult.fail("目录列出失败: " + e.getMessage());
        }
    }
}
