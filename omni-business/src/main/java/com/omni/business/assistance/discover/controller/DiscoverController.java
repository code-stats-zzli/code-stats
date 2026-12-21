package com.omni.business.assistance.discover.controller;

import com.omni.business.assistance.discover.model.DiscoverRequest;
import com.omni.business.assistance.discover.model.DiscoverSession;
import com.omni.business.assistance.discover.model.PortFinding;
import com.omni.business.assistance.discover.service.ConnectorFactory;
import com.omni.business.assistance.discover.service.DiscoverSessionService;
import com.omni.business.assistance.discover.service.PresetCatalog;
import com.omni.business.assistance.webanalysis.service.WebAnalysisService;
import com.omni.framework.ext.crawler.CrawlOptions;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.RequestParam;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.common.util.JsonUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 资产发现 API：目标 → 端口 → 指纹 → 爬取 → 保存连接器。
 *
 * <pre>
 * GET  /discover/api/presets          预置目标（?category=数据库分类 &amp;q=关键字）
 * GET  /discover/api/presets/tree     预置目标目录树（分组 + 组内条目）
 * GET  /discover/api/local            本机概况：主机名/网卡地址/监听端口
 * GET  /discover/api/types            可保存的连接器类型
 * POST /discover/api/session          创建会话 {mode,target,presetIds[],cidr,startIp,endIp,portPolicy,customPorts,useListening,authorized}
 * POST /discover/api/scan             {sessionId} 开始扫描
 * GET  /discover/api/status           ?sessionId= 步骤/进度/日志
 * GET  /discover/api/ports            ?sessionId= 开放端口
 * POST /discover/api/probe            {sessionId, ports[]} 服务指纹
 * POST /discover/api/cancel           {sessionId}
 * POST /discover/api/save-connector   {sessionId, host, port, type, name, username, password, ...}
 * GET  /discover/api/connectors       通用连接器列表（不含密码）
 * POST /discover/api/crawl            {connectorId|startUrl, maxDepth, maxPages, useBrowser}
 * </pre>
 */
@Controller
@RequestMapping("/discover/api")
public class DiscoverController {

    @Autowired
    private DiscoverSessionService sessionService;
    @Autowired
    private ConnectorFactory connectorFactory;
    @Autowired
    private WebAnalysisService analysisService;

