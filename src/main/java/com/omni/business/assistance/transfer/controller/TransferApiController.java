package com.omni.business.assistance.transfer.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.transfer.model.ExecutionInstance;
import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.business.assistance.transfer.model.TransferTask;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.business.assistance.transfer.service.*;
import com.omni.framework.spring.annotation.*;
import com.omni.framework.util.JsonUtil;

import java.util.*;

/**
 * 传输体系 API：配置管理 / 任务管理 / Web 连接器 / 执行实例 / 统一调度。
 *
 * <pre>
 * /transfer/api/connectors          GET    连接器列表
 * /transfer/api/connectors/save    POST   新增/更新连接器
 * /transfer/api/connectors/delete  POST   {id}
 * /transfer/api/connectors/test    POST   测试连接并拿 key
 *
 * /transfer/api/configs            GET    多套配置列表
 * /transfer/api/configs/save      POST   新增/更新配置
 * /transfer/api/configs/delete    POST   {id}
 * /transfer/api/configs/duplicate POST   {id}
 * /transfer/api/configs/import    POST   {json}
 * /transfer/api/configs/export    GET    ?id= 或 ?all=true
 *
 * /transfer/api/tasks              GET    任务列表
 * /transfer/api/tasks/save        POST   新增/更新任务
 * /transfer/api/tasks/delete      POST   {id}
 * /transfer/api/tasks/submit      POST   {ids:[...], action:AUTO/DOWNLOAD/UPLOAD, trigger}
 *
 * /transfer/api/executions         GET    执行实例列表
 * /transfer/api/executions/confirm POST  {id, approve}
 * /transfer/api/executions/stop    POST   {id}
 * /transfer/api/executions/retry   POST   {id}
 * /transfer/api/executions/reset-state POST
 * /transfer/api/schedule/status    GET    统一调度状态
 *
 * /transfer/api/parse             POST   {text} 识别 curl/HAR/Postman/fetch/JSON/HTTP 并生成字段补丁
 * </pre>
 */
@Controller
@RequestMapping("/transfer/api")
public class TransferApiController {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Autowired private WebConnectorService connectorService;
    @Autowired private TransferConfigStore configStore;
    @Autowired private TaskService taskService;
    @Autowired private ExecutionService executionService;
    @Autowired private RequestImportService requestImportService;

    // ==================== Web 连接器 ====================

    @RequestMapping("/connectors")
    @ResponseBody
    public String connectors() {
        return ok("connectors", connectorService.list());
    }

    @RequestMapping("/connectors/save")
    @ResponseBody
    public String saveConnector(@RequestBody Map<String, Object> body) {
        try {
            WebConnector c = MAPPER.convertValue(body, WebConnector.class);
            return ok("connector", connectorService.save(c));
        } catch (Exception e) {
            return err("保存连接器失败: " + e.getMessage());
        }
    }

    @RequestMapping("/connectors/delete")
    @ResponseBody
    public String deleteConnector(@RequestBody Map<String, Object> body) {
        boolean removed = connectorService.delete(str(body, "id"));
        return ok("deleted", removed);
    }

    @RequestMapping("/connectors/test")
    @ResponseBody
    public String testConnector(@RequestBody Map<String, Object> body) {
        try {
            WebConnector c = MAPPER.convertValue(body, WebConnector.class);
            return JsonUtil.toJson(connectorService.test(c));
        } catch (Exception e) {
            return err("测试失败: " + e.getMessage());
        }
    }

    /** 智能探测：跟随跳转（含统一认证链）→ 解析登录页/JS → 识别登录接口与认证方式 */
    @RequestMapping("/connectors/probe")
    @ResponseBody
    public String probeConnector(@RequestBody Map<String, Object> body) {
        try {
            String url = str(body, "url");
            if (url == null || url.trim().isEmpty()) {
                WebConnector c = MAPPER.convertValue(body, WebConnector.class);
                url = c.baseUrl();
            }
            int timeout = body.get("timeoutSeconds") == null ? 12
                    : Integer.parseInt(String.valueOf(body.get("timeoutSeconds")));
            WebConnector c2 = MAPPER.convertValue(body, WebConnector.class);
            return JsonUtil.toJson(connectorService.probe(url, c2.headers, timeout));
        } catch (Exception e) {
            return err("探测失败: " + e.getMessage());
        }
    }

    // ==================== 配置管理 ====================

    @RequestMapping("/configs")
    @ResponseBody
    public String configs() {
        return ok("configs", configStore.list());
    }

    @RequestMapping("/configs/save")
    @ResponseBody
    public String saveConfig(@RequestBody Map<String, Object> body) {
        try {
            TransferConfig c = MAPPER.convertValue(body, TransferConfig.class);
            return ok("config", configStore.save(c));
        } catch (Exception e) {
            return err("保存配置失败: " + e.getMessage());
        }
    }

