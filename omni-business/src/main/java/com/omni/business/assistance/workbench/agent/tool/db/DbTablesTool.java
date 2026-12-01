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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据源表列表：列出指定数据源下的所有表（用 db_datasets 拿到的 id） */
@Component
public class DbTablesTool implements AgentTool {

    @Autowired
    private DbSourceFileStore dbSourceFileStore;

    @Autowired
    private DataSourceConfigService dataSourceConfigService;

    @Override
    public String name() { return "db_tables"; }

    @Override
    public String label() { return "数据源表列表"; }

    @Override
    public String group() { return "db"; }

    @Override
    public String description() {
        return "[数据库]列出指定数据源下的所有表（用 db_datasets 拿到的 id，缺省回退默认数据源）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("id", Map.of("type", "string", "description", "数据源 ID（来自 db_datasets，缺省用默认数据源）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", List.of());
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String id = AgentToolRegistry.str(args, "id");
        try {
            List<String> tables = new ArrayList<>();
            String note = "";
            if (id != null && !id.trim().isEmpty() && dbSourceFileStore != null) {
                Map<String, Object> src = dbSourceFileStore.getById(id);
                if (src == null || src.get("url") == null) {
                    note = "（数据源不存在: " + id + "，已回退默认数据源列表）";
                } else {
                    String u = String.valueOf(src.get("url"));
                    String usr = String.valueOf(src.get("username") == null ? "" : src.get("username"));
                    String pwd = String.valueOf(src.get("password") == null ? "" : src.get("password"));
                    try (Connection conn = DriverManager.getConnection(u, usr, pwd)) {
                        tables = DbJdbcSupport.listTables(conn);
                    }
                    if (note.isEmpty() && tables.isEmpty()) {
                        note = "（数据源 " + id + " 无表，默认数据源列表如下）";
                    }
                }
            } else if (id != null && !id.trim().isEmpty() && dataSourceConfigService != null) {
                try {
                    com.omni.common.datasource.model.DataSourceConfig cfg = dataSourceConfigService.getById(id);
                    if (cfg == null) {
                        note = "（数据源不存在: " + id + "，已回退默认数据源列表）";
                    } else {
                        try (Connection conn = DynamicDataSourceManager
                                .getOrCreateDataSource(cfg).getConnection()) {
                            tables = DbJdbcSupport.listTables(conn);
                        }
                        if (note.isEmpty() && tables.isEmpty()) {
                            note = "（数据源 " + id + " 无表，默认数据源列表如下）";
                        }
                    }
                } catch (Exception e) {
                    note = "（数据源 " + id + " 查询失败: " + e.getMessage() + "，已回退默认数据源）";
                }
            } else {
                note = "（未指定数据源，已列出默认数据源表）";
            }
            if (dbSourceFileStore != null) {
                Map<String, Object> def = dbSourceFileStore.getById("default");
                if (def != null && def.get("url") != null && tables.isEmpty()) {
                    String u = String.valueOf(def.get("url"));
                    String usr = String.valueOf(def.get("username") == null ? "" : def.get("username"));
                    String pwd = String.valueOf(def.get("password") == null ? "" : def.get("password"));
                    try (Connection conn = DriverManager.getConnection(u, usr, pwd)) {
                        tables = DbJdbcSupport.listTables(conn);
                    }
                }
            }
            if (tables.isEmpty()) {
                String url = ConfigLoader.getProperty("db.url", "jdbc:mysql://127.0.0.1:3306/idx_center_kf");
                String user = ConfigLoader.getProperty("db.username", "my_root");
                String pass = ConfigLoader.getProperty("db.password", "");
                try (Connection conn = DriverManager.getConnection(url, user, pass)) {
                    tables = DbJdbcSupport.listTables(conn);
                }
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("tables", tables);
            if (!note.isEmpty()) out.put("note", note);
            return AgentToolResult.ok(AgentToolRegistry.json(out));
        } catch (Exception e) {
            return AgentToolResult.fail("列数据源表失败: " + e.getMessage());
        }
    }
}