    @RequestMapping("/presets")
    @ResponseBody
    public String presets(@RequestParam(value = "category", required = false) String category,
                          @RequestParam(value = "q", required = false) String q) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("presets", (q != null && !q.trim().isEmpty())
                ? PresetCatalog.search(q)
                : PresetCatalog.all(category));
        m.put("categories", PresetCatalog.tree());
        m.put("counts", PresetCatalog.counts());
        m.put("total", PresetCatalog.all(null).size());
        return JsonUtil.toJson(m);
    }

    @RequestMapping("/presets/tree")
    @ResponseBody
    public String presetTree() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("groups", PresetCatalog.tree());
        m.put("counts", PresetCatalog.counts());
        m.put("total", PresetCatalog.all(null).size());
        return JsonUtil.toJson(m);
    }

    @RequestMapping("/local")
    @ResponseBody
    public String local() {
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", true);
            m.putAll(sessionService.localInfo());
            return JsonUtil.toJson(m);
        } catch (Exception e) {
            return err(e);
        }
    }

    @RequestMapping("/types")
    @ResponseBody
    public String types() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("types", ConnectorFactory.types());
        return JsonUtil.toJson(m);
    }

    @RequestMapping("/session")
    @ResponseBody
    public String createSession(@RequestBody DiscoverRequest req) {
        try {
            DiscoverSession s = sessionService.create(req);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", true);
            m.put("sessionId", s.id);
            m.put("name", s.name);
            m.put("hosts", new ArrayList<>(s.hosts));
            m.put("totalPorts", s.totalPorts);
            return JsonUtil.toJson(m);
        } catch (Exception e) {
            return err(e);
        }
    }

    @RequestMapping("/scan")
    @ResponseBody
    public String scan(@RequestBody Map<String, Object> body) {
        try {
            sessionService.startScan(str(body, "sessionId", ""));
            return ok();
        } catch (Exception e) {
            return err(e);
        }
    }

    @RequestMapping("/status")
    @ResponseBody
    public String status(@RequestParam("sessionId") String sessionId) {
        try {
            Map<String, Object> s = sessionService.status(sessionId);
            s.put("success", true);
            return JsonUtil.toJson(s);
        } catch (Exception e) {
            return err(e);
        }
    }

    @RequestMapping("/ports")
    @ResponseBody
    public String ports(@RequestParam("sessionId") String sessionId) {
        try {
            List<PortFinding> list = sessionService.ports(sessionId);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", true);
            m.put("ports", list);
            m.put("total", list.size());
            return JsonUtil.toJson(m);
        } catch (Exception e) {
            return err(e);
        }
    }

    @RequestMapping("/probe")
    @ResponseBody
    public String probe(@RequestBody Map<String, Object> body) {
        try {
            List<Integer> ports = intList(body.get("ports"));
            int n = sessionService.probe(str(body, "sessionId", ""), ports);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", true);
            m.put("count", n);
            return JsonUtil.toJson(m);
        } catch (Exception e) {
            return err(e);
        }
    }

    @RequestMapping("/cancel")
    @ResponseBody
    public String cancel(@RequestBody Map<String, Object> body) {
        try {
            boolean done = sessionService.cancel(str(body, "sessionId", ""));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", done);
            return JsonUtil.toJson(m);
        } catch (Exception e) {
            return err(e);
        }
    }

    /** 真实测试一个待保存的连接器：无需凭据则直接成功，需要则回灌 needCredentials */
    @RequestMapping("/test-connector")
    @ResponseBody
    public String testConnector(@RequestBody Map<String, Object> body) {
        try {
            String host = str(body, "host", "");
            int port = intVal(body, "port", 0);
            String sid = str(body, "sessionId", "");
            PortFinding f = null;
            // 从端口表点击时带上 sessionId 可复用探测结果；独立测试不依赖会话也能跑
            if (!sid.isEmpty()) {
                try {
                    f = sessionService.findPort(sid, host, port);
                } catch (Exception ignored) {
                }
            }
            if (f == null) f = new PortFinding(host, port, 0);
            return JsonUtil.toJson(connectorFactory.test(f, body));
        } catch (Exception e) {
            return err(e);
        }
    }

    @RequestMapping("/save-connector")
    @ResponseBody
    public String saveConnector(@RequestBody Map<String, Object> body) {
        try {
            Object saved = sessionService.saveConnector(
                    str(body, "sessionId", ""), str(body, "host", ""),
                    intVal(body, "port", 0), body);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", true);
            m.put("connector", saved);
            return JsonUtil.toJson(m);
        } catch (Exception e) {
            return err(e);
        }
    }

    @RequestMapping("/connectors")
    @ResponseBody
    public String connectors() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("connectors", connectorFactory.listGeneric());
        return JsonUtil.toJson(m);
    }

    @RequestMapping("/crawl")
    @ResponseBody
    public String crawl(@RequestBody Map<String, Object> body) {
        try {
            CrawlOptions o = new CrawlOptions();
            o.connectorId = str(body, "connectorId", "");
            o.startUrl = str(body, "startUrl", "");
            o.username = str(body, "username", "");
            o.password = str(body, "password", "");
            o.loginUrl = str(body, "loginUrl", "");
            o.loginFirst = bool(body, "loginFirst", !o.connectorId.isEmpty());
            o.maxDepth = intVal(body, "maxDepth", 3);
            o.maxPages = intVal(body, "maxPages", 80);
            o.useBrowser = bool(body, "useBrowser", false);
            String taskId = analysisService.start(o);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", true);
            m.put("taskId", taskId);
            return JsonUtil.toJson(m);
        } catch (Exception e) {
            return err(e);
        }
    }

    // ==================== 工具 ====================

    private static String ok() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        return JsonUtil.toJson(m);
    }

    private static String err(Exception e) {
        String msg = e == null ? "未知错误" : e.getMessage();
        if (msg == null || msg.isEmpty()) msg = e.getClass().getSimpleName();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return JsonUtil.toJson(m);
    }

    private static String str(Map<String, Object> m, String key, String def) {
        Object v = m == null ? null : m.get(key);
        if (v == null) return def;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? def : s;
    }

    private static int intVal(Map<String, Object> m, String key, int def) {
        Object v = m == null ? null : m.get(key);
        if (v == null) return def;
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static boolean bool(Map<String, Object> m, String key, boolean def) {
        Object v = m == null ? null : m.get(key);
        if (v == null) return def;
        if (v instanceof Boolean) return (Boolean) v;
        String s = String.valueOf(v).trim();
        return "true".equalsIgnoreCase(s) || "1".equals(s);
    }

    private static List<Integer> intList(Object v) {
        List<Integer> out = new ArrayList<>();
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                try {
                    out.add(Integer.parseInt(String.valueOf(o).trim()));
                } catch (Exception ignored) {
                }
            }
        }
        return out;
    }
}
