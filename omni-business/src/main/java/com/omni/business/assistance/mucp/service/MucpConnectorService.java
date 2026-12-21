package com.omni.business.assistance.mucp.service;

import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.business.assistance.sys.model.SshConnection;
import com.omni.common.datasource.model.DataSourceConfig;
import com.omni.framework.ext.mucp.error.MucpException;
import com.omni.framework.ext.mucp.url.MucpUrl;
import com.omni.framework.ext.mucp.spec.EndpointSpec;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 业务层统一连接器服务：把四类业务连接器收敛到 MUCP 一条链路上。
 *
 * <p>四类业务连接器（WEB / DATABASE / SSH / MAIL）过去各有一套直连实现，
 * 网站分析与连接测试各自重复实现探测和认证。本服务做一件事：把它们统一翻译成
 * MUCP 的 {@link EndpointSpec}，由 MUCP 负责探测、建连、授权与会话托管。</p>
 *
 * <pre>
 *   WebConnector / DataSourceConfig / SshConnection / ServiceConnectorRecord
 *                    │ toEndpoint()（业务配置 → MUCP 意图，凭证换成引用）
 *                    ▼
 *              EndpointSpec
 *                    │ MucpService
 *                    ▼
 *        probe / connect / connectAndVerify / invoke / close
 * </pre>
 *
 * <p><b>凭证边界</b>：明文只在调用点瞬时存在，注册进 MUCP 内存保险库后拿到 vault 引用；
 * 端点 URL 里只有引用，日志、错误信封、返回的视图都不含明文。</p>
 *
 * <p><b>控制面 / 数据面分离</b>：本服务负责控制面（探测、建连、会话），能力调用
 * （fetchPage / query / exec / listMessages）由会话的 statement 走数据面；网站分析
 * 抓页面仍用原爬虫引擎，只是会话资料来自 MUCP Web 会话。</p>
 */
@Service
public class MucpConnectorService {

    private static final Logger LOG = LoggerFactory.getLogger(MucpConnectorService.class);

    public static final String WEB = "WEB";
    public static final String DATABASE = "DATABASE";
    public static final String SSH = "SSH";
    public static final String MAIL = "MAIL";

    /**
     * WEB 连接器 MUCP 默认支持的 5 种系统型号（内置选项）。
     * 顺序与前端目录一致；内置选项的配置展示后只读，仅「自定义」可编辑。
     */
    public static final List<String> WEB_DEFAULT_SYSTEMS = Collections.unmodifiableList(Arrays.asList(
            "generic-http", "github", "http-service", "token-header", "api-key"));

    /** connector id → 大类 type。 */
    private static final Map<String, String> CONNECTOR_TYPE = new LinkedHashMap<String, String>();
    /** 大类 type → 中文名。 */
    private static final Map<String, String> TYPE_NAME = new LinkedHashMap<String, String>();
    /** system key → 中文名。 */
    private static final Map<String, String> SYSTEM_NAME = new LinkedHashMap<String, String>();
    /** system key → 小类（场景）。 */
    private static final Map<String, String> SYSTEM_SCENE = new LinkedHashMap<String, String>();

    static {
        CONNECTOR_TYPE.put("web-connector", WEB);
        CONNECTOR_TYPE.put("database-connector", DATABASE);
        CONNECTOR_TYPE.put("ssh-connector", SSH);
        CONNECTOR_TYPE.put("mail-connector", MAIL);
        TYPE_NAME.put(WEB, "网站 / 接口");
        TYPE_NAME.put(DATABASE, "数据库");
        TYPE_NAME.put(SSH, "远程终端");
        TYPE_NAME.put(MAIL, "邮箱");
        SYSTEM_NAME.put("generic-http", "通用 HTTP 站点");
        SYSTEM_NAME.put("github", "GitHub");
        SYSTEM_NAME.put("http-service", "HTTP 服务");
        SYSTEM_NAME.put("token-header", "Bearer Token API");
        SYSTEM_NAME.put("api-key", "API Key 服务");
        SYSTEM_NAME.put("mysql", "MySQL");
        SYSTEM_NAME.put("postgresql", "PostgreSQL");
        SYSTEM_NAME.put("oracle", "Oracle");
        SYSTEM_NAME.put("linux", "Linux SSH");
        SYSTEM_NAME.put("mail-163", "163 邮箱 IMAP");
        SYSTEM_NAME.put("generic-imaps", "通用 IMAP");
        SYSTEM_SCENE.put("generic-http", "网站访问");
        SYSTEM_SCENE.put("github", "网站访问");
        SYSTEM_SCENE.put("http-service", "网站访问");
        SYSTEM_SCENE.put("token-header", "接口调用");
        SYSTEM_SCENE.put("api-key", "接口调用");
        SYSTEM_SCENE.put("mysql", "关系型数据库");
        SYSTEM_SCENE.put("postgresql", "关系型数据库");
        SYSTEM_SCENE.put("oracle", "关系型数据库");
        SYSTEM_SCENE.put("linux", "远程运维");
        SYSTEM_SCENE.put("mail-163", "邮件收取");
        SYSTEM_SCENE.put("generic-imaps", "邮件收取");
    }

