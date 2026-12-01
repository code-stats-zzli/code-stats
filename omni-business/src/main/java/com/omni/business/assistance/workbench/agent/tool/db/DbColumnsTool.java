package com.omni.business.assistance.workbench.agent.tool.db;

import com.omni.business.assistance.workbench.agent.service.DbSourceFileStore;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.business.datasource.service.DataSourceConfigService;
import com.omni.common.datasource.DynamicDataSourceManager;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;
import com.omni.framework.spring.config.ConfigLoader;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.LinkedHashMap;
import java.util.Map;

/** 表字段列表：列出指定数据源的一张表所有字段（列名/类型/是否主键/可空）。缺数据源时用默认数据源 */
@Component
public class DbColumnsTool implements AgentTool {

    @Autowired
    private DbSourceFileStore dbSourceFileStore;

    @Autowired
    private DataSourceConfigService dataSourceConfigService;

    @Override
    public String name() { return "db_columns"; }

    @Override
    public String label() { return "表字段列表"; }

    @Override
    public String group() { return "db"; }

    @Override
    public String description() {
        return "[数据库]列出指定数据源的某张表所有字段（列名/类型/是否主键/可空）。缺省数据源时用默认数据源；支持同时列出多张表（逗号分隔）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("id", Map.of("type", "string", "description", "数据源 id（db_datasets 拿到；缺省用默认数据源）"));
        props.put("tables", Map.of("type", "string", "description", "表名（可逗号分隔多张表，如 user,order）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("tables"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String id = AgentToolRegistry.str(args, "id");
        String tablesArg = AgentToolRegistry.str(args, "tables");
        if (tablesArg == null || tablesArg.trim().isEmpty()) return AgentToolResult.fail("缺少 tables 参数");
        String[] tables = tablesArg.split(",");
        StringBuilder out = new StringBuilder();
        Connection conn = null;
        String srcNote = "";
        try {
            if (id != null && !id.trim().isEmpty()) {
                if (dbSourceFileStore != null) {
                    Map<String, Object> src = dbSourceFileStore.getById(id);
                    if (src != null && src.get("url") != null) {
                        String u = String.valueOf(src.get("url"));
                        String usr = String.valueOf(src.get("username") == null ? "" : src.get("username"));
                        String pwd = String.valueOf(src.get("password") == null ? "" : src.get("password"));
                        conn = DriverManager.getConnection(u, usr, pwd);
                        srcNote = "数据源: " + id;
                    } else {
                        srcNote = "（数据源不存在: " + id + "，已回退默认）";
                    }
                }
                if (conn == null && dataSourceConfigService != null) {
                    try {
                        com.omni.common.datasource.model.DataSourceConfig cfg = dataSourceConfigService.getById(id);
                        if (cfg != null) {
                            conn = DynamicDataSourceManager.getOrCreateDataSource(cfg).getConnection();
                            srcNote = "数据源: " + id;
                        }
                    } catch (Exception e) {
                        srcNote = "（数据源 " + id + " 连接失败已回退默认: " + e.getMessage() + "）";
                    }
                }
            } else {
                srcNote = "（未指定数据源，使用默认数据源）";
            }
            boolean usingDefault = conn == null;
            if (conn == null && dbSourceFileStore != null) {
                Map<String, Object> def = dbSourceFileStore.getById("default");
                if (def != null && def.get("url") != null) {
                    String u = String.valueOf(def.get("url"));
                    String usr = String.valueOf(def.get("username") == null ? "" : def.get("username"));
                    String pwd = String.valueOf(def.get("password") == null ? "" : def.get("password"));
                    conn = DriverManager.getConnection(u, usr, pwd);
                }
            }
            if (conn == null) {
                String url = ConfigLoader.getProperty("db.url", "jdbc:mysql://127.0.0.1:3306/idx_center_kf");
                String user = ConfigLoader.getProperty("db.username", "my_root");
                String pass = ConfigLoader.getProperty("db.password", "");
                conn = DriverManager.getConnection(url, user, pass);
            }
            try {
                for (String t : tables) {
                    String tn = t.trim();
                    if (tn.isEmpty()) continue;
                    Map<String, Object> cols = DbJdbcSupport.describeTable(conn, tn);
                    if (usingDefault && !cols.isEmpty()) {
                        cols.put("datasourceNote", srcNote);
                    }
                    out.append("=== 表 ").append(tn).append(" ===\n");
                    out.append(AgentToolRegistry.json(cols)).append("\n\n");
                }
            } finally {
                try { conn.close(); } catch (Exception ignored) {}
            }
            if (usingDefault && !srcNote.isEmpty()) out.append(srcNote).append("\n");
            return AgentToolResult.ok(out.toString());
        } catch (Exception e) {
            return AgentToolResult.fail("查询表字段失败: " + e.getMessage());
        }
    }
}
