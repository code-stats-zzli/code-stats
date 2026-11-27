package com.omni.business.assistance.diskmanager.controller;

import com.omni.business.assistance.diskmanager.model.ScanReport;
import com.omni.business.assistance.diskmanager.service.*;
import com.omni.framework.spring.annotation.*;
import com.omni.framework.spring.mvc.ResponseContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletResponse;
import com.omni.framework.util.JsonUtil;
import com.omni.framework.util.ParamUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 磁盘管理 HTTP 入口：/diskmanager/api/*
 * <p>磁盘列表 / 检索 / 扫描分析 / 批量下载 / 删除进隔离区 / 恢复 / 彻底清除隔离区。</p>
 */
@Controller
@RequestMapping("/diskmanager/api")
public class DiskManagerController {

    @Autowired private DiskInfoService diskInfoService;
    @Autowired private FileSearchService fileSearchService;
    @Autowired private DiskScanService diskScanService;
    @Autowired private FileOperateService fileOperateService;

    private String err(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return JsonUtil.toJson(m);
    }

    /** 磁盘列表 */
    @RequestMapping("/volumes")
    @ResponseBody
    public String volumes() {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            resp.put("success", true);
            resp.put("volumes", diskInfoService.listVolumes());
        } catch (Exception e) {
            return err("读取磁盘失败: " + e.getMessage());
        }
        return JsonUtil.toJson(resp);
    }

    /** Everything 风格检索 */
    @RequestMapping("/search")
    @ResponseBody
    public String search() {
        try {
            Map<String, String> p = ParamUtils.parseQueryParams();
            FileSearchService.Query q = new FileSearchService.Query();
            q.rootType = p.get("rootType");
            q.keyword = p.getOrDefault("keyword", "");
            q.ext = p.get("ext");
            q.minSize = parseLong(p.get("minSize"));
            q.maxSize = parseLong(p.get("maxSize"));
            q.resultLimit = parseInt(p.get("limit"));
            q.scanLimit = parseInt(p.get("scanLimit"));
            q.timeLimitMs = parseLong(p.get("timeLimit"));
            q.nameOnly = !"false".equalsIgnoreCase(p.get("nameOnly"));
            return JsonUtil.toJson(fileSearchService.search(q));
        } catch (Exception e) {
            return err("检索失败: " + e.getMessage());
        }
    }

    /** 扫描分析（大文件/垃圾文件/分类，只读） */
    @RequestMapping("/scan")
    @ResponseBody
    public String scan(@RequestBody Map<String, Object> body) {
        if (body == null) return err("请求体为空");
        try {
            DiskScanService.Options opt = new DiskScanService.Options();
            opt.rootType = str(body.get("rootType"));
            opt.path = str(body.get("path"));
            opt.largeThreshold = parseLongObj(body.get("largeThreshold"));
            opt.scanLimit = parseIntObj(body.get("scanLimit"));
            opt.timeLimitMs = parseLongObj(body.get("timeLimit"));
            opt.scanGarbage = !Boolean.FALSE.equals(body.get("scanGarbage"));
            opt.scanCategory = !Boolean.FALSE.equals(body.get("scanCategory"));
            opt.scanLarge = !Boolean.FALSE.equals(body.get("scanLarge"));
            ScanReport report = diskScanService.scan(opt);

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", true);
            resp.put("report", report);
            return JsonUtil.toJson(resp);
        } catch (Exception e) {
            return err("扫描失败: " + e.getMessage());
        }
    }

    /** 批量下载：POST JSON {paths:[...]} → zip 流 */
    @RequestMapping("/download")
    public void download(@RequestBody Map<String, Object> body) throws Exception {
        HttpServletResponse resp = ResponseContextHolder.getResponse();
        if (resp == null) return;
        if (body == null) {
            resp.setStatus(400, "Bad Request");
            resp.write("请求体为空");
            resp.send();
            return;
        }
        @SuppressWarnings("unchecked")
        List<String> paths = (List<String>) body.get("paths");
        try {
            if (paths == null || paths.isEmpty()) throw new IllegalArgumentException("未选择文件");
            byte[] zip = fileOperateService.downloadZip(paths);
            String fileName = "diskmanager-batch-" + System.currentTimeMillis() + ".zip";
            String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8.name()).replaceAll("\\+", "%20");
            resp.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encoded);
            try (java.io.ByteArrayInputStream in = new java.io.ByteArrayInputStream(zip)) {
                resp.sendStatic(in, "application/zip", zip.length);
            }
        } catch (Exception e) {
            resp.setStatus(500, "Internal Server Error");
            resp.write("下载失败: " + e.getMessage());
            resp.send();
        }
    }

    /** 删除（进隔离区）：POST JSON {paths:[...]} */
    @RequestMapping("/delete")
    @ResponseBody
    public String delete(@RequestBody Map<String, Object> body) {
        if (body == null) return err("请求体为空");
        try {
            @SuppressWarnings("unchecked")
            List<String> paths = (List<String>) body.get("paths");
            return JsonUtil.toJson(fileOperateService.moveToTrash(paths));
        } catch (Exception e) {
            return err("删除失败: " + e.getMessage());
        }
    }

    /** 恢复：POST JSON {batchId?: "..."} */
    @RequestMapping("/restore")
    @ResponseBody
    public String restore(@RequestBody Map<String, Object> body) {
        try {
            String batchId = body == null ? null : str(body.get("batchId"));
            return JsonUtil.toJson(fileOperateService.restore(batchId));
        } catch (Exception e) {
            return err("恢复失败: " + e.getMessage());
        }
    }

    /** 隔离区批次列表 */
    @RequestMapping("/trash")
    @ResponseBody
    public String trash() {
        try {
            return JsonUtil.toJson(fileOperateService.listTrash());
        } catch (Exception e) {
            return err("读取隔离区失败: " + e.getMessage());
        }
    }

    /** 彻底清除隔离区（物理删除，不可恢复）：POST JSON {batchId?: "..."}，batchId 为空则清空全部 */
    @RequestMapping("/purge")
    @ResponseBody
    public String purge(@RequestBody Map<String, Object> body) {
        try {
            String batchId = body == null ? null : str(body.get("batchId"));
            return JsonUtil.toJson(fileOperateService.purge(batchId));
        } catch (Exception e) {
            return err("清除隔离区失败: " + e.getMessage());
        }
    }

    // ============ 参数工具 ============
    private String str(Object o) { return o == null ? null : String.valueOf(o); }
    private Long parseLong(String s) { return s == null || s.trim().isEmpty() ? null : Long.valueOf(s.trim()); }
    private Integer parseInt(String s) { return s == null || s.trim().isEmpty() ? null : Integer.valueOf(s.trim()); }
    private Long parseLongObj(Object o) { return o == null || String.valueOf(o).trim().isEmpty() ? null : Long.valueOf(String.valueOf(o).trim()); }
    private Integer parseIntObj(Object o) { return o == null || String.valueOf(o).trim().isEmpty() ? null : Integer.valueOf(String.valueOf(o).trim()); }
}