    /** 各类型的验证能力：连上后跑一条只读能力，证明数据面真的可用。 */
    private static final Map<String, String> VERIFY_CAPABILITY = new LinkedHashMap<String, String>();
    private static final Map<String, Map<String, String>> VERIFY_PARAMS =
            new LinkedHashMap<String, Map<String, String>>();
    static {
        VERIFY_CAPABILITY.put(WEB, "fetchPage");
        VERIFY_CAPABILITY.put(DATABASE, "query");
        VERIFY_CAPABILITY.put(SSH, "exec");
        VERIFY_CAPABILITY.put(MAIL, "listMessages");
        VERIFY_PARAMS.put(WEB, Collections.<String, String>emptyMap());
        VERIFY_PARAMS.put(DATABASE, params("sql", "SELECT 1"));
        VERIFY_PARAMS.put(SSH, params("command", "echo mucp-ok"));
        VERIFY_PARAMS.put(MAIL, params("folder", "INBOX", "limit", "1"));
    }

    @Autowired
    private MucpService mucpService;

    @Autowired
    private ZprobeUnifiedService zprobeService;

    // ==================== 类型目录 ====================

    /** 四类连接器目录：前端据此渲染，不再各自写死能力清单。 */
    public List<Map<String, Object>> types() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        list.add(type(WEB, "web-connector", "Web 站点", "探测首页与登录页，建立带 Cookie/Token 的会话",
                "fetchPage", "listApi", "inspectParams"));
        list.add(type(DATABASE, "database-connector", "数据库", "识别协议与型号，建连后执行只读查询",
                "query", "listTables", "describe"));
        list.add(type(SSH, "ssh-connector", "SSH 主机", "端口指纹识别后建立会话，执行远程命令",
                "exec", "download"));
        list.add(type(MAIL, "mail-connector", "邮箱", "IMAP 探测后建立会话，读取邮件列表",
                "listMessages", "readMessage"));
        return list;
    }

    private static Map<String, Object> type(String type, String connector, String name,
                                            String desc, String... capabilities) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("type", type);
        m.put("connector", connector);
        m.put("name", name);
        m.put("desc", desc);
        List<String> caps = new ArrayList<String>();
        Collections.addAll(caps, capabilities);
        m.put("capabilities", caps);
        m.put("verifyCapability", VERIFY_CAPABILITY.get(type));
        return m;
    }

    // ==================== 业务配置 → MUCP 端点 ====================

    /**
     * Web 连接器 → MUCP 端点。
     *
     * <p>首页地址作为 homeUrl 控制字段，登录地址作为业务参数 loginUrl 交给 MUCP
     * 表单登录策略；账号密码注册成凭证引用，不进 URL。</p>
     */
    public EndpointSpec webEndpoint(WebConnector c) {
        return webEndpoint(c, null);
    }

    /** 前端目录选中的系统型号可覆盖默认型号；未选时沿用目录默认值。 */
    public EndpointSpec webEndpoint(WebConnector c, String systemKey) {
        if (c == null) throw new IllegalArgumentException("Web 连接器为空");
        String base = first(c.homeUrl, c.baseUrl());
        HostPort hp = hostPort(base, 80);
        MucpUrl.Builder builder = MucpUrl.builder(hp.host, hp.port, pathOf(base))
                .connector("web-connector")
                .system(first(systemKey, "generic-http"))
                .homeUrl(first(c.homeUrl, c.baseUrl()));
        String loginUrl = first(c.loginUrl, "");
        if (!loginUrl.isEmpty()) builder.param("loginUrl", c.fullUrl(loginUrl));

        // ===== 认证策略：由界面选择的 authStrategy 决定，不再按凭证硬编码 =====
        String strategy = normalizeAuthStrategy(c.authStrategy);
        String user = nullToEmpty(c.loginUsername);
        String secret = c.plainLoginPassword();
        String header = nullToEmpty(c.keyName);

        // 每个认证策略都在保险库注册凭证引用（明文不进 URL）。api-key 用 key 本身，
        // 其余需要账号密码的策略用 user/secret；none 不注册。
        String credRef = null;
        if ("api-key".equals(strategy)) {
            credRef = registerCredential("WEB", hp.host, hp.port, c.id,
                    nullToEmpty(header), isBlank(c.key) ? "" : c.key);
        } else if ("none".equals(strategy)) {
            // WEB 会话构建链路要求凭证引用有效（hasSecret）；NoAuth 策略实际不会使用它发请求，
            // 注册一个占位 secret 仅为满足链路校验，不涉及任何真实认证。
            credRef = registerCredential("WEB", hp.host, hp.port, c.id, "anonymous", "anonymous");
        } else {
            credRef = registerCredential("WEB", hp.host, hp.port, c.id, user, secret);
        }
        if (credRef != null) builder.credential(credRef);

        // 策略 id 用「连接器短 id + 策略」保证多连接器互不覆盖；按界面参数构建策略实例并注册。
        // none 用内置单例（id 固定为 none，不接受自定义 id），直接引用即可。
        if ("none".equals(strategy)) {
            builder.auth("none");
        } else {
            String runtimeId = "web-" + shortId(c.id) + "-" + strategy;
            try {
                mucpService.registerAuthStrategy(runtimeId, buildAuthStrategy(runtimeId, strategy,
                        c, header, loginUrl, hp, credRef != null));
                builder.auth(runtimeId);
            } catch (RuntimeException e) {
                // 策略实例构建失败：回退到内置策略 id，保证连接不中断
                LOG.warn("构建 WEB 授权策略实例失败，回退内置策略 id={} err={}", strategy, e.getMessage());
                builder.auth(strategy);
            }
        }
        return EndpointSpec.of("web-" + shortId(c.id), builder.create(), null);
    }

    /** 把界面选择归一到 7 种内置策略 id；空值按凭证推断（兼容历史数据）。 */
    private static String normalizeAuthStrategy(String raw) {
        String s = raw == null ? "" : raw.trim().toLowerCase();
        if (s.isEmpty()) return "form-cookie"; // 历史默认：有账号密码即表单登录
        if ("form-cookie".equals(s) || "form-login".equals(s)) return "form-cookie";
        if ("token-header".equals(s) || "token-exchange".equals(s)) return "token-header";
        if ("basic".equals(s) || "api-key".equals(s) || "password".equals(s)
                || "imap-password".equals(s) || "none".equals(s)) return s;
        return "form-cookie";
    }

    /**
     * 按界面填写的参数构建 MUCP 策略实例（构建期参数来自 FormLoginOptions/头名配置）。
     * 策略参数注入到运行时注册表（最高优先级），由此端点独占，不影响其他连接器。
     */
    private com.omni.framework.ext.mucp.auth.AuthStrategy buildAuthStrategy(
            String id, String strategy, WebConnector c, String header,
            String loginUrl, HostPort hp, boolean hasCredential) {
        if ("none".equals(strategy)) return com.omni.framework.ext.mucp.auth.NoAuth.INSTANCE;
        if ("basic".equals(strategy)) {
            return new com.omni.framework.ext.mucp.auth.support.BasicStrategy(id,
                    isBlank(header) ? null : header);
        }
        if ("api-key".equals(strategy)) {
            return new com.omni.framework.ext.mucp.auth.support.ApiKeyStrategy(id,
                    isBlank(header) ? null : header);
        }
        if ("password".equals(strategy) || "imap-password".equals(strategy)) {
            return new com.omni.framework.ext.mucp.auth.support.PasswordStrategy(id);
        }
        // form-cookie / token-header：表单登录参数由 FormLoginOptions 提供
        com.omni.framework.ext.mucp.auth.support.FormLoginOptions opts =
                com.omni.framework.ext.mucp.auth.support.FormLoginOptions.defaults()
                        .loginPath(isBlank(loginUrl) ? null : loginUrl)
                        .usernameField(isBlank(c.usernameField) ? "username" : c.usernameField)
                        .passwordField(isBlank(c.passwordField) ? "password" : c.passwordField)
                        .headerName(isBlank(header) ? null : header);
        if (!isBlank(c.tokenField)) opts.field("tokenField", c.tokenField.trim());
        if ("token-header".equals(strategy)) {
            return new com.omni.framework.ext.mucp.auth.support.TokenExchangeStrategy(id, opts);
        }
        return new com.omni.framework.ext.mucp.auth.support.FormLoginStrategy(id, opts);
    }

    /** 数据源配置 → MUCP 端点：库名进 path，账号密码换成凭证引用。 */
    public EndpointSpec databaseEndpoint(DataSourceConfig c) {
        if (c == null) throw new IllegalArgumentException("数据源配置为空");
        String type = normalizeDbType(c.getDbType(), c.getHost());
        int port = c.getPort() == null || c.getPort() <= 0 ? defaultPort(type) : c.getPort();
        MucpUrl.Builder builder = MucpUrl.builder(nullToEmpty(c.getHost()), port, nullToEmpty(c.getDatabaseName()))
                .connector("database-connector").system(type).version(c.getVersion());
        // 原始 JDBC URL 作为业务参数透传，保留 URL 上的驱动参数（时区、SSL 等）
        if (!isBlank(c.getConnectionProperties())) builder.param("jdbcProperties", c.getConnectionProperties());
        String secret = decrypt(c.getPassword());
        if (!isBlank(c.getUsername()) && !secret.isEmpty()) {
            builder.credential(registerCredential(DATABASE, c.getHost(), port, c.getId(),
                    c.getUsername(), secret));
        }
        return EndpointSpec.of("db-" + shortId(c.getId()), builder.create(), null);
    }

    /**
     * 表单里直接填的 JDBC URL → MUCP 端点（连接测试的临时连接走这条）。
     */
    public EndpointSpec databaseEndpoint(String jdbcUrl, String dbType, String username,
                                         String password, String version) {
        MucpUrl parsed;
        try {
            parsed = MucpUrl.parse(jdbcUrl);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("连接串格式非法: " + jdbcUrl, e);
        }
        String type = normalizeDbType(dbType, parsed.getHost());
        int port = parsed.getPort() == null ? defaultPort(type) : parsed.getPort();
        MucpUrl.Builder builder = MucpUrl.builder(parsed.getHost(), port, parsed.getPath())
                .connector("database-connector").system(type).version(version);
        // 原始串的查询参数（useSSL、serverTimezone 等）原样带过去
        for (Map.Entry<String, String> e : parsed.getParams().entrySet()) {
            if (!isControlKey(e.getKey())) builder.param(e.getKey(), e.getValue());
        }
        String secret = decrypt(password);
        if (!isBlank(username) && !secret.isEmpty()) {
            builder.credential(registerCredential(DATABASE, parsed.getHost(), port, jdbcUrl, username, secret));
        }
        return EndpointSpec.of("db-adhoc", builder.create(), null);
    }

    /** SSH 连接 → MUCP 端点。 */
    public EndpointSpec sshEndpoint(SshConnection c) {
        if (c == null) throw new IllegalArgumentException("SSH 连接为空");
        int port = c.getPort() <= 0 ? 22 : c.getPort();
        MucpUrl.Builder builder = MucpUrl.builder(nullToEmpty(c.getHost()), port, null)
                .connector("ssh-connector").system("linux");
        String secret = nullToEmpty(c.getPassword());
        if (!isBlank(c.getUsername()) && !secret.isEmpty()) {
            builder.credential(registerCredential(SSH, c.getHost(), port, c.getId(), c.getUsername(), secret));
        }
        return EndpointSpec.of("ssh-" + shortId(c.getId()), builder.create(), null);
    }

    /** 表单里直接填的主机 + 端口 → SSH 端点。 */
    public EndpointSpec sshEndpoint(String host, int port, String username, String password) {
        return sshEndpoint(host, port, username, password, null);
    }

    /** 支持从连接器目录传入系统型号（默认 linux）。 */
    public EndpointSpec sshEndpoint(String host, int port, String username, String password,
                                    String systemKey) {
        int p = port <= 0 ? 22 : port;
        MucpUrl.Builder builder = MucpUrl.builder(nullToEmpty(host), p, null)
                .connector("ssh-connector").system(first(systemKey, "linux"));
        if (!isBlank(username)) {
            builder.credential(registerCredential(SSH, host, p, host + ":" + p, username, nullToEmpty(password)));
        }
        return EndpointSpec.of("ssh-adhoc", builder.create(), null);
    }

    /** 邮箱记录 → MUCP 端点（IMAPS）。 */
    public EndpointSpec mailEndpoint(String host, int port, String username, String password, String id) {
        return mailEndpoint(host, port, username, password, id, null);
    }

    /** 支持从连接器目录传入系统型号（默认 generic-imaps，163 可传 mail-163）。 */
    public EndpointSpec mailEndpoint(String host, int port, String username, String password,
                                     String id, String systemKey) {
        int p = port <= 0 ? 993 : port;
        MucpUrl.Builder builder = MucpUrl.builder(nullToEmpty(host), p, null)
                .connector("mail-connector").system(first(systemKey, "generic-imaps"));
        if (!isBlank(username)) {
            builder.credential(registerCredential(MAIL, host, p, id == null ? host : id,
                    username, nullToEmpty(password)));
        }
        return EndpointSpec.of("mail-" + shortId(id == null ? host : id), builder.create(), null);
    }

    // ==================== 控制面操作 ====================

    /** 只读探测：不建连、不认证，回答"这个端点背后是什么系统"。底层统一叠加最新 zprobe 探测流程。 */
    public Map<String, Object> probe(EndpointSpec spec) throws MucpException {
        Map<String, Object> result = mucpService.probe(spec);
        String endpoint = result.get("endpoint") == null
                ? (spec.host() + ":" + (spec.port() == null ? 80 : spec.port()))
                : String.valueOf(result.get("endpoint"));
        String preferred = ZprobeUnifiedService.preferredOf(spec.connectorId(), spec.systemKey());
        zprobeService.mergeInto(result, endpoint, preferred);
        return result;
    }

    /**
     * 智能探测：给 host + port，自由推断大类 / 小类 / 系统，并判断 WEB 是否命中默认 5 种型号。
     *
     * <p>与 probe 的区别：probe 依赖上层先选好 type/system 才能构造 URL；
     * detect 不预设任何型号，直接把 "host:port" 交给 MUCP 指纹引擎自由推断，
     * 再把 connector/system 翻译成「大类 → 小类 → 系统」三层，附带是否为内置默认型号的提示。
     * 整个链路只读，不改会话、不建连。</p>
     *
     * @param host     主机 / 域名
     * @param port     端口
     * @param hintType 调用方当前选择的大类（WEB/DATABASE/SSH/MAIL）作为软提示，可为空
     */
    public Map<String, Object> detect(String host, int port, String hintType) {
        return detect(host, port, hintType, null);
    }

    /**
     * 智能探测（单次 zprobe）：调用方可传入已跑好的 zprobe 结果，避免与其它探测重复发网络请求。
     * 分类信息（大类/小类/系统/协议/授权）直接由这一份 zprobe 结果综合而来，
     * 不再单独执行 MUCP 指纹探测。
     *
     * @param zprobeResult 已探测的 zprobe 结果（可空；为空时内部跑一次）
     */
    public Map<String, Object> detect(String host, int port, String hintType, Map<String, Object> zprobeResult) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        String h = host == null ? "" : host.trim();
        int p = port <= 0 ? 80 : port;
        result.put("endpoint", h + ":" + p);
        result.put("hintType", hintType == null ? "" : hintType.toUpperCase());

        // 唯一一次底层探测：优先复用调用方传入的 zprobe 结果，否则这里跑一次
        Map<String, Object> zprobe = zprobeResult;
        if (zprobe == null) {
            try {
                String preferred = hintType == null ? null : ZprobeUnifiedService.preferredOf(hintType, null);
                zprobe = zprobeService.probe(h, p, preferred);
            } catch (Exception e) {
                Map<String, Object> zerr = new LinkedHashMap<String, Object>();
                zerr.put("success", false);
                zerr.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                zerr.put("trace", new ArrayList<Map<String, Object>>());
                zprobe = zerr;
            }
        }
        result.put("zprobe", zprobe);

        // 分类不再额外跑 MUCP 指纹探测：直接从这一份 zprobe 结果综合
        Map<String, Object> probe = ZprobeUnifiedService.toProbeMap(zprobe);
        String err = Boolean.TRUE.equals(probe.get("recognized")) ? null : "zprobe 未识别明确服务类型";

        String connector = probe == null ? null : str(probe.get("connector"));
        boolean recognized = probe != null && Boolean.TRUE.equals(probe.get("recognized"));
        String system = probe == null ? null : str(recognized ? probe.get("verdictSystem") : probe.get("system"));
        if (isBlank(system) && probe != null) system = str(probe.get("system"));

        String type = CONNECTOR_TYPE.get(connector);
        if (isBlank(type) && !isBlank(hintType)) {
            // 指纹未命中时，退回调用方选择的大类，保证分类结果始终可展示
            String hint = hintType.trim().toUpperCase();
            if (WEB.equals(hint) || DATABASE.equals(hint) || SSH.equals(hint) || MAIL.equals(hint)) type = hint;
        }

        // WEB 指纹未给出型号时：按端口回退；自定义端口无匹配时一律用通用 HTTP 型号，
        // 保证探测结果始终带出完整的授权类型/协议/登录接口，不出现"什么都没有"的空结果。
        String evidence = probe == null ? null : str(probe.get("evidence"));
        if (WEB.equals(type) && isBlank(system)) {
            String byPort = webSystemByPort(p);
            if (isBlank(byPort)) byPort = "generic-http"; // 自定义端口兜底
            system = byPort;
            connector = "web-connector";
            evidence = (isBlank(evidence) ? "" : evidence + " | ") +
                    (webSystemByPort(p).isEmpty()
                            ? "自定义端口 " + p + "，按通用 HTTP 型号展示 MUCP 默认配置"
                            : "端口 " + p + " 推断为内置型号 " + byPort);
        }

        // 目录画像：从 MUCP 目录取该型号的授权类型 / 协议 / 登录接口 / 默认端口，
        // 与指纹探测结果合并后一起返回，保证界面展示的字段与 MUCP 目录一致。
        Map<String, Object> profile = null;
        if (!isBlank(connector) && !isBlank(system)) {
            try {
                profile = mucpService.systemProfile(connector, system);
            } catch (RuntimeException ignore) {
                profile = null;
            }
        }
        if (profile == null) profile = Collections.emptyMap();
        String authType = str(profile.get("auth"));
        String profileProtocol = str(profile.get("protocol"));
        String profileHost = str(profile.get("host"));
        Object portsObj = profile.get("ports");
        String portList = joinPorts(portsObj);
        // 探测协议优先；指纹没给时用目录协议补足，确保"协议"字段不为空
        String protocol = probe == null ? "" : str(probe.get("protocol"));
        if (isBlank(protocol)) protocol = profileProtocol;
        // 登录接口：WEB 用 homeUrl / 探测端点拼出可访问地址；其它大类给目录默认主机:端口
        String loginUrl = "";
        if (WEB.equals(type)) {
            String base = probe == null ? null : str(probe.get("endpoint"));
            if (isBlank(base)) base = h + ":" + p;
            loginUrl = "http://" + base + "/";
        } else if (!isBlank(profileHost)) {
            loginUrl = profileHost + (portList.isEmpty() ? "" : ":" + portList.split(",")[0]);
        }
        String probeId = probe == null ? "" : str(probe.get("probeId"));

        boolean webDefault = WEB.equals(type) && WEB_DEFAULT_SYSTEMS.contains(system);
        String scene = SYSTEM_SCENE.get(system);
        if (isBlank(scene)) scene = type == null ? "未知类型" : ("其它" + (TYPE_NAME.get(type) == null ? type : TYPE_NAME.get(type)));

        // 三层分类：大类 → 小类 → 系统
        Map<String, Object> category = new LinkedHashMap<String, Object>();
        category.put("type", type == null ? "" : type);
        category.put("name", type == null ? "未识别" : nullToEmpty(TYPE_NAME.get(type)));
        category.put("connector", connector == null ? "" : connector);

        Map<String, Object> systemView = new LinkedHashMap<String, Object>();
        systemView.put("key", system == null ? "" : system);
        systemView.put("name", nullToEmpty(SYSTEM_NAME.get(system)));
        systemView.put("builtinDefault", webDefault);

        result.put("recognized", recognized);
        result.put("category", category);
        result.put("scene", scene);
        result.put("system", systemView);
        result.put("protocol", protocol);
        result.put("confidence", probe == null ? 0 : probe.get("confidence"));
        result.put("evidence", evidence == null ? "" : evidence);
        result.put("sources", probe == null ? Collections.emptyMap() : probe.get("sources"));
        // 与 MUCP 探测信息保持一致并完整展示：探测器 / 授权类型 / 登录接口 / 默认端口 / 目录主机
        result.put("probeId", probeId);
        result.put("authType", authType);
        result.put("loginUrl", loginUrl);
        result.put("ports", portList);
        result.put("catalogHost", profileHost);
        result.put("isWebDefault", webDefault);
        result.put("webDefaultSystems", new ArrayList<String>(WEB_DEFAULT_SYSTEMS));

        // 人类可读提示：WEB 命中默认 5 种 / 未命中建议自定义 / 其它大类 / 未识别
        String hint;
        if (!recognized && isBlank(type)) {
            hint = "未能识别该端点的系统类型：" + (err == null ? "指纹无匹配" : err) + "。建议选择「自定义」手动填写参数。";
        } else if (WEB.equals(type) && webDefault) {
            hint = "识别为 WEB 大类 · " + nullToEmpty(scene) + " · " + nullToEmpty(SYSTEM_NAME.get(system)) +
                    "，命中 MUCP 默认 5 种型号之一，已按内置配置预填，全部字段均可编辑。";
        } else if (WEB.equals(type)) {
            hint = "识别为 WEB 大类，但型号「" + (system == null ? "-" : system) +
                    "」不在 MUCP 默认 5 种之内，请选择「自定义 WEB」手动填写参数。";
        } else {
            hint = "识别为 " + nullToEmpty(TYPE_NAME.get(type)) + " 大类 · " + nullToEmpty(scene) +
                    " · " + (isBlank(SYSTEM_NAME.get(system)) ? (system == null ? "-" : system) : SYSTEM_NAME.get(system)) +
                    "。可到左侧目录选择对应型号。";
        }
        result.put("hint", hint);
        result.put("suggestType", type == null ? "" : type);
        result.put("suggestSystem", system == null ? "" : system);

        // zprobe 结果已在方法开头探测并写入 result，这里不再重复探测（保证 /detect 只走一遍底层管线）。
        return result;
    }

    /** 建连 + 能力验证：连接测试走这条。 */
    public Map<String, Object> test(EndpointSpec spec, String type) throws MucpException {
        String capability = VERIFY_CAPABILITY.get(type);
        Map<String, String> params = VERIFY_PARAMS.get(type);
        Map<String, Object> view = mucpService.connectAndVerify(spec, capability, params);
        view.put("type", type);
        return view;
    }

    /** 建连并托管会话：网站分析抓页面走这条。 */
    public Map<String, Object> connect(EndpointSpec spec) throws MucpException {
        return mucpService.connect(spec);
    }

    /** 数据面能力调用。 */
    public Map<String, Object> invoke(String sessionId, String capability, Map<String, String> params)
            throws MucpException {
        return mucpService.invoke(sessionId, capability, params);
    }

    /** 关闭会话（幂等）。 */
    public boolean close(String sessionId) {
        if (sessionId == null || sessionId.trim().isEmpty()) return true;
        try {
            return mucpService.close(sessionId);
        } catch (RuntimeException e) {
            LOG.warn("关闭 MUCP 会话失败: {}", sessionId, e);
            return false;
        }
    }

    /**
     * 网站分析专用：把 Web 会话的 Cookie / Token 导出成爬虫可复用的会话资料。
     *
     * <p>只返回引用与认证方案，token 原文仅在进程内交给 {@code SessionState}，
     * 不进入任何对外响应。</p>
     */
    public Map<String, Object> webSession(String sessionId) throws MucpException {
        return mucpService.webSessionView(sessionId);
    }

    // ==================== 内部工具 ====================

    private String registerCredential(String type, String host, int port, String id,
                                      String username, String secret) {
        String base = (type + "-" + host + "-" + port + "-" + shortId(id))
                .replaceAll("[^A-Za-z0-9_.-]", "-");
        return mucpService.registerCredential(base, username, secret);
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static boolean isControlKey(String key) {
        return "connector".equals(key) || "system".equals(key) || "driver".equals(key)
                || "version".equals(key) || "credential".equals(key) || "auth".equals(key)
                || "homeUrl".equals(key);
    }

    private String normalizeDbType(String dbType, String url) {
        if (!isBlank(dbType)) {
            String t = dbType.trim().toLowerCase();
            if ("mariadb".equals(t) || "tidb".equals(t)) return "mysql";
            if ("pg".equals(t)) return "postgresql";
            return t;
        }
        if (url != null) {
            String u = url.toLowerCase();
            if (u.startsWith("jdbc:mysql")) return "mysql";
            if (u.startsWith("jdbc:oracle")) return "oracle";
            if (u.startsWith("jdbc:postgresql")) return "postgresql";
            if (u.startsWith("jdbc:sqlserver")) return "sqlserver";
        }
        return "mysql";
    }

    private static int defaultPort(String dbType) {
        if ("oracle".equals(dbType)) return 1521;
        if ("postgresql".equals(dbType)) return 5432;
        if ("sqlserver".equals(dbType)) return 1433;
        return 3306;
    }

    private static HostPort hostPort(String url, int defaultPort) {
        if (isBlank(url)) return new HostPort("localhost", defaultPort);
        try {
            URI u = URI.create(url);
            String host = u.getHost();
            int port = u.getPort() > 0 ? u.getPort()
                    : ("https".equalsIgnoreCase(u.getScheme()) ? 443 : defaultPort);
            return new HostPort(host == null || host.isEmpty() ? url : host, port);
        } catch (Exception e) {
            String authority = url.replaceAll("^https?://", "").split("/")[0];
            String[] parts = authority.split(":");
            int port = parts.length > 1 ? parseInt(parts[1], defaultPort) : defaultPort;
            return new HostPort(parts[0], port);
        }
    }

    /** 端点地址对：只在本服务内部做字符串拆分，不进 MUCP 领域模型。 */
    private static final class HostPort {
        final String host;
        final int port;
        HostPort(String host, int port) { this.host = host; this.port = port; }
    }

    private static String pathOf(String url) {
        if (isBlank(url)) return null;
        try {
            String p = URI.create(url).getPath();
            return p == null || p.isEmpty() ? null : p.replaceFirst("^/", "");
        } catch (Exception e) {
            return null;
        }
    }

    private static String decrypt(String v) {
        if (isBlank(v)) return "";
        try {
            return com.omni.framework.ext.crypto.CryptoKeyStore.sm4Decrypt(v);
        } catch (Exception e) {
            return v;
        }
    }

    private static String shortId(String id) {
        if (id == null || id.trim().isEmpty()) return "adhoc";
        String s = id.replaceAll("[^A-Za-z0-9]", "");
        return s.length() <= 12 ? s : s.substring(s.length() - 12);
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Exception e) { return def; }
    }

    private static boolean isBlank(String s) { return s == null || s.trim().isEmpty(); }
    private static String first(String a, String b) { return isBlank(a) ? b : a; }
    private static String nullToEmpty(String s) { return s == null ? "" : s; }
    private static String str(Object v) { return v == null ? "" : String.valueOf(v); }

    /** 目录默认端口列表（List/数组）→ 逗号分隔字符串，供前端展示。 */
    private static String joinPorts(Object ports) {
        if (ports == null) return "";
        StringBuilder sb = new StringBuilder();
        if (ports instanceof Iterable) {
            for (Object o : (Iterable<?>) ports) {
                if (o == null) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(o);
            }
        } else {
            String s = str(ports);
            if (s.startsWith("[") && s.endsWith("]")) s = s.substring(1, s.length() - 1);
            return s.trim();
        }
        return sb.toString();
    }

    /** WEB 端口 → MUCP 内置默认型号（与 mucp-default.yml web-connector 端口一致）。 */
    private static String webSystemByPort(int port) {
        if (port == 443 || port == 8443) return "generic-http";
        if (port == 80 || port == 8080 || port == 8000 || port == 8888 || port == 8008) return "generic-http";
        return "";
    }
}
