package com.omni.business.assistance.workbench.agent.tool.sys;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;

import java.net.*;
import java.util.LinkedHashMap;
import java.util.Map;

/** TCP 探测：TCP 连接探测指定主机端口是否可达（默认 10s 超时），用于连接数据库/SSH/HTTP 等服务之前预检可用性 */
@Component
public class TcpProbeTool implements AgentTool {

    @Override
    public String name() { return "tcp_probe"; }

    @Override
    public String label() { return "端口探测"; }

    @Override
    public String group() { return "sys"; }

    @Override
    public String description() {
        return "[系统信息]TCP 连接探测指定主机端口是否可达（默认 10s 超时），用于连接数据库/SSH/HTTP 等服务之前预检可用性，避免长时间挂起或盲目连接；不可达时给出明确诊断";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("host", Map.of("type", "string", "description", "主机 IP 或域名，缺省 127.0.0.1"));
        props.put("port", Map.of("type", "string", "description", "端口号（1-65535）"));
        props.put("timeoutMs", Map.of("type", "string", "description", "超时毫秒，默认 10000（10s）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("host", "port"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String host = AgentToolRegistry.str(args, "host");
        String portS = AgentToolRegistry.str(args, "port");
        String timeoutS = AgentToolRegistry.str(args, "timeoutMs");
        if (portS == null || portS.trim().isEmpty()) return AgentToolResult.fail("缺少 port 参数");
        int port = PortCheckTool.parsePortArg(portS);
        if (port < 1 || port > 65535) return AgentToolResult.fail("端口号非法: " + portS);
        if (host == null || host.trim().isEmpty()) host = "127.0.0.1";
        int timeout = 10000;
        if (timeoutS != null && !timeoutS.trim().isEmpty()) {
            try { timeout = Integer.parseInt(timeoutS.trim()); } catch (Exception ignored) {}
        }
        long t0 = System.currentTimeMillis();
        boolean ok = false;
        String detail = "";
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(host.trim(), port), timeout);
            ok = true;
            detail = "连接成功";
        } catch (ConnectException ce) {
            detail = "连接被拒绝（服务可能未启动）: " + ce.getMessage();
        } catch (SocketTimeoutException ste) {
            detail = "连接超时（" + timeout + "ms，主机或端口不可达/被防火墙拦截）";
        } catch (UnknownHostException uhe) {
            detail = "主机无法解析: " + uhe.getMessage();
        } catch (Exception e) {
            detail = (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        long cost = System.currentTimeMillis() - t0;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", ok);
        out.put("host", host.trim());
        out.put("port", port);
        out.put("reachable", ok);
        out.put("costMs", cost);
        out.put("message", (ok ? "服务可达(open)" : "服务不可达") + " " + host.trim() + ":" + port
                + " (" + cost + "ms)：" + detail);
        out.put("suggest", ok ? "可继续连接该服务（如 db_* / ssh_exec / web_fetch）"
                : "服务不可用：请检查服务是否启动、端口是否监听、防火墙/安全组是否放行、IP 是否可达");
        return AgentToolResult.ok(AgentToolRegistry.json(out));
    }
}
