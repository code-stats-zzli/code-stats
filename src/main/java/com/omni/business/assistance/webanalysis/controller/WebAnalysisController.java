package com.omni.business.assistance.webanalysis.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.business.assistance.transfer.service.WebConnectorService;
import com.omni.business.assistance.mucp.service.MucpConnectorService;
import com.omni.business.assistance.webanalysis.service.WebAnalysisService;
import com.omni.framework.crawler.CrawlOptions;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 网站分析 / 通用爬虫 API。
 *
 * <pre>
 * POST /webanalysis/api/start      {startUrl, connectorId, loginFirst, maxDepth, ...} -> {taskId}
 * GET  /webanalysis/api/status     ?taskId=   实时进度与日志
 * GET  /webanalysis/api/result     ?taskId=   分类分组结果 + 明细
 * POST /webanalysis/api/stop       {taskId}
 * GET  /webanalysis/api/tasks                  历史任务列表
 * GET  /webanalysis/api/task       ?id=       读取历史任务完整结果
 * POST /webanalysis/api/delete     {id}
 * GET  /webanalysis/api/connectors            可用 Web 连接器（不含密码）
 * GET  /webanalysis/api/config                默认参数与能力
 * GET  /webanalysis/api/export     ?taskId=&format=json|md|csv
 * </pre>
 */
@Controller
@RequestMapping("/webanalysis/api")
public class WebAnalysisController {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Autowired
    private WebAnalysisService analysisService;

    @Autowired
    private WebConnectorService connectorService;

    /** 网站分析的连接器能力由 MUCP 提供：四类连接器 + 能力清单。 */
    @Autowired
    private MucpConnectorService mucpConnectorService;

