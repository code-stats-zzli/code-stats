package com.omni.business.assistance.workbench.agent.tool.db;

import com.omni.business.assistance.workbench.agent.service.DbSourceFileStore;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.business.datasource.service.DataSourceConfigService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;
import com.omni.framework.spring.config.ConfigLoader;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据源查询：用已配置的数据源 ID 执行 SQL 查询（仅 SELECT / SHOW / DESC / EXPLAIN，只读） */
@Component
public class DbQueryTool implements AgentTool {

    @Autowired
    private DbSourceFileStore dbSourceFileStore;

    @Autowired
    private DataSourceConfigService dataSourceConfigService;

    @Override
    public String name() { return "db_query"; }

    @Override
    public String label() { return "数据源查询"; }

    @Override
    public String group() { return "db"; }

    @Override
    public String description() {
        return "[数据库]用已配置的数据源 ID 执行 SQL 查询（仅 SELECT / SHOW / DESC / EXPLAIN，只读）。参数 id 指 db_datasets 返回的 dataSourceId";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("id", Map.of("type", "string", "description", "数据源 ID（来自 db_datasets）"));
        props.put("sql", Map.of("type", "string", "description", "只读 SQL 查询语句"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", List.of("id", "sql"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String id = AgentToolRegistry.str(args, "id");
        String sql = AgentToolRegistry.str(args, "sql");
        if (id == null || id.isEmpty()) return AgentToolResult.fail("缺少 id 参数（先用 db_datasets 拿数据源 ID）");
        if (sql == null || sql.trim().isEmpty()) return AgentToolResult.fail("缺少 sql 参数");
        try {
            return AgentToolResult.ok(dbQueryExecute(id, sql));
        } catch (Exception e) {
            return AgentToolResult.fail("查询失败: " + e.getMessage());
        }
    }

    /** 按已配置数据源执行只读 SQL（复用动态数据源池，不新建临时连接；失败自动回退默认数据源） */
    private String dbQueryExecute(String id, String sql) throws Exception {
        String trimmed = (sql == null ? "" : sql).trim().toLowerCase();
        boolean readOnly = trimmed.startsWith("select") || trimmed.startsWith("show")
                || trimmed.startsWith("desc") || trimmed.startsWith("describe")
                || trimmed.startsWith("explain") || trimmed.startsWith("with");
        if (!readOnly) throw new SecurityException("仅允许只读查询（SELECT / SHOW / DESC / EXPLAIN / WITH）");

        String note = "";
        String url = null, user = null, pass = null;
        if (id != null && !id.trim().isEmpty() && dbSourceFileStore != null) {
            try {
                Map<String, Object> src = dbSourceFileStore.getById(id);
                if (src != null && src.get("url") != null) {
                    url = String.valueOf(src.get("url"));
                    user = String.valueOf(src.get("username") == null ? "" : src.get("username"));
                    pass = String.valueOf(src.get("password") == null ? "" : src.get("password"));
                    try (Connection conn = DriverManager.getConnection(url, user, pass)) {
                        Map<String, Object> out = executeJdbc(conn, sql, id,
                                String.valueOf(src.get("name") == null ? id : src.get("name")));
                        return AgentToolRegistry.json(out);
                    }
                }
                note = "（数据源不存在: " + id + "，已自动使用系统默认数据源执行）";
            } catch (Exception e) {
                note = "（数据源 " + id + " 查询失败: " + e.getMessage() + "，已自动回退系统默认数据源执行）";
            }
        } else if (id != null && !id.trim().isEmpty() && dataSourceConfigService != null) {
            try {
                com.omni.common.datasource.model.DataSourceConfig cfg = dataSourceConfigService.getById(id);
                if (cfg != null) {
                    Connection conn = com.omni.common.datasource.DynamicDataSourceManager
                            .getOrCreateDataSource(cfg).getConnection();
                    try {
                        Map<String, Object> out = executeJdbc(conn, sql, id, cfg.getName());
                        return AgentToolRegistry.json(out);
                    } finally {
                        try { conn.close(); } catch (Exception ignored) {}
                    }
                }
                note = "（数据源不存在: " + id + "，已自动使用系统默认数据源执行）";
            } catch (Exception e) {
                note = "（数据源 " + id + " 查询失败: " + e.getMessage() + "，已自动回退系统默认数据源执行）";
            }
        } else {
            note = "（未指定数据源，已使用系统默认数据源执行）";
        }

        // 回退：默认数据源优先从文件存储取；否则读 application.properties 的 db.*
        if (dbSourceFileStore != null) {
            Map<String, Object> def = dbSourceFileStore.getById("default");
            if (def != null && def.get("url") != null) {
                url = String.valueOf(def.get("url"));
                user = String.valueOf(def.get("username") == null ? "" : def.get("username"));
                pass = String.valueOf(def.get("password") == null ? "" : def.get("password"));
            }
        }
        if (url == null) {
            url = ConfigLoader.getProperty("db.url", "jdbc:mysql://127.0.0.1:3306/idx_center_kf");
            user = ConfigLoader.getProperty("db.username", "my_root");
            pass = ConfigLoader.getProperty("db.password", "");
        }
        long start = System.currentTimeMillis();
        try (Connection conn = DriverManager.getConnection(url, user, pass)) {
            Map<String, Object> out = executeJdbc(conn, sql, "default", "系统默认数据源");
            Map<String, Object> wrap = new LinkedHashMap<>();
            wrap.put("data", out);
            wrap.put("usedDefault", true);
            if (!note.isEmpty()) wrap.put("note", note);
            wrap.put("durationMs", System.currentTimeMillis() - start);
            return AgentToolRegistry.json(wrap);
        }
    }

    /** 用已打开的连接执行只读 SQL，返回 {columns, rows, rowCount} */
    private Map<String, Object> executeJdbc(Connection conn, String sql,
                                            String dsId, String dsName) throws Exception {
        List<String> cols = new ArrayList<>();
        List<List<Object>> rows = new ArrayList<>();
        long start = System.currentTimeMillis();
        try (java.sql.Statement st = conn.createStatement();
             java.sql.ResultSet rs = st.executeQuery(sql)) {
            java.sql.ResultSetMetaData md = rs.getMetaData();
            int n = md.getColumnCount();
            for (int i = 1; i <= n; i++) cols.add(md.getColumnLabel(i));
            int limit = 500;
            while (rs.next() && rows.size() < limit) {
                List<Object> row = new ArrayList<>();
                for (int i = 1; i <= n; i++) {
                    Object v = rs.getObject(i);
                    if (v instanceof byte[]) v = "BLOB(" + ((byte[]) v).length + " bytes)";
                    row.add(v);
                }
                rows.add(row);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("columns", cols);
        out.put("rows", rows);
        out.put("rowCount", rows.size());
        out.put("datasourceId", dsId);
        out.put("datasourceName", dsName);
        out.put("durationMs", System.currentTimeMillis() - start);
        return out;
    }
}
