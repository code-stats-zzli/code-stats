package com.omni.business.assistance.zlang.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.zlang.service.ZlangService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.RequestParam;
import com.omni.framework.spring.annotation.ResponseBody;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Z 语言 Web 接口：顶层「ZLang」tab 的后端。
 *
 * <p>新版 API（/zlang/api/*，带 sessionId）对齐独立 zlang-web 演示台；
 * 旧版无 sessionId 接口保留兼容旧前端。</p>
 */
@Controller
@RequestMapping("/zlang/api")
public class ZlangController {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private ZlangService zlangService;

    // ============ 新版 API（zlang-web 演示台）============

    @RequestMapping("/health")
    @ResponseBody
    public String health() { return handle(() -> {
        Map<String, Object> h = zlangService.health();
        h.put("ok", true);
        return h;
    }); }

    @RequestMapping("/session")
    @ResponseBody
    public String newSession() { return handle(() -> {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("ok", true);
        m.put("sessionId", zlangService.newSession());
        return m;
    }); }

    @RequestMapping("/source/run")
    @ResponseBody
    public String sourceRun(@RequestBody Map<String, Object> req) {
        return handle(() -> {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("ok", true);
            m.put("result", zlangService.runSource(str(req, "sessionId"), str(req, "source")));
            return m;
        });
    }

    @RequestMapping("/source/directory")
    @ResponseBody
    public String sourceDirectory(@RequestBody Map<String, Object> req) {
        return handle(() -> {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("ok", true);
            m.put("result", zlangService.runDirectory(str(req, "sessionId"), str(req, "dir")));
            return m;
        });
    }

    @RequestMapping("/directories")
    @ResponseBody
    public String directories() { return handle(() -> wrap("directories", zlangService.directories())); }

    @RequestMapping("/source/tree")
    @ResponseBody
    public String sourceTree() { return handle(() -> wrap("directories", zlangService.sourceBrowser())); }

    @RequestMapping("/source/create-class")
    @ResponseBody
    public String createClass(@RequestBody Map<String, Object> req) {
        return handle(() -> {
            String sid = str(req, "sessionId");
            String dir = str(req, "dir");
            String file = str(req, "file");
            String scope = str(req, "scope");
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("ok", true);
            m.put("result", "workspace".equals(scope)
                    ? zlangService.createClassesFromWorkspace(sid, dir, file)
                    : zlangService.createClassesFromSource(sid, dir, file));
            return m;
        });
    }

    @RequestMapping("/workspace/tree")
    @ResponseBody
    public String workspaceTree() { return handle(() -> wrap("workspace", zlangService.workspaceTree())); }

    @RequestMapping("/workspace/file")
    @ResponseBody
    public String workspaceFile(@RequestBody Map<String, Object> req) {
        return handle(() -> wrap("file", zlangService.workspaceFile(str(req, "path"))));
    }

    @RequestMapping("/workspace/run-targets")
    @ResponseBody
    public String workspaceRunTargets() { return handle(() -> wrap("targets", zlangService.workspaceRunTargets())); }

    @RequestMapping("/workspace/run")
    @ResponseBody
    public String workspaceRun(@RequestBody Map<String, Object> req) {
        return handle(() -> wrap("result", zlangService.runWorkspaceFile(str(req, "sessionId"), str(req, "path"))));
    }

    @RequestMapping("/invoke")
    @ResponseBody
    public String invoke(@RequestBody Map<String, Object> req) {
        return handle(() -> {
            Object argsObj = req == null ? null : req.get("args");
            @SuppressWarnings("unchecked")
            List<Object> args = argsObj instanceof List ? (List<Object>) argsObj : new ArrayList<Object>();
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("ok", true);
            m.put("result", zlangService.invoke(str(req, "sessionId"), str(req, "source"), str(req, "function"), args));
            return m;
        });
    }

    @RequestMapping("/sql")
    @ResponseBody
    public String sql(@RequestBody Map<String, Object> req) {
        return handle(() -> wrap("results", zlangService.sql(str(req, "sessionId"), str(req, "sql"))));
    }

    @RequestMapping("/examples")
    @ResponseBody
    public String examples() { return handle(() -> wrap("examples", zlangService.examples())); }

    @RequestMapping("/demo")
    @ResponseBody
    public String demo(@RequestBody Map<String, Object> req) {
        return handle(() -> wrap("result", zlangService.runDemo(str(req, "sessionId"), str(req, "id"))));
    }

