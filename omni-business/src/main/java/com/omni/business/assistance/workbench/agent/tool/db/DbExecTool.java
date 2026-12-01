package com.omni.business.assistance.workbench.agent.tool.db;

import com.omni.business.assistance.connection.service.TempConnectionManager;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 执行 SQL：连接数据库并执行 SQL 语句（新建临时连接执行后自动关闭），适合查询数据、验证 SQL、数据核对 */
@Component
public class DbExecTool implements AgentTool {

    @Autowired
    private TempConnectionManager tempConnectionManager;

    @Override
    public String name() { return "db_exec"; }

    @Override
    public String label() { return "执行SQL"; }

    @Override
    public String group() { return "db"; }

    @Override
    public String description() {
        return "[数据库]连接数据库并执行 SQL 语句（新建临时连接执行后自动关闭）。适合查询数据、验证 SQL、数据核对";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("url", Map.of("type", "string", "description", "JDBC 连接串，如 jdbc:mysql://host:3306/db?useSSL=false"));
        props.put("username", Map.of("type", "string", "description", "数据库用户名"));
        props.put("password", Map.of("type", "string", "description", "数据库密码"));
        props.put("dbType", Map.of("type", "string", "description", "数据库类型：mysql/oracle/postgresql"));
        props.put("driverClass", Map.of("type", "string", "description", "驱动类名（可选）"));
        props.put("sql", Map.of("type", "string", "description", "要执行的 SQL 语句"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("url", "username", "password", "sql"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String url = AgentToolRegistry.str(args, "url");
        String username = AgentToolRegistry.str(args, "username");
        String password = AgentToolRegistry.str(args, "password");
        String sql = AgentToolRegistry.str(args, "sql");
        if (url == null || url.isEmpty()) return AgentToolResult.fail("缺少 url 参数（JDBC 连接串）");
        if (username == null || username.isEmpty()) return AgentToolResult.fail("缺少 username 参数");
        if (password == null) password = "";
        if (sql == null || sql.isEmpty()) return AgentToolResult.fail("缺少 sql 参数");
        if (tempConnectionManager == null) return AgentToolResult.fail("数据库连接服务不可用");
        try {
            TempConnectionManager.TempConn tc = tempConnectionManager.open(
                    url, username, password,
                    AgentToolRegistry.str(args, "dbType"),
                    AgentToolRegistry.str(args, "driverClass"),
                    AgentToolRegistry.str(args, "version"));
            Map<String, Object> result;
            try {
                result = tempConnectionManager.execute(tc.id, sql);
            } finally {
                tempConnectionManager.close(tc.id);
            }
            AgentToolResult r = new AgentToolResult();
            r.output = AgentToolRegistry.json(result);
            r.success = Boolean.TRUE.equals(result.get("success"));
            if (!r.success) {
                Object err = result.get("error");
                r.error = err == null ? "SQL 执行失败" : String.valueOf(err);
            }
            return r;
        } catch (Exception e) {
            return AgentToolResult.fail("SQL 执行异常: " + e.getMessage());
        }
    }
}
