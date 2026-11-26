package com.omni.business.assistance.officesuite.controller;

import com.omni.business.assistance.officesuite.model.SuiteBlock;
import com.omni.business.assistance.officesuite.model.ExportRequest;
import com.omni.business.assistance.officesuite.model.SuiteDoc;
import com.omni.business.assistance.officesuite.service.OfficeSuiteService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.spring.mvc.FileItem;
import com.omni.framework.spring.mvc.MultipartResolver;
import com.omni.framework.spring.mvc.RequestContextHolder;
import com.omni.framework.util.JsonUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Office/PDF 处理套件 HTTP 入口。
 * <p>/officesuite/api/capabilities  支持格式与能力</p>
 * <p>/officesuite/api/parse         上传文件 → 解析结构</p>
 * <p>/officesuite/api/export        元素数组 → 生成文件</p>
 * <p>/officesuite/api/convert       上传文件 → 解析 → 导出目标格式</p>
 */
@Controller
@RequestMapping("/officesuite/api")
public class OfficeSuiteController {
    @Autowired
    private OfficeSuiteService service;

    /** 支持格式与能力 */
    @RequestMapping("/capabilities")
    @ResponseBody
    public String capabilities() {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("formats", service.capabilities());
        return JsonUtil.toJson(resp);
    }

    /** 解析上传文件 → SuiteDoc 结构 */
    @RequestMapping("/parse")
    @ResponseBody
    public String parse() {
        try {
            MultipartResolver mp = RequestContextHolder.getRequest().getMultipartResolver();
            if (mp == null) return err("请求不是 multipart");
            FileItem file = mp.getFileItem("file");
            if (file == null) return err("缺少 file 字段");
            String source = mp.getParameter("source");
            if (source == null || source.isEmpty()) source = extOf(file.getFileName());
            SuiteDoc doc = service.parse(file.getBytes(), source);
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", true);
            resp.put("doc", doc);
            return JsonUtil.toJson(resp);
        } catch (Exception e) {
            return err("解析失败: " + e.getMessage());
        }
    }

    /** 元素 → 目标格式文件（导出/生成） */
    @RequestMapping("/export")
    @ResponseBody
    @SuppressWarnings("unchecked")
    public String export(@RequestBody Map<String, Object> body) {
        if (body == null) return err("请求体为空");
        try {
            ExportRequest req = buildRequest(body);
            return JsonUtil.toJson(service.export(req));
        } catch (Exception e) {
            return err("导出失败: " + e.getMessage());
        }
    }

    /** 上传文件 → 先解析再导出目标格式（转换） */
    @RequestMapping("/convert")
    @ResponseBody
    public String convert() {
        try {
            MultipartResolver mp = RequestContextHolder.getRequest().getMultipartResolver();
            if (mp == null) return err("请求不是 multipart");
            FileItem file = mp.getFileItem("file");
            if (file == null) return err("缺少 file 字段");
            String source = mp.getParameter("source");
            if (source == null || source.isEmpty()) source = extOf(file.getFileName());
            String target = mp.getParameter("target");
            if (target == null || target.isEmpty()) return err("缺少目标格式 target");
            String title = mp.getParameter("title");
            String fileName = mp.getParameter("fileName");

            ExportRequest req = new ExportRequest();
            req.setTarget(target);
            req.setTitle(title != null && !title.isEmpty() ? title : fileNameOf(file.getFileName()));
            req.setFileName(fileName != null && !fileName.isEmpty() ? fileName : fileNameOf(file.getFileName()));
            return JsonUtil.toJson(service.convert(file.getBytes(), source, req));
        } catch (Exception e) {
            return err("转换失败: " + e.getMessage());
        }
    }

    /** 从请求体装配 ExportRequest（含 blocks 元素数组） */
    @SuppressWarnings("unchecked")
    private ExportRequest buildRequest(Map<String, Object> body) {
        ExportRequest req = new ExportRequest();
        req.setTarget(str(body.get("target")));
        req.setTitle(str(body.get("title")));
        req.setFileName(str(body.get("fileName")));
        Object blocksObj = body.get("blocks");
        if (blocksObj instanceof List) {
            List<SuiteBlock> blocks = new ArrayList<>();
            for (Object o : (List<Object>) blocksObj) {
                if (o instanceof Map) blocks.add(toBlock((Map<String, Object>) o));
            }
            req.setBlocks(blocks);
        }
        Object opts = body.get("options");
        if (opts instanceof Map) {
            Map<String, Object> om = (Map<String, Object>) opts;
            ExportRequest.MapOptions mo = req.getOptions();
            if (om.get("font") != null) mo.setFont(str(om.get("font")));
            if (om.get("fontSize") != null) mo.setFontSize(Integer.parseInt(str(om.get("fontSize"))));
            if (om.get("author") != null) mo.setAuthor(str(om.get("author")));
            if (om.get("landscape") != null) mo.setLandscape(Boolean.parseBoolean(str(om.get("landscape"))));
        }
        return req;
    }

    @SuppressWarnings("unchecked")
    private SuiteBlock toBlock(Map<String, Object> m) {
        SuiteBlock b = new SuiteBlock();
        b.setType(str(m.get("type")));
        b.setText(str(m.get("text")));
        if (m.get("level") != null) {
            try { b.setLevel(Integer.parseInt(str(m.get("level")))); } catch (Exception ignored) {}
        }
        Object items = m.get("items");
        if (items instanceof List) {
            List<String> list = new ArrayList<>();
            for (Object o : (List<Object>) items) list.add(str(o));
            b.setItems(list);
        }
        Object rows = m.get("rows");
        if (rows instanceof List) {
            List<List<String>> table = new ArrayList<>();
            for (Object r : (List<Object>) rows) {
                List<String> row = new ArrayList<>();
                if (r instanceof List) for (Object c : (List<Object>) r) row.add(str(c));
                table.add(row);
            }
            b.setRows(table);
        }
        if (m.get("headerRow") != null) b.setHeaderRow(Boolean.parseBoolean(str(m.get("headerRow"))));
        return b;
    }

    private String extOf(String fileName) {
        if (fileName == null) return "";
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(dot + 1).toLowerCase() : "";
    }

    private String fileNameOf(String fileName) {
        if (fileName == null) return "document";
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private String str(Object o) { return o == null ? null : String.valueOf(o); }

    private String err(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return JsonUtil.toJson(m);
    }
}
