package com.omni.business.assistance.mucp.controller;

import com.omni.business.assistance.mucp.service.LocalConnectorStore;
import com.omni.business.assistance.mucp.service.MucpCasService;
import com.omni.business.assistance.mucp.service.MucpInteractiveDetectService;
import com.omni.business.assistance.mucp.service.MucpBatchProbeService;
import com.omni.business.assistance.mucp.service.MucpConnectorService;
import com.omni.business.assistance.mucp.service.ZprobeUnifiedService;
import com.omni.framework.ext.mucp.error.MucpException;
import com.omni.framework.ext.mucp.spec.EndpointSpec;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.RequestParam;
import com.omni.framework.spring.annotation.ResponseBody;

import java.util.ArrayList;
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

    @Autowired
    private MucpInteractiveDetectService interactiveDetectService;

    @Autowired
    private MucpCasService casService;

    @Autowired
    private ZprobeUnifiedService zprobeService;

    /** 统一底层探测引擎描述（五层管线 + 探针清单）。 */
    @RequestMapping("/zprobe/descriptor")
    @ResponseBody
    public String zprobeDescriptor() {
        return ok(zprobeService.descriptor());
    }

    /** 统一底层探测（独立入口）：{"ip":"127.0.0.1","port":3306}，返回探测过程 trace。 */
    @RequestMapping("/zprobe/probe")
    @ResponseBody
    public String zprobeProbe(@RequestBody Map<String, Object> req) {
        try {
            Map<String, Object> r = req == null ? new LinkedHashMap<String, Object>() : req;
            String host = str(r.get("ip"));
            if (blank(host)) host = str(r.get("host"));
            int port = num(r.get("port"));
            if (port <= 0) port = 80;
            String preferred = str(r.get("preferred"));
            return ok(zprobeService.probe(host, port, preferred));
        } catch (Exception e) {
            return fail(e);
        }
    }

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
     * 智能探测：{"type":"WEB","interactive":true,"target":{host,port,homeUrl,loginUrl,username,password,...}}
     * <p>先做只读指纹探测（大类 → 小类 → 系统三层分类 + 默认型号提示）；
     * 当 interactive=true（前端「是否交互」默认勾选）且为 WEB 时，把弹窗已填字段交给
     * 交互探测服务：真实访问首页、做页面分析提取登录接口、有账号密码则登录尝试验证授权方式，
     * 并把探测过程、可信度、来源（config/probe/catalog）、失败缺项一并返回。</p>
     */
    @RequestMapping("/detect")
    @ResponseBody
    @SuppressWarnings("unchecked")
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
            final String finalHint = hintType;

            // ===== 只跑一次 zprobe 底层探测：分类与交互式诊断都从这一份结果综合而来 =====
            // WEB 走 HTTP 快路径，其它大类按大类收窄探针；不再单独跑 MUCP 指纹探测和交互式探测。
            boolean interactive = !Boolean.FALSE.equals(req.get("interactive"));
            boolean web = MucpConnectorService.WEB.equalsIgnoreCase(finalHint);
            String preferred = ZprobeUnifiedService.preferredOf(finalHint, str(t.get("system")));
            Map<String, Object> zprobe = zprobeService.probe(host, port, preferred);

            // detect 复用这次 zprobe 结果做分类（大类→小类→系统），内部不再发第二轮探测
            Map<String, Object> result = connectorService.detect(host, port, finalHint, zprobe);

            if (interactive && web) {
                try {
                    // 用已保存连接器补全明文凭证（列表脱敏不含密码）
                    Map<String, Object> resolved = localConnectorStore.resolveTarget(finalHint, t);
                    com.omni.business.assistance.transfer.model.WebConnector c =
                            toWebConnector(resolved, host, port);
                    String catalogAuth = str(result.get("authType"));
                    // 首选浏览器渲染交互分析（页面分析能力）：真实渲染 + JS + iframe + 捕获接口，
                    // 从接口证据推断首页/登录/认证并回填；浏览器不可用时降级回 zprobe 静态综合。
                    Map<String, Object> inter = null;
                    boolean browserWanted = !Boolean.FALSE.equals(req.get("browser"))
                            && com.omni.common.util.PlaywrightStealthUtil.ensureAvailable();
                    if (browserWanted) {
                        try {
                            inter = interactiveDetectService.fromBrowserAnalysis(c);
                        } catch (Exception be) {
                            // 浏览器交互分析失败：降级到 zprobe 静态综合，保证探测仍有结论
                            inter = null;
                        }
                    }
                    if (inter == null) {
                        inter = interactiveDetectService.fromZprobe(zprobe, c, catalogAuth, true);
                    }
                    result.put("interactive", inter);
                } catch (Exception ie) {
                    Map<String, Object> failed = new LinkedHashMap<String, Object>();
                    failed.put("enabled", true);
                    failed.put("summary", "交互式诊断综合失败：" + brief(ie));
                    failed.put("steps", new ArrayList<Map<String, Object>>());
                    failed.put("findings", new LinkedHashMap<String, Object>());
                    failed.put("loginAttempt", new LinkedHashMap<String, Object>());
                    failed.put("confidence", 0);
                    failed.put("missing", java.util.Arrays.asList("诊断异常：" + brief(ie)));
                    result.put("interactive", failed);
                }
            } else {
                result.put("interactive", interactiveDetectService.fromZprobe(zprobe, null, null, false));
            }
            return ok(result);
        } catch (Exception e) {
            return fail(e);
        }
    }

    /** 交互探测用的 WebConnector：只映射探测+登录所需字段，不建 MUCP 端点。 */
    private com.omni.business.assistance.transfer.model.WebConnector toWebConnector(
            Map<String, Object> t, String host, int port) {
        com.omni.business.assistance.transfer.model.WebConnector c =
                new com.omni.business.assistance.transfer.model.WebConnector();
        c.ip = blank(str(t.get("ip"))) ? host : str(t.get("ip"));
        c.port = portObj(t.get("port"), port);
        c.address = str(t.get("address"));
        c.homeUrl = str(t.get("homeUrl"));
        c.loginUrl = str(t.get("loginUrl"));
        c.loginUsername = str(t.get("username"));
        c.loginPassword = str(t.get("password"));
        c.key = str(t.get("key"));
        c.keyName = str(t.get("keyName"));
        c.keyPrefix = str(t.get("keyPrefix"));
        c.tokenField = blank(str(t.get("tokenField"))) ? "token" : str(t.get("tokenField"));
        c.authStrategy = str(t.get("authStrategy"));
        c.usernameField = str(t.get("usernameField"));
        c.passwordField = str(t.get("passwordField"));
        return c;
    }

    private static int portObj(Object v, int def) {
        if (v == null) return def;
        int n = num(v);
        return n > 0 ? n : def;
    }

    private static String brief(Exception e) {
        String m = e.getMessage();
        return m == null || m.trim().isEmpty() ? e.getClass().getSimpleName() : m;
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

    // ===== CAS 单点登录（v2 认证状态机）=====

    /** CAS 场景元数据：协议、六步说明、扩展点、所需字段。 */
    @RequestMapping("/cas/describe")
    @ResponseBody
    public String casDescribe() {
        return ok(casService.describe());
    }

    /**
     * 真实 CAS 登录：{"casLoginUrl":"...","casValidateUrl":"...","serviceUrl":"...",
     * "username":"...","password":"...","captchaField":"captcha"}。
     * 走 JdkCasHttp + Cas20TicketValidator 六步握手，返回逐步 trace。
     */
    @RequestMapping("/cas/verify")
    @ResponseBody
    public String casVerify(@RequestBody Map<String, Object> req) {
        try {
            return ok(casService.verify(req == null ? new LinkedHashMap<String, Object>() : req));
        } catch (Exception e) {
            return fail(e);
        }
    }

    /** 内置内存假 CAS 演示：无需外部 CAS Server 即可验证六步状态机。 */
    @RequestMapping("/cas/demo")
    @ResponseBody
    public String casDemo(@RequestBody Map<String, Object> req) {
        try {
            Map<String, Object> r = req == null ? new LinkedHashMap<String, Object>() : req;
            String user = str(r.get("username"));
            String pass = str(r.get("password"));
            boolean captcha = Boolean.TRUE.equals(r.get("captcha"));
            return ok(casService.demo(user, pass, captcha));
        } catch (Exception e) {
            return fail(e);
        }
    }

    @RequestMapping("/test")
    @ResponseBody
    @SuppressWarnings("unchecked")
    public String test(@RequestBody Map<String, Object> req) {
        try {
            String type = type(req);
            Object raw = req == null ? null : req.get("target");
            Map<String, Object> t = raw instanceof Map ? (Map<String, Object>) raw : new LinkedHashMap<String, Object>();

            // CAS 授权：WEB 连接器选 CAS 策略时，走 v2 认证状态机的六步握手，
            // 不走普通表单交互探测（CAS 需要 serviceValidate 校验 ticket，非简单登录请求）。
            String strat = str(t.get("authStrategy"));
            if (MucpConnectorService.WEB.equalsIgnoreCase(type) && "cas".equalsIgnoreCase(strat)) {
                Map<String, Object> casReq = new LinkedHashMap<String, Object>(t);
                // demo 模式：casLoginUrl 填 demo 或留空且标记 demoMode
                if (Boolean.TRUE.equals(req.get("demoMode"))
                        || "demo".equalsIgnoreCase(str(casReq.get("casLoginUrl")))) {
                    Map<String, Object> d = casService.demo(
                            str(t.get("username")), str(t.get("password")),
                            Boolean.TRUE.equals(req.get("captcha")));
                    d.put("type", type);
                    d.put("mode", "demo");
                    return ok(d);
                }
                Map<String, Object> v = casService.verify(casReq);
                v.put("type", type);
                v.put("mode", "real");
                return ok(v);
            }

            // WEB 连接测试：先做真实交互探测（真实登录接口 + 真实登录 + 真实接口验证），
            // 杜绝「MUCP 握手成功但没验证登录态」的假成功。
            Map<String, Object> authVerify = null;
            Map<String, Object> webResolved = null;
            com.omni.business.assistance.transfer.model.WebConnector webC = null;
            String webHost = "";
            int webPort = 0;
            boolean hasCredentials = !blank(str(t.get("username")))
                    && (!blank(str(t.get("password"))) || !blank(str(t.get("key"))));
            boolean interactive = !Boolean.FALSE.equals(req == null ? null : req.get("interactive"));
            boolean webRealLoginOk = false;
            if (MucpConnectorService.WEB.equalsIgnoreCase(type) && interactive && hasCredentials) {
                webResolved = localConnectorStore.resolveTarget(type, t);
                webHost = str(t.get("ip"));
                if (blank(webHost)) webHost = str(t.get("host"));
                if (blank(webHost)) webHost = str(webResolved.get("ip"));
                webPort = portObj(t.get("port"), num(webResolved.get("port")));
                webC = toWebConnector(webResolved, webHost, webPort);
                Map<String, Object> probe = connectorService.detect(webHost, webPort, type);
                Map<String, Object> inter = interactiveDetectService.detect(webC, str(probe.get("authType")), true);
                Map<String, Object> la = inter.get("loginAttempt") instanceof Map
                        ? (Map<String, Object>) inter.get("loginAttempt") : new LinkedHashMap<String, Object>();
                authVerify = new LinkedHashMap<String, Object>();
                authVerify.put("loginUrl", str(la.get("url")));
                authVerify.put("loginUrlSource", str(la.get("urlSource")));
                authVerify.put("loginUrlNote", str(la.get("urlNote")));
                authVerify.put("loginUrlExtractFrom", str(la.get("extractFrom")));
                authVerify.put("authMode", str(la.get("authMode")));
                authVerify.put("result", str(la.get("result")));
                authVerify.put("detail", str(la.get("detail")));
                authVerify.put("businessChecked", Boolean.TRUE.equals(la.get("businessChecked")));
                authVerify.put("cookies", la.get("cookies"));
                authVerify.put("hasToken", Boolean.TRUE.equals(la.get("hasToken")));
                authVerify.put("verifyAttempted", Boolean.TRUE.equals(la.get("verifyAttempted")));
                authVerify.put("verifyUrl", str(la.get("verifyUrl")));
                authVerify.put("verifyStatus", la.get("verifyStatus"));
                authVerify.put("verifyPassed", Boolean.TRUE.equals(la.get("verifyPassed")));
                authVerify.put("verifyDetail", str(la.get("verifyDetail")));
                authVerify.put("summary", str(inter.get("summary")));
                authVerify.put("findings", inter.get("findings"));
                authVerify.put("missing", inter.get("missing"));
                webRealLoginOk = "success".equals(str(la.get("result")))
                        && (!Boolean.TRUE.equals(la.get("verifyAttempted"))
                            || Boolean.TRUE.equals(la.get("verifyPassed")));
                // 真实登录明确失败/不可信 → 直接判定失败，不给「连接成功」的假象
                if (!webRealLoginOk) {
                    Map<String, Object> view = new LinkedHashMap<String, Object>();
                    view.put("type", type);
                    view.put("verified", false);
                    view.put("endpoint", blank(webC.homeUrl) ? (webHost + ":" + webPort) : webC.homeUrl);
                    view.put("authVerify", authVerify);
                    view.put("error", "真实登录验证未通过：" + str(la.get("detail")));
                    return ok(view);
                }
                // 用真实登录推断的授权方式修正 WebConnector，让 MUCP 握手用匹配的策略，
                // 避免「探测用 JSON 登录成功、握手却用 form 策略发表单导致 500」的错配。
                String realMode = str(la.get("authMode"));
                String mapped = "cookie".equals(realMode) ? "form-cookie"
                        : ("token".equals(realMode) ? "token-header"
                        : ("both".equals(realMode) ? "token-header" : ""));
                if (!blank(mapped)) webC.authStrategy = mapped;
                // 登录接口以探测为准：把真实探测出的登录地址回填给握手，避免沿用填写的错误地址
                String probedLoginUrl = str(la.get("url"));
                if (!blank(probedLoginUrl)) webC.loginUrl = probedLoginUrl;
            }

            // MUCP 建连 + 能力验证。WEB 且已真实登录成功时，握手作为 best-effort：
            // 握手失败不否定「真实登录 + 真实接口验证」的结论，只作为附加信息返回。
            Map<String, Object> view;
            try {
                EndpointSpec spec = webC != null ? connectorService.webEndpoint(webC) : spec(req);
                view = connectorService.test(spec, type);
            } catch (Exception handshakeEx) {
                if (!webRealLoginOk) throw handshakeEx;
                view = new LinkedHashMap<String, Object>();
                view.put("type", type);
                view.put("endpoint", blank(webC.homeUrl) ? (webHost + ":" + webPort) : webC.homeUrl);
                view.put("mucpHandshake", "失败：" + brief(handshakeEx));
            }
            if (authVerify != null) {
                view.put("authVerify", authVerify);
                view.put("verified", webRealLoginOk && view.get("verified") != Boolean.FALSE);
            }
            return ok(view);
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
        return com.omni.framework.ext.mucp.util.JsonUtil.write(v);
    }

    private static String str(Object v) { return v == null ? null : String.valueOf(v); }
    private static int num(Object v) {
        if (v instanceof Number) return ((Number) v).intValue();
        try { return Integer.parseInt(String.valueOf(v)); } catch (Exception e) { return 0; }
    }
    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }
}
