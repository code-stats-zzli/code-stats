package com.omni.business.assistance.officesuite.preview;

import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.util.JsonUtil;
import com.omni.framework.util.ParamUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 预览 HTTP 入口：/officesuite/api/preview*
 * <p>统一把文件按目录读取 → SuiteDoc → HTML，返回给前端 iframe 渲染。</p>
 */
@Controller
@RequestMapping("/officesuite/api")
public class PreviewController {
    @Autowired
    private PreviewService service;

    @Autowired
    private DiskBrowseService diskBrowseService;

    /** 支持预览的格式清单 */
    @RequestMapping("/preview-capabilities")
    @ResponseBody
    public String capabilities() {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("formats", service.capabilities());
        return JsonUtil.toJson(resp);
    }

    /** 列出本机所有磁盘根：GET /disk-roots */
    @RequestMapping("/disk-roots")
    @ResponseBody
    public String diskRoots() {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            resp.put("success", true);
            resp.put("roots", diskBrowseService.listRoots());
        } catch (Exception e) {
            resp.put("success", false);
            resp.put("error", "读取磁盘列表失败: " + e.getMessage());
        }
        return JsonUtil.toJson(resp);
    }

    /** 磁盘目录树：GET /disk-tree?rootType=disk:C:\&path=xxx */
    @RequestMapping("/disk-tree")
    @ResponseBody
    public String diskTree() {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            Map<String, String> params = ParamUtils.parseQueryParams();
            String rootType = params.get("rootType");
            String path = params.getOrDefault("path", "");
            resp.put("success", true);
            resp.put("data", diskBrowseService.tree(rootType, path, true));
        } catch (Exception e) {
            resp.put("success", false);
            resp.put("error", "读取磁盘目录失败: " + e.getMessage());
        }
        return JsonUtil.toJson(resp);
    }

    /** 按目录路径预览：GET ?rootType=local&path=xxx.docx */
    @RequestMapping("/preview")
    @ResponseBody
    public String preview() {
        try {
            Map<String, String> params = ParamUtils.parseQueryParams();
            String rootType = params.get("rootType");
            String path = params.get("path");
            return JsonUtil.toJson(service.preview(rootType, path));
        } catch (Exception e) {
            Map<String, Object> err = new LinkedHashMap<>();
            err.put("success", false);
            err.put("error", "预览请求失败: " + e.getMessage());
            return JsonUtil.toJson(err);
        }
    }
}
