package com.omni.business.assistance.workbench.agent.tool.db;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.business.datasource.service.DataSourceConfigService;
import com.omni.common.datasource.DynamicDataSourceManager;
import com.omni.common.datasource.model.DataSourceConfig;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.Map;

/** 测试数据库连接：可用数据源 id 直接测；或给连接信息（url/username/password/dbType）临时测试 */
@Component
public class DbTestConnectTool implements AgentTool {

    @Autowired
    private DataSourceConfigService dataSourceConfigService;

    @Override
    public String name() { return "db_test_connect"; }

    @Override
    public String label() { return "测试数据库连接"; }

    @Override
    public String group() { return "db"; }

    @Override
    public String description() {
        return "[数据库]测试一个数据库连接是否可用：可用数据源 id 直接测；或给连接信息（url/username/password/dbType）临时测试。返回成功/失败及原因。测试裸的连接串或新配置时用这个";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("id", Map.of("type", "string", "description", "已配置数据源 id（与 url 二选一）"));
        props.put("url", Map.of("type", "string", "description", "jdbc 连接串，如 jdbc:mysql://host:3306/db"));
        props.put("username", Map.of("type", "string", "description", "用户名（给 url 时必填）"));
        props.put("password", Map.of("type", "string", "description", "密码"));
        props.put("dbType", Map.of("type", "string", "description", "数据库类型：mysql/postgresql/oracle/dm（缺省从 url 推断）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of());
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String id = AgentToolRegistry.str(args, "id");
        String url = AgentToolRegistry.str(args, "url");
        if (dataSourceConfigService == null) return AgentToolResult.fail("数据源服务不可用");
        try {
            DataSourceConfig cfg = null;
            String srcDesc;
            if (id != null && !id.trim().isEmpty()) {
                cfg = dataSourceConfigService.getById(id);
                if (cfg == null) return AgentToolResult.fail("数据源不存在: " + id);
                srcDesc = "数据源[" + id + "]";
            } else if (url != null && !url.trim().isEmpty()) {
                cfg = new DataSourceConfig();
                cfg.setName("临时测试连接");
                cfg.setDbType(DbJdbcSupport.inferDbType(AgentToolRegistry.str(args, "dbType"), url));
                cfg.setHost(DbJdbcSupport.extractHost(url));
                cfg.setPort(DbJdbcSupport.extractPort(url));
                cfg.setDatabaseName(DbJdbcSupport.extractDatabase(url));
                cfg.setUsername(AgentToolRegistry.str(args, "username"));
                cfg.setPassword(AgentToolRegistry.str(args, "password"));
                srcDesc = url;
            } else {
                return AgentToolResult.fail("需要 id 或 url 至少一个");
            }

            String tcp = tcpProbe(cfg.getHost(), cfg.getPort());
            if (!"ok".equals(tcp)) {
                Map<String, Object> err = new LinkedHashMap<>();
                err.put("success", false);
                err.put("stage", "tcp");
                err.put("target", (cfg.getHost() == null ? "" : cfg.getHost())
                        + ":" + (cfg.getPort() == null ? "" : cfg.getPort()));
                err.put("dbType", cfg.getDbType());
                err.put("message", "网络不可达：" + tcp);
                err.put("suggest", "检查数据库 IP/端口是否映射、服务器是否启动、防火墙是否放行");
                return AgentToolResult.ok(AgentToolRegistry.json(err));
            }

            try {
                java.sql.Connection conn = DynamicDataSourceManager
                        .getOrCreateDataSource(cfg).getConnection();
                conn.close();
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("success", true);
                out.put("stage", "connected");
                out.put("dsId", cfg.getId() == null ? "" : cfg.getId());
                out.put("target", (cfg.getHost() == null ? "" : cfg.getHost())
                        + ":" + (cfg.getPort() == null ? "" : cfg.getPort())
                        + "/" + (cfg.getDatabaseName() == null ? "" : cfg.getDatabaseName()));
                out.put("dbType", cfg.getDbType());
                out.put("message", "连接成功（TCP 可达，JDBC 登录成功）");
                return AgentToolResult.ok(AgentToolRegistry.json(out));
            } catch (Exception ce) {
                Map<String, Object> err = new LinkedHashMap<>();
                err.put("success", false);
                err.put("stage", "jdbc");
                err.put("target", (cfg.getHost() == null ? "" : cfg.getHost())
                        + ":" + (cfg.getPort() == null ? "" : cfg.getPort())
                        + "/" + (cfg.getDatabaseName() == null ? "" : cfg.getDatabaseName()));
                err.put("dbType", cfg.getDbType());
                String msg = String.valueOf(ce.getMessage());
                if (msg.contains("加载数据库驱动失败") || msg.contains("ClassNotFoundException")
                        || msg.contains("驱动类未找到") || msg.contains("No suitable driver")) {
                    err.put("kind", "driver");
                    err.put("message", "数据库驱动不可用（" + cfg.getDbType() + "）：" + msg);
                    err.put("suggest", "确认 " + cfg.getDbType()
                            + " 驱动 jar 已放入 resources/drivers 或 driver_jar 表（oracle 需自行放置 ojdbc jar）");
                } else if (msg.contains("Access denied") || msg.contains("using password")
                        || msg.contains("authentication") || msg.contains("ORA-01017")
                        || msg.contains("password authentication failed")) {
                    err.put("kind", "auth");
                    err.put("message", "账号密码错误：端口已通但登录被拒：" + msg);
                    err.put("suggest", "核对 username/password，或检查该账号是否有登录权限");
                } else if (msg.contains("Unknown database") || msg.contains("ORA-12514")
                        || msg.contains("database does not exist") || msg.contains("不存在")) {
                    err.put("kind", "database");
                    err.put("message", "数据库/服务名不存在：" + msg);
                    err.put("suggest", "核对 database/serviceName 名称");
                } else if (msg.contains("Connection refused") || msg.contains("Connect timed out")
                        || msg.contains("SocketException") || msg.contains("timed out")) {
                    err.put("kind", "connection");
                    err.put("message", "连接超时或拒绝（TCP 已通但应用层失败）：" + msg);
                    err.put("suggest", "检查数据库服务是否就绪、连接数是否达上限");
                } else {
                    err.put("kind", "other");
                    err.put("message", "连接失败：" + msg);
                    err.put("suggest", "查看服务日志获取详细堆栈");
                }
                err.put("source", srcDesc);
                return AgentToolResult.ok(AgentToolRegistry.json(err));
            }
        } catch (Exception e) {
            return AgentToolResult.fail("测试连接异常: " + e.getMessage());
        }
    }

    private String tcpProbe(String host, Integer port) {
        if (host == null || host.trim().isEmpty()) return "缺少主机地址";
        if (port == null) return "缺少端口";
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(host.trim(), port), 10_000);
            return "ok";
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return "端口不可达（" + host.trim() + ":" + port + "，10s 超时）：" + msg;
        }
    }
}
