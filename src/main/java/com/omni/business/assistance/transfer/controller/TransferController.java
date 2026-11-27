package com.omni.business.assistance.transfer.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.business.assistance.transfer.service.TransferConfigService;
import com.omni.business.assistance.transfer.service.TransferFileService;
import com.omni.business.assistance.transfer.service.TransferService;
import com.omni.framework.spring.annotation.*;
import com.omni.framework.util.JsonUtil;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 下载/上传管理 API：/transfer/api/*
 */
@Controller
@RequestMapping("/transfer/api")
public class TransferController {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Autowired private TransferConfigService configService;
    @Autowired private TransferFileService fileService;
    @Autowired private TransferService transferService;

    /** 读取配置 */
    @RequestMapping("/config")
    @ResponseBody
    public String config() {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            resp.put("success", true);
            resp.put("config", configService.get());
            resp.put("configPath", configService.baseDir().toAbsolutePath().toString());
        } catch (Exception e) {
            return err("读取配置失败: " + e.getMessage());
        }
        return JsonUtil.toJson(resp);
    }

    /** 保存配置 */
    @RequestMapping("/config/save")
    @ResponseBody
    public String save(@RequestBody Map<String, Object> body) {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            if (body == null) return err("请求体为空");
            TransferConfig cfg = MAPPER.convertValue(body, TransferConfig.class);
            configService.save(cfg);
            resp.put("success", true);
            resp.put("config", cfg);
            resp.put("message", "配置已保存");
        } catch (Exception e) {
            return err("保存失败: " + e.getMessage());
        }
        return JsonUtil.toJson(resp);
    }

    /** 工作目录文件清单（传 configId 时只看该配置的工作目录） */
    @RequestMapping("/files")
    @ResponseBody
    public String files(@RequestParam(value = "configId", required = false) String configId) {
        try {
            return JsonUtil.toJson(fileService.list(configId));
        } catch (Exception e) {
            return err("读取文件失败: " + e.getMessage());
        }
    }

    /** 立即下载 */
    @RequestMapping("/download")
    @ResponseBody
    public String download() {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            resp.put("success", true);
            resp.put("job", transferService.downloadNow("MANUAL"));
        } catch (Exception e) {
            return err("启动下载失败: " + e.getMessage());
        }
        return JsonUtil.toJson(resp);
    }

    /** 立即上传 */
    @RequestMapping("/upload")
    @ResponseBody
    public String upload() {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            resp.put("success", true);
            resp.put("job", transferService.uploadNow("MANUAL"));
        } catch (Exception e) {
            return err("启动上传失败: " + e.getMessage());
        }
        return JsonUtil.toJson(resp);
    }

    /** 任务记录 + 调度状态 */
    @RequestMapping("/jobs")
    @ResponseBody
    public String jobs() {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            resp.put("success", true);
            resp.put("jobs", transferService.listJobs());
            resp.put("status", transferService.status());
        } catch (Exception e) {
            return err("读取任务失败: " + e.getMessage());
        }
        return JsonUtil.toJson(resp);
    }

    /** 人工确认/取消待执行任务 */
    @RequestMapping("/jobs/confirm")
    @ResponseBody
    public String confirm(@RequestBody Map<String, Object> body) {
        try {
            if (body == null) return err("请求体为空");
            String id = body.get("id") == null ? "" : String.valueOf(body.get("id"));
            boolean approve = !Boolean.FALSE.equals(body.get("approve"));
            return JsonUtil.toJson(transferService.confirm(id, approve));
        } catch (Exception e) {
            return err("操作失败: " + e.getMessage());
        }
    }

    /** 重置上传去重记录 */
    @RequestMapping("/state/reset")
    @ResponseBody
    public String resetState() {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            int n = transferService.resetUploadState();
            resp.put("success", true);
            resp.put("message", "已清空 " + n + " 条上传记录");
        } catch (Exception e) {
            return err("重置失败: " + e.getMessage());
        }
        return JsonUtil.toJson(resp);
    }

    /** 调度状态 */
    @RequestMapping("/status")
    @ResponseBody
    public String status() {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("status", transferService.status());
        return JsonUtil.toJson(resp);
    }

    private String err(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return JsonUtil.toJson(m);
    }
}
