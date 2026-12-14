package com.omni.business.assistance.mucp.controller;

import com.omni.business.assistance.mucp.service.LocalConnectorStore;
import com.omni.business.assistance.mucp.service.MucpBatchProbeService;
import com.omni.business.assistance.mucp.service.MucpConnectorService;
import com.omni.framework.mucp.error.MucpException;
import com.omni.framework.mucp.spec.EndpointSpec;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.RequestParam;
import com.omni.framework.spring.annotation.ResponseBody;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 四类连接器的统一 Web 入口：探测 / 连接测试 / 建会话 / 能力调用 / 关闭。
 *
 * <pre>
 *   GET  /mucp/connector/api/types       四类连接器与能力目录
 *   POST /mucp/connector/api/probe       {"type":"WEB", "target":{...}}  只读探测
 *   POST /mucp/connector/api/test        {"type":"DATABASE", "target":{...}} 建连 + 能力验证
 *   POST /mucp/connector/api/connect     {"type":"WEB", "target":{...}} 建连并托管会话
 *   POST /mucp/connector/api/invoke      {"sessionId":"...", "capability":"...", "params":{...}}
 *   POST /mucp/connector/api/close       {"sessionId":"..."}
 *   POST /mucp/connector/api/save        {"type":"WEB", "name":"...", "host":"...", "port":80, ...}
 *   GET  /mucp/connector/api/saved       ?type=WEB（可选，四类通用）
 * </pre>
 *
 * <p>target 按类型填：WEB={homeUrl,loginUrl,username,password,...}；
 * DATABASE={jdbcUrl,dbType,username,password,version} 或 {host,port,database,dbType,username,password}；
 * SSH={host,port,username,password}；MAIL={host,port,username,password,id}。</p>
 *
 * <p>密码在请求体里是必需的（否则 MUCP 无法完成认证），但只在内存中注册成凭证引用，
 * 响应里绝不包含明文。</p>
 */
@Controller
@RequestMapping("/mucp/connector/api")
public class MucpConnectorController {

    @Autowired
    private MucpConnectorService connectorService;
    @Autowired
    private LocalConnectorStore localConnectorStore;

    @Autowired
    private MucpBatchProbeService batchProbeService;

    @RequestMapping("/types")
    @ResponseBody
    public String types() {
        return ok(connectorService.types());
    }

    @RequestMapping("/probe")
    @ResponseBody
    public String probe(@RequestBody Map<String, Object> req) {
        try {
            EndpointSpec spec = spec(req);
            return ok(connectorService.probe(spec));
        } catch (Exception e) {
            return fail(e);
        }
    }

    /**
     * 智能探测：{"host":"127.0.0.1","port":8080,"hintType":"WEB"}
     * 不预设型号，返回「大类 → 小类 → 系统」三层分类 + WEB 默认 5 种命中提示。
     */
    @RequestMapping("/detect")
    @ResponseBody
    public String detect(@RequestBody Map<String, Object> req) {
        try {
            if (req == null) throw new IllegalArgumentException("请求体为空");
            Object raw = req.get("target");
            Map<String, Object> t = raw instanceof Map ? (Map<String, Object>) raw : req;
            String host = str(t.get("host"));
            if (blank(host)) host = str(t.get("ip"));
            Object portObj = t.get("port");
            int port = portObj == null ? 0 : num(portObj);
            String hintType = str(req.get("type"));
            if (blank(hintType)) hintType = str(t.get("type"));
            return ok(connectorService.detect(host, port, hintType));
        } catch (Exception e) {
            return fail(e);
        }
    }