    @RequestMapping("/configs/delete")
    @ResponseBody
    public String deleteConfig(@RequestBody Map<String, Object> body) {
        return ok("deleted", configStore.delete(str(body, "id")));
    }

    @RequestMapping("/configs/duplicate")
    @ResponseBody
    public String duplicateConfig(@RequestBody Map<String, Object> body) {
        return ok("duplicated", configStore.duplicate(str(body, "id")));
    }

    @RequestMapping("/configs/import")
    @ResponseBody
    public String importConfig(@RequestBody Map<String, Object> body) {
        try {
            String json = str(body, "json");
            int n = configStore.importJson(json);
            return ok("imported", n, "configs", configStore.list());
        } catch (Exception e) {
            return err("导入配置失败: " + e.getMessage());
        }
    }

    @RequestMapping("/configs/export")
    @ResponseBody
    public String exportConfig(@RequestParam(value = "id", required = false) String id,
                               @RequestParam(value = "all", required = false) String all) {
        String json = Boolean.TRUE.equals(Boolean.valueOf(all)) ? configStore.exportAllJson() : configStore.exportJson(id);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("json", json);
        return JsonUtil.toJson(m);
    }

    // ==================== 任务管理 ====================

    @RequestMapping("/tasks")
    @ResponseBody
    public String tasks() {
        return ok("tasks", taskService.list());
    }

    @RequestMapping("/tasks/save")
    @ResponseBody
    public String saveTask(@RequestBody Map<String, Object> body) {
        try {
            TransferTask t = MAPPER.convertValue(body, TransferTask.class);
            return ok("task", taskService.save(t));
        } catch (Exception e) {
            return err("保存任务失败: " + e.getMessage());
        }
    }

    @RequestMapping("/tasks/delete")
    @ResponseBody
    public String deleteTask(@RequestBody Map<String, Object> body) {
        return ok("deleted", taskService.delete(str(body, "id")));
    }

    @RequestMapping("/tasks/submit")
    @ResponseBody
    public String submitTasks(@RequestBody Map<String, Object> body) {
        try {
            List<String> ids = new ArrayList<>();
            Object raw = body == null ? null : body.get("ids");
            if (raw instanceof List) {
                for (Object o : (List<?>) raw) if (o != null) ids.add(String.valueOf(o));
            } else if (raw != null && !String.valueOf(raw).trim().isEmpty()) {
                ids.add(String.valueOf(raw));
            }
            String action = str(body, "action");
            String trigger = str(body, "trigger");
            List<ExecutionInstance> list = executionService.submit(ids, action, trigger);
            return ok("executions", list, "message", "已提交 " + list.size() + " 个执行实例");
        } catch (Exception e) {
            return err("提交任务失败: " + e.getMessage());
        }
    }

    // ==================== 执行实例 ====================

    @RequestMapping("/executions")
    @ResponseBody
    public String executions() {
        return ok("executions", executionService.list(), "status", executionService.status());
    }

    @RequestMapping("/executions/confirm")
    @ResponseBody
    public String confirmExecution(@RequestBody Map<String, Object> body) {
        return JsonUtil.toJson(executionService.confirm(str(body, "id"), !Boolean.FALSE.equals(body.get("approve"))));
    }

    @RequestMapping("/executions/stop")
    @ResponseBody
    public String stopExecution(@RequestBody Map<String, Object> body) {
        return JsonUtil.toJson(executionService.stop(str(body, "id")));
    }

    @RequestMapping("/executions/retry")
    @ResponseBody
    public String retryExecution(@RequestBody Map<String, Object> body) {
        ExecutionInstance e = executionService.retry(str(body, "id"));
        return e == null ? err("执行编号不存在") : ok("execution", e);
    }

    @RequestMapping("/executions/reset-state")
    @ResponseBody
    public String resetState() {
        return ok("cleared", executionService.resetUploadState());
    }

    @RequestMapping("/schedule/status")
    @ResponseBody
    public String scheduleStatus() {
        return ok("status", executionService.status());
    }

    // ==================== 请求识别导入 ====================

    @RequestMapping("/parse")
    @ResponseBody
    public String parseRequest(@RequestBody Map<String, Object> body) {
        try {
            String text = str(body, "text");
            return JsonUtil.toJson(requestImportService.parse(text));
        } catch (Exception e) {
            return err("识别失败: " + e.getMessage());
        }
    }

    // ==================== 工具 ====================

    private static String str(Map<String, Object> m, String key) {
        if (m == null) return null;
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private String ok(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return JsonUtil.toJson(m);
    }

    private String err(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return JsonUtil.toJson(m);
    }
}
