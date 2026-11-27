package com.omni.business.assistance.workbench.agent.tool.sys;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.Map;

/** 端口检查：检查本机端口是否被监听、或远程主机端口是否可达（TCP 连接测试） */
@Component
public class PortCheckTool implements AgentTool {

    @Override
    public String name() { return "port_check"; }

    @Override
    public String label() { return "端口检查"; }

    @Override
    public String group() { return "sys"; }

    @Override
    public String description() {
        return "[系统信息]检查本机端口是否被监听、或远程主机端口是否可达（TCP 连接测试），用于健康检查与服务存活判断";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("host", Map.of("type", "string", "description", "主机地址，缺省 127.0.0.1"));
        props.put("port", Map.of("type", "string", "description", "要检测的端口号"));
        props.put("timeoutMs", Map.of("type", "string", "description", "超时毫秒（默认 2000）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("port"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String portS = AgentToolRegistry.str(args, "port");
        String host = AgentToolRegistry.str(args, "host");
        String timeoutS = AgentToolRegistry.str(args, "timeoutMs");
        if (portS == null || portS.trim().isEmpty()) return AgentToolResult.fail("缺少 port 参数");
        int port = parsePortArg(portS);
        if (port < 1 || port > 65535) return AgentToolResult.fail("端口号非法: " + portS);
        if (host == null || host.trim().isEmpty()) host = "127.0.0.1";
        int timeout = 2000;
        if (timeoutS != null && !timeoutS.trim().isEmpty()) {
            try { timeout = Integer.parseInt(timeoutS.trim()); } catch (Exception ignored) {}
        }
        long t0 = System.currentTimeMillis();
        boolean ok = false;
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(host.trim(), port), timeout);
            ok = true;
        } catch (Exception ignored) {}
        long cost = System.currentTimeMillis() - t0;
        return AgentToolResult.ok((ok ? "可达(open)" : "不可达(closed/filtered)") + "  "
                + host.trim() + ":" + port + "  (" + cost + "ms)");
    }

    static int parsePortArg(String s) {
        if (s == null) return -1;
        String v = s.trim();
        if (v.isEmpty()) return -1;
        try {
            if (v.indexOf('.') >= 0) v = v.substring(0, v.indexOf('.'));
            return Integer.parseInt(v);
        } catch (Exception e) {
            return -1;
        }
    }
}
