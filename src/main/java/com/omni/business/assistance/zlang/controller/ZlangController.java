package com.omni.business.assistance.zlang.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.zlang.service.ZlangService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * z 语言 Web 接口：顶层「ZLang」tab 的后端。
 *
 * <pre>
 *   GET  /zlang/api/overview   引擎状态 + 示例清单
 *   GET  /zlang/api/source     当前源码
 *   POST /zlang/api/load       {"source":"fn main(){...}"}   仅加载
 *   POST /zlang/api/run        {}                            运行 main
 *   POST /zlang/api/execute    {"source":"..."}              加载并运行
 *   POST /zlang/api/invoke     {"name":"add","args":[7,8]}   调用顶层函数
 *   POST /zlang/api/reset      {}                            重置为内置示例
 *   POST /zlang/api/sql        {"sql":"SHOW CLASSES;"}       执行 SQL（可多条）
 *   POST /zlang/api/checkpoint {}                            落盘快照
 * </pre>
 */
@Controller
@RequestMapping("/zlang/api")
public class ZlangController {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private ZlangService zlangService;

    @RequestMapping("/overview")
    @ResponseBody
    public String overview() {
        return handle(new Handler() {
            public Object call() { return zlangService.overview(); }
        });
    }

    @RequestMapping("/source")
    @ResponseBody
    public String source() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("source", zlangService.source());
        return ok(m);
    }

    @RequestMapping("/load")
    @ResponseBody
    public String load(@RequestBody Map<String, Object> req) {
        final String source = str(req == null ? null : req.get("source"));
        return handle(new Handler() {
            public Object call() { return zlangService.load(source); }
        });
    }

    @RequestMapping("/run")
    @ResponseBody
    public String run() {
        return handle(new Handler() {
            public Object call() { return zlangService.run(); }
        });
    }

    @RequestMapping("/execute")
    @ResponseBody
    public String execute(@RequestBody Map<String, Object> req) {
        final String source = str(req == null ? null : req.get("source"));
        return handle(new Handler() {
            public Object call() { return zlangService.execute(source); }
        });
    }

    @RequestMapping("/invoke")
    @ResponseBody
    public String invoke(@RequestBody Map<String, Object> req) {
        final String name = str(req == null ? null : req.get("name"));
        final Object argsObj = req == null ? null : req.get("args");
        return handle(new Handler() {
            public Object call() {
                @SuppressWarnings("unchecked")
                List<Object> args = argsObj instanceof List ? (List<Object>) argsObj : null;
                return zlangService.invoke(name, args);
            }
        });
    }

    @RequestMapping("/reset")
    @ResponseBody
    public String reset() {
        return handle(new Handler() {
            public Object call() { return zlangService.resetSource(); }
        });
    }

    @RequestMapping("/sql")
    @ResponseBody
    public String sql(@RequestBody Map<String, Object> req) {
        final String sql = str(req == null ? null : req.get("sql"));
        return handle(new Handler() {
            public Object call() { return zlangService.sql(sql); }
        });
    }

    @RequestMapping("/checkpoint")
    @ResponseBody
    public String checkpoint() {
        return handle(new Handler() {
            public Object call() { return zlangService.checkpoint(); }
        });
    }

    /** 运行态快照：运行中的类、实例、日志序号，供前端轮询。 */
    @RequestMapping("/runtime")
    @ResponseBody
    public String runtime() {
        return handle(new Handler() {
            public Object call() { return zlangService.runtimeSnapshot(); }
        });
    }

    /** 类数量上限：{"limit":20}，0 表示不限。 */
    @RequestMapping("/limit")
    @ResponseBody
    public String limit(@RequestBody Map<String, Object> req) {
        Object raw = req == null ? null : req.get("limit");
        int limit = 0;
        if (raw != null) {
            try { limit = Integer.parseInt(String.valueOf(raw).trim()); }
            catch (NumberFormatException e) { limit = 0; }
        }
        final int value = limit;
        return handle(new Handler() {
            public Object call() { return zlangService.setClassLimit(value); }
        });
    }

    // ===== 响应封装 =====

    private interface Handler { Object call(); }

    private String handle(Handler h) {
        try { return ok(h.call()); }
        catch (Exception e) { return fail(e); }
    }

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

    private static String safeMessage(Exception e) {
        String m = e.getMessage();
        return m == null ? "" : (m.length() > 600 ? m.substring(0, 600) : m);
    }

    private static String json(Object value) {
        try { return MAPPER.writeValueAsString(value); }
        catch (Exception e) { return "{\"success\":false,\"error\":\"响应序列化失败\"}"; }
    }

    private static String str(Object v) { return v == null ? null : String.valueOf(v); }
}
