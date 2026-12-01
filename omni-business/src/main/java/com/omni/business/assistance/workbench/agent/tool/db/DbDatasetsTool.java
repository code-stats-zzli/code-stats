package com.omni.business.assistance.workbench.agent.tool.db;

import com.omni.business.assistance.workbench.agent.service.DbSourceFileStore;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;
import com.omni.framework.spring.config.ConfigLoader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据源列表：列出系统里已配置好的数据源清单（id/名称/数据库类型/主机/库名）。查询数据库时必须先用它拿数据源 ID */
@Component
public class DbDatasetsTool implements AgentTool {

    @Autowired
    private DbSourceFileStore dbSourceFileStore;

    @Override
    public String name() { return "db_datasets"; }

    @Override
    public String label() { return "数据源列表"; }

    @Override
    public String group() { return "db"; }

    @Override
    public String description() {
        return "[数据库]列出系统里已配置好的数据源清单（id/名称/数据库类型/主机/库名）。查询数据库时必须先用它拿到数据源 ID 和名称，再交给 db_query / db_exec，不要自己编造连接串";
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
        List<Map<String, Object>> arr = new ArrayList<>();
        String note = "";
        if (dbSourceFileStore != null) {
            try {
                for (Map<String, Object> m : dbSourceFileStore.listAll()) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", m.get("id"));
                    item.put("name", m.get("name"));
                    item.put("dbType", m.get("dbType"));
                    item.put("url", m.get("url"));
                    item.put("host", m.get("host"));
                    item.put("port", m.get("port"));
                    item.put("database", m.get("database"));
                    item.put("username", m.get("username"));
                    item.put("label", m.get("label") == null ? "数据源" : m.get("label"));
                    item.put("from", m.get("from") == null ? "file" : m.get("from"));
                    arr.add(item);
                }
            } catch (Exception e) {
                note = "数据源文件读取失败：" + e.getMessage() + "，已回退默认数据源";
            }
        }
        if (arr.isEmpty()) {
            arr.add(defaultDatasetsEntry());
            if (note.isEmpty()) note = "（数据源文件无内容，已使用系统默认数据源）";
        }
        Map<String, Object> wrap = new LinkedHashMap<>();
        wrap.put("datasets", arr);
        if (!note.isEmpty()) wrap.put("note", note);
        return AgentToolResult.ok(AgentToolRegistry.json(wrap));
    }

    /** 默认数据源兜底条目（db.url 对应的数据库） */
    private Map<String, Object> defaultDatasetsEntry() {
        String url = ConfigLoader.getProperty("db.url", "jdbc:mysql://127.0.0.1:3306/idx_center_kf");
        String user = ConfigLoader.getProperty("db.username", "my_root");
        String u = url.toLowerCase();
        Map<String, Object> def = new LinkedHashMap<>();
        def.put("id", "default");
        def.put("name", "系统默认数据源");
        def.put("dbType", u.contains("oracle") ? "oracle"
                : u.contains("postgresql") ? "postgresql" : "mysql");
        def.put("url", url);
        def.put("username", user);
        def.put("database", url.substring(url.lastIndexOf('/') + 1).split("[?]")[0]);
        def.put("label", "默认数据源");
        return def;
    }
}
