package com.omni.business.assistance.repoarch.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.business.assistance.repoarch.model.ArchGraph;
import com.omni.business.assistance.repoarch.service.RepoArchService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.spring.mvc.RequestContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletRequest;
import com.omni.framework.util.JsonUtil;
import com.omni.framework.util.ParamUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RepoArch HTTP 入口（功能单位）：/repoarch/api/*
 *  - /config       默认扫描配置
 *  - /analyze      执行扫描分析（POST JSON）
 *  - /export       把扫描结果导出为指定格式（POST JSON）
 *  - /download     直接导出并以文件下载返回（GET?format=&rootDir=）
 */
@Controller
@RequestMapping("/repoarch/api")
public class RepoArchController {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired private RepoArchService service;

    @RequestMapping("/config")
    @ResponseBody
    public String config() {
        return ok(service.defaultConfig());
    }

    @RequestMapping("/analyze")
    @ResponseBody
    public String analyze() {
        try {
            JsonNode body = parseBody();
            ArchGraph graph = service.analyze(service.optionsFrom(body));
            return ok(graph);
        } catch (Exception e) {
            return err(e.getMessage());
        }
    }

    @RequestMapping("/export")
    @ResponseBody
    public String export() {
        try {
            JsonNode body = parseBody();
            String format = body.has("format") ? body.get("format").asText() : "json";
            ArchGraph graph = service.graphFrom(body);
            String text = service.export(graph, format);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("format", format);
            data.put("filename", "repoarch-" + safeName(graph.getRootDir()) + "." + ext(format));
            data.put("content", text);
            return ok(data);
        } catch (Exception e) {
            return err(e.getMessage());
        }
    }

    /** 直接下载：GET /repoarch/api/download?rootDir=...&format=html */
    @RequestMapping("/download")
    @ResponseBody
    public String download() {
        try {
            Map<String, String> params = ParamUtils.parseQueryParams();
            String rootDir = params.get("rootDir");
            if (rootDir == null || rootDir.trim().isEmpty()) rootDir = ".";
            String format = params.get("format");
            if (format == null || format.trim().isEmpty()) format = "html";
            com.omni.business.assistance.repoarch.model.ScanOptions o = service.optionsFrom(null);
            o.setRootDir(rootDir);
            ArchGraph graph = service.analyze(o);
            String text = service.export(graph, format);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("filename", "repoarch-" + safeName(rootDir) + "." + ext(format));
            data.put("content", text);
            return ok(data);
        } catch (Exception e) {
            return err(e.getMessage());
        }
    }

    // ---------- 内部工具 ----------

    private JsonNode parseBody() throws Exception {
        HttpServletRequest request = RequestContextHolder.getRequest();
        String body = request == null ? null : request.getBody();
        if (body == null || body.trim().isEmpty()) return MAPPER.createObjectNode();
        JsonNode n = MAPPER.readTree(body);
        return n == null ? MAPPER.createObjectNode() : n;
    }

    private String ok(Object data) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("data", data);
        return JsonUtil.toJson(r);
    }

    private String err(String msg) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("error", msg == null ? "未知错误" : msg);
        return JsonUtil.toJson(r);
    }

    private String ext(String format) {
        if ("mermaid".equals(format)) return "mmd";
        if ("graphviz".equals(format)) return "dot";
        if ("html".equals(format)) return "html";
        return "json";
    }

    private String safeName(String rootDir) {
        String n = rootDir == null ? "graph" : rootDir.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1);
        return n.replaceAll("[^\\w\\-]", "").isEmpty() ? "graph" : n.replaceAll("[^\\w\\-]", "");
    }
}
