package com.omni.business.assistance.workbench.agent.tool.db;

import com.omni.business.assistance.connection.service.TempConnectionManager;
import com.omni.business.assistance.workbench.agent.service.DbSourceFileStore;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 新增数据源：把一个新的数据库连接注册为可复用数据源（写入数据源配置，测试连接后启用） */
@Component
public class DbAddSourceTool implements AgentTool {

    @Autowired
    private DbSourceFileStore dbSourceFileStore;

    @Autowired
    private TempConnectionManager tempConnectionManager;

    @Override
    public String name() { return "db_add_source"; }

    @Override
    public String label() { return "新增数据源"; }

    @Override
    public String group() { return "db"; }

    @Override
    public String description() {
        return "[数据库]把一个新的数据库连接注册为可复用数据源（写入数据源配置，测试连接后启用）。注册后可用 db_datasets/db_tables/db_query/db_columns 直接使用。连接失败则不保存";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("name", Map.of("type", "string", "description", "数据源显示名称（如 某生产库）"));
        props.put("dbType", Map.of("type", "string", "description", "数据库类型：mysql/postgresql/oracle/dm 等"));
        props.put("host", Map.of("type", "string", "description", "主机地址"));
        props.put("port", Map.of("type", "string", "description", "端口"));
        props.put("database", Map.of("type", "string", "description", "库名/实例名"));
        props.put("username", Map.of("type", "string", "description", "用户名"));
        props.put("password", Map.of("type", "string", "description", "密码"));
        props.put("driverClass", Map.of("type", "string", "description", "驱动类（可选，按 dbType 自动推断）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("name", "dbType", "host", "database", "username"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String dsName = AgentToolRegistry.str(args, "name");
        String dbType = AgentToolRegistry.str(args, "dbType");
        String host = AgentToolRegistry.str(args, "host");
        String portS = AgentToolRegistry.str(args, "port");
        String database = AgentToolRegistry.str(args, "database");
        String username = AgentToolRegistry.str(args, "username");
        String password = AgentToolRegistry.str(args, "password");
        String driverClass = AgentToolRegistry.str(args, "driverClass");
        if (dbSourceFileStore == null) return AgentToolResult.fail("数据源文件存储不可用");
        if (dsName == null || dsName.trim().isEmpty()) return AgentToolResult.fail("缺少 name 参数");
        if (dbType == null || dbType.trim().isEmpty()) return AgentToolResult.fail("缺少 dbType 参数");
        if (host == null || host.trim().isEmpty()) return AgentToolResult.fail("缺少 host 参数");
        if (database == null || database.trim().isEmpty()) return AgentToolResult.fail("缺少 database 参数");
        if (username == null || username.trim().isEmpty()) return AgentToolResult.fail("缺少 username 参数");
        int port = portArg(portS);
        if (port < 1 || port > 65535) port = DbJdbcSupport.defaultPort(dbType);
        String url = "jdbc:" + dbType.trim().toLowerCase() + "://" + host.trim() + ":" + port
                + "/" + database.trim();
        if (tempConnectionManager == null) return AgentToolResult.fail("数据库连接服务不可用");
        String dsId = "ds_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        try {
            TempConnectionManager.TempConn tc = tempConnectionManager.open(
                    url, username, password, dbType.trim(),
                    driverClass != null && !driverClass.trim().isEmpty() ? driverClass.trim()
                            : DbJdbcSupport.inferDriver(dbType),
                    null);
            Map<String, Object> test;
            try {
                test = tempConnectionManager.execute(tc.id, "SELECT 1");
            } finally {
                tempConnectionManager.close(tc.id);
            }
            if (!Boolean.TRUE.equals(test.get("success"))) {
                return AgentToolResult.fail("数据源连接测试失败，未保存（" + host + ":" + port + "/" + database
                        + "）: " + test.get("error"));
            }
        } catch (Exception e) {
            return AgentToolResult.fail("数据源连接测试失败，未保存（" + host + ":" + port + "/" + database
                    + "）: " + e.getMessage());
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", dsId);
        entry.put("name", dsName.trim());
        entry.put("dbType", dbType.trim());
        entry.put("url", url);
        entry.put("host", host.trim());
        entry.put("port", port);
        entry.put("database", database.trim());
        entry.put("username", username.trim());
        entry.put("password", password == null ? "" : password);
        entry.put("label", "数据源");
        entry.put("from", "file");
        boolean saved = dbSourceFileStore.save(entry);
        if (!saved) return AgentToolResult.fail("数据源写入文件失败");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.put("id", dsId);
        out.put("name", entry.get("name"));
        out.put("message", "数据源已注册到 " + dbSourceFileStore.filePath() + "（测试连接成功）");
        return AgentToolResult.ok(AgentToolRegistry.json(out));
    }

    static int portArg(String s) {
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
