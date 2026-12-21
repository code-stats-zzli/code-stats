package com.omni.business.assistance.zdb.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.zdb.service.ZdbService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.RequestParam;
import com.omni.framework.spring.annotation.ResponseBody;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * zdb 数据库 Web 接口：顶层“ZDB 数据库”tab 的后端。
 *
 * <pre>
 *   GET  /zdb/api/overview        后端状态 + 表清单 + SQL 历史
 *   GET  /zdb/api/tables          表元数据（复用 overview 的表清单）
 *   GET  /zdb/api/rows?group=&amp;table=&amp;limit=&amp;offset=  表数据
 *   GET  /zdb/api/config          当前 zdb 配置
 *   POST /zdb/api/sql             {"sql": "SELECT ..."}   命令行执行
 *   POST /zdb/api/save            {"group","table","idField","row"}
 *   POST /zdb/api/delete          {"group","table","idField","id"}
 *   POST /zdb/api/persist         立即持久化到磁盘
 * </pre>
 */
@Controller
@RequestMapping("/zdb/api")
public class ZdbController {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private ZdbService zdbService;

    @RequestMapping("/overview")
    @ResponseBody
    public String overview() {
        try { return ok(zdbService.overview()); }
        catch (Exception e) { return fail(e); }
    }

    @RequestMapping("/tables")
    @ResponseBody
    public String tables() {
        try { return ok(zdbService.overview().get("tables")); }
        catch (Exception e) { return fail(e); }
    }

    @RequestMapping("/rows")
    @ResponseBody
    public String rows(@RequestParam(value = "group", required = false) String group,
                       @RequestParam(value = "table", required = false) String table,
                       @RequestParam(value = "limit", required = false) String limit,
                       @RequestParam(value = "offset", required = false) String offset) {
        try {
            if (blank(group) || blank(table)) return error("缺少 group 或 table");
            return ok(zdbService.rows(group.trim(), table.trim(), num(limit, 500), num(offset, 0)));
        } catch (Exception e) { return fail(e); }
    }

    @RequestMapping("/config")
    @ResponseBody
    public String config() {
        try { return ok(zdbService.config()); }
        catch (Exception e) { return fail(e); }
    }

    @RequestMapping("/sql")
    @ResponseBody
    public String sql(@RequestBody Map<String, Object> req) {
        try {
            if (req == null || blank(str(req.get("sql")))) return error("缺少 sql");
            return ok(zdbService.sql(str(req.get("sql"))));
        } catch (Exception e) { return fail(e); }
    }

    @RequestMapping("/save")
    @ResponseBody
    public String save(@RequestBody Map<String, Object> req) {
        try {
            if (req == null) return error("请求体为空");
            String group = str(req.get("group"));
            String table = str(req.get("table"));
            String idField = blank(str(req.get("idField"))) ? "id" : str(req.get("idField"));
            if (blank(group) || blank(table)) return error("缺少 group 或 table");
            return ok(zdbService.save(group.trim(), table.trim(), idField, ZdbService.parseRow(req.get("row"))));
        } catch (Exception e) { return fail(e); }
    }

    @RequestMapping("/delete")
    @ResponseBody
    public String delete(@RequestBody Map<String, Object> req) {
        try {
            if (req == null) return error("请求体为空");
            String group = str(req.get("group"));
            String table = str(req.get("table"));
            String idField = blank(str(req.get("idField"))) ? "id" : str(req.get("idField"));
            if (blank(group) || blank(table) || req.get("id") == null) return error("缺少 group/table/id");
            return ok(zdbService.delete(group.trim(), table.trim(), idField, req.get("id")));
        } catch (Exception e) { return fail(e); }
    }

    @RequestMapping("/persist")
    @ResponseBody
    public String persist() {
        try { return ok(zdbService.persist()); }
        catch (Exception e) { return fail(e); }
    }

    // ===== 响应封装 =====

    private String ok(Object data) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("success", true);
        result.put("data", data);
        return json(result);
    }

    private String fail(Exception e) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("success", false);
        result.put("error", e.getClass().getSimpleName() + ": " + safeMessage(e));
        return json(result);
    }

    private String error(String message) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("success", false);
        result.put("error", message);
        return json(result);
    }

    private static String safeMessage(Exception e) {
        String m = e.getMessage();
        return m == null || m.length() > 400 ? String.valueOf(m).substring(0, Math.min(400, String.valueOf(m).length())) : m;
    }

    private static String json(Object value) {
        try { return MAPPER.writeValueAsString(value); }
        catch (Exception e) { return "{\"success\":false,\"error\":\"响应序列化失败\"}"; }
    }

    private static String str(Object v) { return v == null ? null : String.valueOf(v); }
    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }
    private static int num(String s, int def) {
        try { return s == null || s.trim().isEmpty() ? def : Integer.parseInt(s.trim()); }
        catch (NumberFormatException e) { return def; }
    }
}
