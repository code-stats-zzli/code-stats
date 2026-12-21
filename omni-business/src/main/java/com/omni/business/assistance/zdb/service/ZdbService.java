package com.omni.business.assistance.zdb.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.framework.ext.resource.JsonTableStore;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.ext.z.db.runtime.ZdbRuntime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * zdb 业务门面：给顶层数据库 tab 提供概览、表浏览、SQL 命令行与增删改。
 *
 * <p>所有操作最终落到 {@link ZdbRuntime}，与 JsonTableStore 的调用方共享同一份内存库；
 * 通过本服务写入的数据，页面分析、数据源配置等业务立即可见。</p>
 */
@Service
public class ZdbService {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE =
            new TypeReference<Map<String, Object>>() {};

    /** 概览：后端状态 + 表清单 + 磁盘后端可回退说明。 */
    public Map<String, Object> overview() {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        ZdbRuntime runtime = JsonTableStore.zdb();
        result.put("zdbEnabled", runtime != null);
        result.put("backend", runtime == null ? "disk" : "zdb");
        result.put("status", runtime == null ? diskStatus() : runtime.status());
        result.put("tables", runtime == null ? diskTables() : runtime.tables());
        result.put("history", runtime == null ? new ArrayList<Map<String, Object>>() : runtime.history());
        return result;
    }

    private Map<String, Object> diskStatus() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("enabled", false);
        m.put("backend", "disk");
        m.put("hint", "当前 storage.backend=disk，数据库 tab 的 SQL/CRUD 不可用；"
                + "在 application.properties 改为 zdb 并重启即可启用");
        return m;
    }

    private List<Map<String, Object>> diskTables() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        for (String name : new String[]{"datasource_config", "driver_jar", "web_analysis_task",
                "page_analysis_task", "connector_page_catalog", "render_engine_config",
                "render_scene", "user"}) {
            String group = "user".equals(name) ? "user" : "database";
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("name", group + "__" + name);
            m.put("group", group);
            m.put("table", name);
            m.put("rowCount", JsonTableStore.rows(group, name).size());
            m.put("dirty", false);
            list.add(m);
        }
        return list;
    }

    /** 指定表的数据。 */
    public Map<String, Object> rows(String group, String table, int limit, int offset) {
        ZdbRuntime runtime = requireRuntime();
        List<Map<String, Object>> all = runtime.rows(group, table);
        int from = Math.max(0, offset);
        int to = Math.min(all.size(), from + Math.max(1, limit));
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("group", group);
        result.put("table", table);
        result.put("total", all.size());
        result.put("offset", from);
        result.put("rows", from >= all.size() ? new ArrayList<Map<String, Object>>() : all.subList(from, to));
        result.put("keys", keys(all));
        return result;
    }

    private static List<String> keys(List<Map<String, Object>> rows) {
        List<String> out = new ArrayList<String>();
        for (Map<String, Object> row : rows) {
            for (String k : row.keySet()) {
                if (!out.contains(k)) out.add(k);
            }
        }
        return out;
    }

    /** 命令行执行 SQL。 */
    public Map<String, Object> sql(String sql) {
        return requireRuntime().executeSql(sql);
    }

    /** 插入或更新一行；row 是 JSON 对象。 */
    public Map<String, Object> save(String group, String table, String idField, Map<String, Object> row) {
        ZdbRuntime runtime = requireRuntime();
        if (row == null) throw new IllegalArgumentException("row 为空");
        runtime.upsert(group, table, idField, row);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("saved", true);
        result.put("id", row.get(idField));
        result.put("zdbTable", com.omni.framework.ext.z.db.config.ZdbConfig.key(group, table));
        return result;
    }

    /** 删除一行。 */
    public Map<String, Object> delete(String group, String table, String idField, Object id) {
        ZdbRuntime runtime = requireRuntime();
        boolean removed = runtime.delete(group, table, idField, id);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("deleted", removed);
        result.put("id", id);
        return result;
    }

    /** 立即持久化。 */
    public Map<String, Object> persist() {
        ZdbRuntime runtime = requireRuntime();
        runtime.persistNow();
        return runtime.status();
    }

    /** 当前配置。 */
    public Map<String, Object> config() {
        ZdbRuntime runtime = requireRuntime();
        return runtime.config().describe();
    }

    public List<Map<String, Object>> history() {
        return requireRuntime().history();
    }

    private ZdbRuntime requireRuntime() {
        ZdbRuntime runtime = JsonTableStore.zdb();
        if (runtime == null) {
            throw new IllegalStateException("zdb 后端未启用（storage.backend != zdb），请在 application.properties 启用后重启");
        }
        return runtime;
    }

    /** 把请求里的 row 规范成 Map；兼容前端传 JSON 字符串。 */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseRow(Object raw) {
        if (raw instanceof Map) return (Map<String, Object>) raw;
        if (raw instanceof String) {
            try { return MAPPER.readValue((String) raw, MAP_TYPE); }
            catch (Exception e) { throw new IllegalArgumentException("row 不是合法 JSON: " + e.getMessage()); }
        }
        throw new IllegalArgumentException("row 必须是对象或 JSON 字符串");
    }
}
