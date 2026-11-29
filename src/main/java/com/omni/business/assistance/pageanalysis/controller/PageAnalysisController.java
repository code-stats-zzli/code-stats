package com.omni.business.assistance.pageanalysis.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.pageanalysis.model.PageAnalysisRequest;
import com.omni.business.assistance.pageanalysis.service.PageAnalysisService;
import com.omni.business.assistance.pageanalysis.service.PageCatalogService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.RequestParam;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.spring.mvc.ResponseContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletResponse;
import com.omni.framework.util.JsonUtil;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 页面分析 API。
 *
 * <pre>
 * POST /pageanalysis/api/start
 * GET  /pageanalysis/api/status?taskId=
 * GET  /pageanalysis/api/result?taskId=
 * POST /pageanalysis/api/stop
 * GET  /pageanalysis/api/tasks
 * GET  /pageanalysis/api/task?id=
 * POST /pageanalysis/api/delete
 * GET  /pageanalysis/api/config
 * GET  /pageanalysis/api/export?taskId=&format=json|md|csv
 * GET  /pageanalysis/api/catalog/summary
 * GET  /pageanalysis/api/catalog/catalogs
 * GET  /pageanalysis/api/catalog?connectorId=
 * GET  /pageanalysis/api/catalog/pages?connectorId=
 * GET  /pageanalysis/api/catalog/page?connectorId=&pageId=
 * GET  /pageanalysis/api/catalog/tree?connectorId=
 * POST /pageanalysis/api/catalog/delete-page
 * </pre>
 */
@Controller
@RequestMapping("/pageanalysis/api")
public class PageAnalysisController {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Autowired
    private PageAnalysisService service;

    @Autowired
    private PageCatalogService catalogService;

    @RequestMapping("/start")
    @ResponseBody
    public String start(@RequestBody String body) {
        try {
            PageAnalysisRequest request = MAPPER.readValue(body == null || body.isEmpty() ? "{}" : body,
                    PageAnalysisRequest.class);
            return JsonUtil.toJson(Map.of("success", true, "taskId", service.start(request)));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return err(e.getMessage());
        } catch (Exception e) {
            return err("启动失败：" + brief(e));
        }
    }

    @RequestMapping("/status")
    @ResponseBody
    public String status(@RequestParam("taskId") String taskId) {
        Map<String, Object> m = service.status(taskId);
        if (m == null) return err("任务不存在或已过期");
        return JsonUtil.toJson(m);
    }

    @RequestMapping("/result")
    @ResponseBody
    public String result(@RequestParam("taskId") String taskId) {
        Map<String, Object> m = service.result(taskId);
        if (m == null) return err("结果不存在");
        return JsonUtil.toJson(m);
    }

    @RequestMapping("/stop")
    @ResponseBody
    public String stop(@RequestBody String body) {
        String taskId = str(parse(body), "taskId");
        boolean ok = taskId != null && service.stop(taskId);
        return JsonUtil.toJson(Map.of("success", ok, ok ? "message" : "error",
                ok ? "停止指令已下发" : "任务不存在"));
    }

    @RequestMapping("/tasks")
    @ResponseBody
    public String tasks() {
        return JsonUtil.toJson(Map.of("success", true, "tasks", service.listTasks()));
    }

    @RequestMapping("/task")
    @ResponseBody
    public String task(@RequestParam("id") String id) {
        Map<String, Object> m = service.result(id);
        if (m == null) return err("任务不存在");
        return JsonUtil.toJson(m);
    }

    @RequestMapping("/delete")
    @ResponseBody
    public String delete(@RequestBody String body) {
        String id = str(parse(body), "id");
        boolean ok = id != null && service.delete(id);
        return JsonUtil.toJson(Map.of("success", ok));
    }

    @RequestMapping("/config")
    @ResponseBody
    public String config() {
        return JsonUtil.toJson(Map.of("success", true, "config", service.config()));
    }

    @RequestMapping("/export")
    public void export(@RequestParam("taskId") String taskId,
                       @RequestParam(value = "format", required = false, defaultValue = "json") String format) throws Exception {
        String content = service.export(taskId, format);
        HttpServletResponse response = ResponseContextHolder.getResponse();
        if (content == null) {
            response.setStatus(404, "Not Found");
            response.write("结果不存在");
            response.send();
            return;
        }
        String fmt = format == null ? "json" : format.toLowerCase(java.util.Locale.ROOT);
        String ext = fmt.startsWith("md") ? "md" : fmt.equals("csv") ? "csv" : "json";
        response.setHeader("Content-Disposition", "attachment; filename=\"page-analysis-" + taskId + "." + ext + "\"");
        response.setContentType(ext.equals("csv") ? "text/csv; charset=utf-8" : "text/plain; charset=utf-8");
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        response.setHeader("Content-Length", String.valueOf(bytes.length));
        response.write(content);
        response.send();
    }

    // ==================== 页面 API 目录 ====================

    @RequestMapping("/catalog/summary")
    @ResponseBody
    public String catalogSummary() {
        return JsonUtil.toJson(Map.of("success", true, "summary", catalogService.summary()));
    }

    @RequestMapping("/catalog/catalogs")
    @ResponseBody
    public String catalogs() {
        return JsonUtil.toJson(Map.of("success", true, "catalogs", catalogService.catalogs()));
    }

    @RequestMapping("/catalog")
    @ResponseBody
    public String catalog(@RequestParam(value = "connectorId", required = false) String connectorId) {
        Map<String, Object> c = catalogService.catalog(norm(connectorId));
        if (c == null) return err("该连接器尚无已分析的页面目录");
        return JsonUtil.toJson(Map.of("success", true, "catalog", c));
    }

    @RequestMapping("/catalog/pages")
    @ResponseBody
    public String catalogPages(@RequestParam(value = "connectorId", required = false) String connectorId) {
        return JsonUtil.toJson(Map.of("success", true, "pages", catalogService.pages(norm(connectorId))));
    }

    @RequestMapping("/catalog/page")
    @ResponseBody
    public String catalogPage(@RequestParam(value = "connectorId", required = false) String connectorId,
                              @RequestParam("pageId") String pageId) {
        Map<String, Object> p = catalogService.page(norm(connectorId), pageId);
        if (p == null) return err("页面不存在");
        return JsonUtil.toJson(Map.of("success", true, "page", p));
    }

    @RequestMapping("/catalog/tree")
    @ResponseBody
    public String catalogTree(@RequestParam(value = "connectorId", required = false) String connectorId) {
        return JsonUtil.toJson(Map.of("success", true, "tree", catalogService.tree(norm(connectorId))));
    }

    private static String norm(String connectorId) {
        return connectorId == null || connectorId.trim().isEmpty()
                ? com.omni.business.assistance.pageanalysis.service.PageCatalogService.ANONYMOUS_ID
                : connectorId.trim();
    }

    @RequestMapping("/catalog/delete-page")
    @ResponseBody
    public String deleteCatalogPage(@RequestBody String body) {
        Map<String, Object> m = parse(body);
        String connectorId = str(m, "connectorId");
        String pageId = str(m, "pageId");
        boolean ok = pageId != null && catalogService.deletePage(norm(connectorId), pageId);
        return JsonUtil.toJson(Map.of("success", ok));
    }

    private static Map<String, Object> parse(String body) {
        try {
            if (body == null || body.trim().isEmpty()) return new LinkedHashMap<>();
            return MAPPER.readValue(body, Map.class);
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private static String str(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static String err(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return JsonUtil.toJson(m);
    }

    private static String brief(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }
}