    /** 弹窗多段探测：{"type":"WEB","target":{"ip":"...","port":"22,80"},"props":{...}} */
    @RequestMapping("/probe/batch")
    @ResponseBody
    public String probeBatch(@RequestBody Map<String, Object> req) {
        try {
            if (req == null) throw new IllegalArgumentException("请求体为空");
            Object raw = req.get("target");
            Map<String, Object> target = raw instanceof Map ? (Map<String, Object>) raw : req;
            String host = str(target.get("host"));
            if (blank(host)) host = str(target.get("ip"));
            Object port = target.get("port");
            if (port == null) port = req.get("ports");
            Map<String, Object> body = new LinkedHashMap<String, Object>();
            body.put("hosts", host);
            body.put("ports", port == null ? "" : port);
            if (req.get("props") == null && target.get("system") != null) {
                Map<String, Object> props = new LinkedHashMap<String, Object>();
                props.put("system", target.get("system"));
                body.put("props", props);
            } else {
                body.put("props", req.get("props"));
            }
            body.put("concurrency", req.get("concurrency"));
            body.put("timeoutMs", req.get("timeoutMs"));
            return ok(batchProbeService.probe(body));
        } catch (Exception e) {
            return fail(e);
        }
    }

    @RequestMapping("/test")
    @ResponseBody
    public String test(@RequestBody Map<String, Object> req) {
        try {
            EndpointSpec spec = spec(req);
            return ok(connectorService.test(spec, type(req)));
        } catch (Exception e) {
            return fail(e);
        }
    }

    @RequestMapping("/connect")
    @ResponseBody
    public String connect(@RequestBody Map<String, Object> req) {
        try {
            return ok(connectorService.connect(spec(req)));
        } catch (Exception e) {
            return fail(e);
        }
    }