    @RequestMapping("/live/start")
    @ResponseBody
    public String liveStart(@RequestBody Map<String, Object> req) {
        return handle(() -> {
            String sid = str(req, "sessionId");
            String dir = str(req, "dir");
            String path = str(req, "path");
            Map<String, Object> loop;
            if (path != null && !path.trim().isEmpty()) {
                loop = zlangService.startWorkspaceLoop(sid, path, 2000L, 0);
            } else if (dir == null || dir.trim().isEmpty()) {
                loop = zlangService.startLiveLoop(sid);
            } else {
                loop = zlangService.startExampleLoop(sid, dir, 2000L, 0);
            }
            return wrap("liveLoop", loop);
        });
    }

    @RequestMapping("/live/stop")
    @ResponseBody
    public String liveStop(@RequestBody Map<String, Object> req) {
        return handle(() -> wrap("liveLoop", zlangService.stopLiveLoop(str(req, "sessionId"))));
    }

    @RequestMapping("/status")
    @ResponseBody
    public String status(@RequestParam(value = "sessionId", required = false) String sessionId) {
        return handle(() -> wrap("status", zlangService.status(sessionId)));
    }

    @RequestMapping("/graph")
    @ResponseBody
    public String graph(@RequestParam(value = "sessionId", required = false) String sessionId) {
        return handle(() -> wrap("graph", zlangService.graph(sessionId)));
    }

    // ============ 旧版 API（兼容旧 zlang 前端）============

    @RequestMapping("/overview")
    @ResponseBody
    public String overview() { return handle(() -> zlangService.overview()); }

    @RequestMapping("/source")
    @ResponseBody
    public String source() { return ok(wrap("source", zlangService.source())); }

    @RequestMapping("/load")
    @ResponseBody
    public String load(@RequestBody Map<String, Object> req) {
        return handle(() -> zlangService.load(str(req, "source")));
    }

    @RequestMapping("/run")
    @ResponseBody
    public String run() { return handle(() -> zlangService.run()); }

    @RequestMapping("/execute")
    @ResponseBody
    public String execute(@RequestBody Map<String, Object> req) {
        return handle(() -> zlangService.execute(str(req, "source")));
    }

    @RequestMapping("/invoke-name")
    @ResponseBody
    public String invokeName(@RequestBody Map<String, Object> req) {
        return handle(() -> {
            Object argsObj = req == null ? null : req.get("args");
            @SuppressWarnings("unchecked")
            List<Object> args = argsObj instanceof List ? (List<Object>) argsObj : new ArrayList<Object>();
            return zlangService.invoke(str(req, "name"), args);
        });
    }

    @RequestMapping("/reset")
    @ResponseBody
    public String reset() { return handle(() -> zlangService.resetSource()); }

    @RequestMapping("/sql-legacy")
    @ResponseBody
    public String sqlLegacy(@RequestBody Map<String, Object> req) {
        return handle(() -> wrap("results", zlangService.sql(str(req, "sql"))));
    }

    @RequestMapping("/checkpoint")
    @ResponseBody
    public String checkpoint() { return handle(() -> zlangService.checkpoint()); }

    @RequestMapping("/runtime")
    @ResponseBody
    public String runtime() { return handle(() -> zlangService.runtimeSnapshot()); }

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
        return handle(() -> zlangService.setClassLimit(value));
    }

    // ===== 响应封装：新版 {ok, key:value}；旧版 {success, data} 由 okLegacy =====

    private interface Handler { Object call() throws Exception; }

    private String handle(Handler h) {
        try {
            Object v = h.call();
            // 新版 handler 返回带 "ok"/key 的 map；旧版返回裸数据 map
            if (v instanceof Map && ((Map<?, ?>) v).containsKey("ok")) return json(v);
            return ok(v);
        } catch (Exception e) {
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("ok", false);
            result.put("error", e.getClass().getSimpleName() + ": " + safeMessage(e));
            return json(result);
        }
    }

    private String ok(Object data) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("success", true);
        result.put("data", data);
        return json(result);
    }

    private static Map<String, Object> wrap(String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("ok", true);
        m.put(key, value);
        return m;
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

    private static String str(Map<String, Object> body, String key) {
        return body == null ? null : str(body.get(key));
    }
}
