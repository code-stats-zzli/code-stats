package com.omni.business.assistance.mucp.service;

import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.business.assistance.sys.model.SshConnection;
import com.omni.common.datasource.model.DataSourceConfig;
import com.omni.framework.mucp.error.MucpException;
import com.omni.framework.mucp.url.MucpUrl;
import com.omni.framework.mucp.spec.EndpointSpec;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.ArrayList;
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
        if (!isBlank(c.keyName)) builder.param("authHeader", c.keyName);
        if (!isBlank(c.keyPrefix)) builder.param("authPrefix", c.keyPrefix);
        if (!isBlank(c.tokenField)) builder.param("tokenField", c.tokenField);
        for (TransferConfig.Param h : c.headers == null ? Collections.<TransferConfig.Param>emptyList() : c.headers) {
            if (h != null && h.enabled && !isBlank(h.name)) builder.param("header." + h.name.trim(), nullToEmpty(h.value));
        }
        String user = nullToEmpty(c.loginUsername);
        String secret = c.plainLoginPassword();
        if (!user.isEmpty() && !secret.isEmpty()) {
            builder.credential(registerCredential("WEB", hp.host, hp.port, c.id, user, secret))
                    .auth("form-cookie");
        } else if (!isBlank(c.key)) {
            builder.credential(registerCredential("WEB", hp.host, hp.port, c.id,
                    nullToEmpty(c.keyName), c.key)).auth("api-key");
        } else {
            builder.auth("none");
        }
        return EndpointSpec.of("web-" + shortId(c.id), builder.create(), null);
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

    /** 只读探测：不建连、不认证，回答"这个端点背后是什么系统"。 */
    public Map<String, Object> probe(EndpointSpec spec) throws MucpException {
        return mucpService.probe(spec);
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
            return com.omni.framework.crypto.CryptoKeyStore.sm4Decrypt(v);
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
}