    @RequestMapping("/invoke")
    @ResponseBody
    @SuppressWarnings("unchecked")
    public String invoke(@RequestBody Map<String, Object> req) {
        try {
            if (req == null) return error("请求体为空");
            String sessionId = str(req.get("sessionId"));
            String capability = str(req.get("capability"));
            if (blank(sessionId)) return error("缺少 sessionId");
            if (blank(capability)) return error("缺少 capability");
            Map<String, String> params = new LinkedHashMap<String, String>();
            Object raw = req.get("params");
            if (raw instanceof Map) {
                for (Map.Entry<Object, Object> e : ((Map<Object, Object>) raw).entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        params.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                    }
                }
            }
            return ok(connectorService.invoke(sessionId, capability, params));
        } catch (Exception e) {
            return fail(e);
        }
    }

    @RequestMapping("/close")
    @ResponseBody
    public String close(@RequestBody Map<String, Object> req) {
        try {
            if (req == null || blank(str(req.get("sessionId")))) return error("缺少 sessionId");
            return ok(connectorService.close(str(req.get("sessionId"))));
        } catch (Exception e) {
            return fail(e);
        }
    }

    /** 保存到本地连接器：按类型落到各自既有存储，不新建一套。 */
    @RequestMapping("/save")
    @ResponseBody
    public String save(@RequestBody Map<String, Object> req) {
        try {
            return ok(localConnectorStore.save(req));
        } catch (Exception e) {
            return fail(e);
        }
    }

    /** 已保存的本地连接器（脱敏，不含密码/密文）。 */
    @RequestMapping("/saved")
    @ResponseBody
    public String saved(@RequestParam(value = "type", required = false) String type) {
        try {
            return ok(localConnectorStore.list(type));
        } catch (Exception e) {
            return fail(e);
        }
    }

    // ===== 请求解析 =====

    @SuppressWarnings("unchecked")
    private EndpointSpec spec(Map<String, Object> req) {
        if (req == null) throw new IllegalArgumentException("请求体为空");
        String type = type(req);
        Object raw = req.get("target");
        if (!(raw instanceof Map)) throw new IllegalArgumentException("缺少 target 对象");
        Map<String, Object> t = (Map<String, Object>) raw;
        // 已保存连接器只带 id + 主机端口（列表脱敏不含密码），按 id 取回明文凭证与系统型号，
        // 否则 registerCredential 拿不到密码 → 无 credentialRef → 报「缺少 credential 引用」
        t = localConnectorStore.resolveTarget(type, t);
        switch (type) {
            case MucpConnectorService.WEB:
                return webSpec(t);
            case MucpConnectorService.DATABASE:
                return databaseSpec(t);
            case MucpConnectorService.SSH:
                return connectorService.sshEndpoint(str(t.get("host")), num(t.get("port")),
                        str(t.get("username")), str(t.get("password")), str(t.get("system")));
            case MucpConnectorService.MAIL:
                return connectorService.mailEndpoint(str(t.get("host")), num(t.get("port")),
                        str(t.get("username")), str(t.get("password")), str(t.get("id")),
                        str(t.get("system")));
            default:
                throw new IllegalArgumentException("不支持的连接器类型: " + type);
        }
    }

    /** Web 目标：直接构造业务对象，复用统一的 webEndpoint 映射。 */
    private EndpointSpec webSpec(Map<String, Object> t) {
        com.omni.business.assistance.transfer.model.WebConnector c =
                new com.omni.business.assistance.transfer.model.WebConnector();
        c.id = str(t.get("id"));
        c.name = str(t.get("name"));
        c.ip = str(t.get("ip"));
        c.port = num(t.get("port"));
        c.address = str(t.get("address"));
        c.homeUrl = str(t.get("homeUrl"));
        c.loginUrl = str(t.get("loginUrl"));
        c.loginUsername = str(t.get("username"));
        c.loginPassword = str(t.get("password"));
        c.key = str(t.get("key"));
        c.keyName = str(t.get("keyName"));
        c.keyPrefix = str(t.get("keyPrefix"));
        c.tokenField = str(t.get("tokenField"));
        c.authStrategy = str(t.get("authStrategy"));
        c.usernameField = str(t.get("usernameField"));
        c.passwordField = str(t.get("passwordField"));
        return connectorService.webEndpoint(c, str(t.get("system")));
    }

    /** 数据库目标：完整 JDBC URL 优先，否则按 host/port/database 拼。 */
    private EndpointSpec databaseSpec(Map<String, Object> t) {
        String jdbcUrl = str(t.get("jdbcUrl"));
        if (!blank(jdbcUrl)) {
            return connectorService.databaseEndpoint(jdbcUrl, str(t.get("dbType")),
                    str(t.get("username")), str(t.get("password")), str(t.get("version")));
        }
        String host = str(t.get("host"));
        int port = num(t.get("port"));
        String type = str(t.get("dbType"));
        String db = str(t.get("database"));
        int p = port > 0 ? port : defaultPort(type);
        String url = jdbcPrefix(type) + "://" + host + ":" + p + "/" + db;
        return connectorService.databaseEndpoint(url, type, str(t.get("username")),
                str(t.get("password")), str(t.get("version")));
    }

    private static String type(Map<String, Object> req) {
        String t = str(req == null ? null : req.get("type"));
        return t == null || t.trim().isEmpty() ? MucpConnectorService.WEB : t.trim().toUpperCase();
    }

    private static String jdbcPrefix(String dbType) {
        if ("oracle".equalsIgnoreCase(dbType)) return "jdbc:oracle:thin";
        if ("postgresql".equalsIgnoreCase(dbType)) return "jdbc:postgresql";
        if ("sqlserver".equalsIgnoreCase(dbType)) return "jdbc:sqlserver";
        return "jdbc:mysql";
    }

    private static int defaultPort(String dbType) {
        if ("oracle".equalsIgnoreCase(dbType)) return 1521;
        if ("postgresql".equalsIgnoreCase(dbType)) return 5432;
        if ("sqlserver".equalsIgnoreCase(dbType)) return 1433;
        return 3306;
    }

    // ===== 响应封装 =====

    private String ok(Object data) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("success", true);
        result.put("data", data);
        return toJson(result);
    }

    private String fail(Exception e) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("success", false);
        if (e instanceof MucpException) {
            result.put("error", ((MucpException) e).toErrorEnvelope());
        } else {
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        return toJson(result);
    }

    private String error(String message) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("success", false);
        result.put("error", message);
        return toJson(result);
    }

    private static String toJson(Object v) {
        return com.omni.framework.mucp.util.JsonUtil.write(v);
    }

    private static String str(Object v) { return v == null ? null : String.valueOf(v); }
    private static int num(Object v) {
        if (v instanceof Number) return ((Number) v).intValue();
        try { return Integer.parseInt(String.valueOf(v)); } catch (Exception e) { return 0; }
    }
    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }
}