    /**
     * MUCP 连接器目录：前端据此展示"网站分析的连接由 MUCP 构建"及四类连接器能力。
     */
    @RequestMapping("/mucpTypes")
    @ResponseBody
    public String mucpTypes() {
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", true);
            m.put("types", mucpConnectorService.types());
            return JsonUtil.toJson(m);
        } catch (Exception e) {
            return err("读取 MUCP 连接器目录失败：" + brief(e));
        }
    }

    @RequestMapping("/start")
    @ResponseBody
    public String start(@RequestBody Map<String, Object> body) {
        try {
            CrawlOptions options = MAPPER.convertValue(body == null ? new LinkedHashMap<>() : body, CrawlOptions.class);
            String taskId = analysisService.start(options);
            return JsonUtil.toJson(Map.of("success", true, "taskId", taskId));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return err(e.getMessage());
        } catch (Exception e) {
            return err("启动失败：" + brief(e));
        }
    }

    @RequestMapping("/status")
    @ResponseBody
    public String status(@RequestParam("taskId") String taskId) {
        Map<String, Object> status = analysisService.status(taskId);
        if (status == null) return err("任务不存在或已过期");
        return JsonUtil.toJson(status);
    }

    @RequestMapping("/result")
    @ResponseBody
    public String result(@RequestParam("taskId") String taskId) {
        Map<String, Object> view = analysisService.result(taskId);
        if (view == null) return err("结果不存在");
        return JsonUtil.toJson(view);
    }

    @RequestMapping("/stop")
    @ResponseBody
    public String stop(@RequestBody Map<String, Object> body) {
        String taskId = str(body, "taskId");
        boolean ok = analysisService.stop(taskId);
        return JsonUtil.toJson(Map.of("success", ok, ok ? "message" : "error",
                ok ? "停止指令已下发" : "任务不存在"));
    }

    @RequestMapping("/tasks")
    @ResponseBody
    public String tasks() {
        return JsonUtil.toJson(Map.of("success", true, "tasks", analysisService.listTasks()));
    }

    @RequestMapping("/task")
    @ResponseBody
    public String task(@RequestParam("id") String id) {
        Map<String, Object> view = analysisService.result(id);
        if (view == null) return err("任务不存在");
        return JsonUtil.toJson(view);
    }

    @RequestMapping("/delete")
    @ResponseBody
    public String delete(@RequestBody Map<String, Object> body) {
        String id = str(body, "id");
        boolean ok = analysisService.delete(id);
        return JsonUtil.toJson(Map.of("success", ok));
    }

    @RequestMapping("/connectors")
    @ResponseBody
    public String connectors() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (WebConnector c : connectorService.list()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.id);
            m.put("name", c.name);
            m.put("ip", c.ip);
            m.put("port", c.port);
            m.put("address", c.address);
            m.put("homeUrl", c.homeUrl);
            m.put("loginUrl", c.loginUrl);
            m.put("loginUsername", c.loginUsername);
            m.put("hasPassword", c.loginPassword != null && !c.loginPassword.isEmpty());
            m.put("hasKey", c.key != null && !c.key.isEmpty());
            m.put("keyName", c.keyName);
            m.put("keyPlacement", c.keyPlacement);
            m.put("lastTestMessage", c.lastTestMessage);
            m.put("baseUrl", c.baseUrl());
            m.put("authMode", c.authMode == null ? "" : c.authMode);
            m.put("loginType", c.loginType == null ? "" : c.loginType);
            m.put("tokenField", c.tokenField == null ? "" : c.tokenField);
            m.put("keyPrefix", c.keyPrefix == null ? "" : c.keyPrefix);
            m.put("cookieCount", c.cookieMap().size());
            m.put("hasCookie", !c.plainCookieHeader().isEmpty());
            List<String> headerNames = new ArrayList<>();
            if (c.headers != null) {
                for (com.omni.business.assistance.transfer.model.TransferConfig.Param p : c.headers) {
                    if (p != null && p.enabled && p.name != null && !p.name.trim().isEmpty()) headerNames.add(p.name);
                }
            }
            m.put("headerNames", headerNames);
            m.put("accessHint", "认证=" + (c.authMode == null || c.authMode.isEmpty() ? "未识别" : c.authMode)
                    + " / " + (c.keyPlacement == null ? "header" : c.keyPlacement)
                    + (c.keyName == null || c.keyName.isEmpty() ? "" : " " + c.keyName)
                    + (c.key == null || c.key.isEmpty() ? "" : "=***")
                    + " / Cookie " + c.cookieMap().size() + " 个"
                    + " / Header " + headerNames.size() + " 个");
            list.add(m);
        }
        return JsonUtil.toJson(Map.of("success", true, "connectors", list));
    }

    @RequestMapping("/config")
    @ResponseBody
    public String config() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("maxDepth", 3);
        m.put("maxPages", 80);
        m.put("maxApis", 500);
        m.put("concurrency", 4);
        m.put("delayMs", 250);
        m.put("timeoutSeconds", 25);
        m.put("browserAvailable", com.omni.common.util.PlaywrightStealthUtil.isAvailable());
        m.put("storageTable", "resources/database/web_analysis_task.json");
        m.put("catalogTable", "resources/database/connector_page_catalog.json");
        return JsonUtil.toJson(Map.of("success", true, "config", m));
    }

    @RequestMapping("/export")
    public void export(@RequestParam("taskId") String taskId,
                       @RequestParam(value = "format", required = false, defaultValue = "json") String format) throws Exception {
        HttpServletResponse response = ResponseContextHolder.getResponse();
        String content = analysisService.export(taskId, format);
        if (content == null) {
            response.setStatus(404, "Not Found");
            response.write("结果不存在");
            response.send();
            return;
        }
        String fmt = format == null ? "json" : format.toLowerCase();
        String ext = fmt.startsWith("md") ? "md" : fmt.equals("csv") ? "csv" : "json";
        String contentType = ext.equals("csv") ? "text/csv; charset=utf-8" : "text/plain; charset=utf-8";
        String fileName = "site-analysis-" + taskId + "." + ext;
        response.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"");
        response.setContentType(contentType);
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        response.setHeader("Content-Length", String.valueOf(bytes.length));
        response.write(content);
        response.send();
    }

    // ==================== 工具 ====================

    private static String str(Map<String, Object> m, String key) {
        if (m == null) return null;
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
