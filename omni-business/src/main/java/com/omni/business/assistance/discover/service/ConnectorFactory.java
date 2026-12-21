package com.omni.business.assistance.discover.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.discover.model.PortFinding;
import com.omni.business.assistance.discover.model.ServiceConnectorRecord;
import com.omni.business.assistance.sys.model.SshConnection;
import com.omni.business.assistance.sys.service.JschSshClient;
import com.omni.business.assistance.sys.service.SshConnectionService;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.business.assistance.transfer.service.WebConnectorService;
import com.omni.business.datasource.service.DataSourceConfigService;
import com.omni.common.datasource.model.DataSourceConfig;
import com.omni.framework.ext.crypto.CryptoKeyStore;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.common.util.JsonUtil;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;



/**
 * 把发现到的服务保存为连接器。
 *
 * <p>按类型分发，复用各自既有存储：</p>
 * <ul>
 *   <li>WEB → {@link WebConnectorService}（密码 SM4 加密后落盘）</li>
 *   <li>SSH → {@link SshConnectionService}（密码只进内存缓存，不落盘）</li>
 *   <li>DATABASE → {@link DataSourceConfigService}（服务内部已 SM4 加密）</li>
 *   <li>MAIL / FTP / SMB / RDP / MQ / CUSTOM → 通用记录，SM4 加密后存 discover/connectors.json</li>
 * </ul>
 * <p>新增类型只需在 {@link #types()} 与 {@link #save} 增加分支，存储结构不变。</p>
 */
@Service
public class ConnectorFactory {

    private static final Logger log = LoggerFactory.getLogger(ConnectorFactory.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private WebConnectorService webConnectorService;
    @Autowired
    private SshConnectionService sshConnectionService;
    @Autowired
    private DataSourceConfigService dataSourceConfigService;

    private final Path file = Paths.get("resources", "discover", "connectors.json");
    private List<ServiceConnectorRecord> records;

    // ==================== 类型目录 ====================

    public static List<Map<String, String>> types() {
        List<Map<String, String>> list = new ArrayList<>();
        add(list, "WEB", "Web 连接", "网页 / 接口，复用 Web 连接器");
        add(list, "SSH", "SSH 连接", "复用 SSH 连接器，密钥或密码");
        add(list, "DATABASE", "数据库连接", "MySQL / Oracle / PostgreSQL / SQL Server / MongoDB");
        add(list, "MAIL", "邮箱连接", "SMTP / IMAP / POP3，如 163、QQ 邮箱");
        add(list, "FTP", "FTP 连接", "文件传输服务");
        add(list, "SMB", "SMB 共享", "Windows 文件共享");
        add(list, "RDP", "远程桌面", "Windows RDP");
        add(list, "MQ", "消息队列", "Kafka / RabbitMQ");
        add(list, "CUSTOM", "自定义", "保存为通用记录");
        return list;
    }

    private static void add(List<Map<String, String>> list, String type, String name, String desc) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("name", name);
        m.put("desc", desc);
        list.add(m);
    }

    // ==================== 保存 ====================

    public Object save(PortFinding f, Map<String, Object> form) {
        if (f == null) throw new IllegalArgumentException("端口信息为空");
        Map<String, Object> m = form == null ? new LinkedHashMap<>() : form;

        String type = upper(str(m, "type", f.serviceType));
        String name = str(m, "name", defaultName(f));
        String username = str(m, "username", "");
        String password = str(m, "password", "");

        switch (type) {
            case "WEB":      return saveWeb(f, name, username, password, m);
            case "SSH":      return saveSsh(f, name, username, password, m);
            case "DATABASE": return saveDb(f, name, username, password, m);
            default:         return saveGeneric(f, type, name, username, password, m);
        }
    }

    // ==================== 测试 ====================

    /**
     * 真实测试一个待保存的连接器。
     * Web 首页匿名可达就直接成功；探测到登录入口才要求填凭据。
     * 失败时按类型回灌 needCredentials，让前端弹窗让用户补充信息后重试。
     */
    public Map<String, Object> test(PortFinding f, Map<String, Object> form) {
        Map<String, Object> r = new LinkedHashMap<>();
        Map<String, Object> m = form == null ? new LinkedHashMap<>() : form;
        String type = upper(str(m, "type", f.serviceType));
        String host = f.host;
        int port = f.port;
        String username = str(m, "username", "");
        String password = str(m, "password", "");
        String homeUrl = str(m, "homeUrl", str(m, "address", f.homeUrl));
        String loginUrl = str(m, "loginUrl", f.loginUrl);
        String database = str(m, "database", "");

        r.put("type", type);
        r.put("host", host);
        r.put("port", port);
        r.put("homeUrl", homeUrl);
        r.put("loginUrl", loginUrl);

        long t0 = System.currentTimeMillis();
        try {
            if ("WEB".equals(type)) {
                // 不做前置拦截：匿名可达就一次成功；只有认证失败才回灌凭据要求
                WebConnector c = new WebConnector();
                c.ip = host;
                c.port = port;
                c.homeUrl = homeUrl;
                c.address = pathOf(homeUrl);
                c.loginUrl = loginUrl;
                c.loginUsername = username;
                c.loginPassword = password;
                Map<String, Object> t = webConnectorService.test(c);
                boolean ok = Boolean.TRUE.equals(t.get("success"));
                r.put("success", ok);
                if (ok) {
                    Object msg = t.get("message");
                    r.put("message", "测试成功：" + (msg == null || String.valueOf(msg).isEmpty()
                            ? "首页可访问" : msg));
                    Object conn = t.get("connector");
                    if (conn instanceof Map && ((Map<?, ?>) conn).get("key") != null) {
                        r.put("tokenObtained", true);
                    }
                } else {
                    String err = String.valueOf(t.get("error"));
                    r.put("error", err);
                    if (err.contains("登录") || err.contains("401") || err.contains("403")
                            || err.contains("密码") || err.contains("key")) {
                        r.put("needCredentials", true);
                    }
                }
            } else if ("DATABASE".equals(type)) {
                if (username.isEmpty()) {
                    return needCred(r, "数据库连接需要填写用户名（密码可为空）");
                }
                DataSourceConfig c = new DataSourceConfig();
                c.setDbType(str(m, "dbType", guessDbType(port)));
                c.setHost(host);
                c.setPort(port);
                c.setDatabaseName(database);
                c.setUsername(username);
                c.setPassword(password);
                boolean ok = dataSourceConfigService.testConnection(c);
                r.put("success", ok);
                if (ok) {
                    r.put("message", "数据库连接成功");
                } else {
                    r.put("error", "数据库连接失败，请检查地址/端口/库名/账号密码");
                    r.put("needCredentials", true);
                }
            } else if ("SSH".equals(type)) {
                if (username.isEmpty()) return needCred(r, "SSH 连接需要填写用户名");
                SshConnection c = new SshConnection();
                c.setHost(host);
                c.setPort(port > 0 ? port : 22);
                c.setUsername(username);
                c.setPassword(password);
                c.setHasPassword(!password.isEmpty());
                try {
                    String os = JschSshClient.testConnection(c, 15);
                    r.put("success", true);
                    r.put("message", "SSH 连接成功：" + os);
                    r.put("osType", os);
                } catch (Exception e) {
                    r.put("success", false);
                    r.put("error", brief(e));
                    r.put("needCredentials", true);
                }
            } else {
                // 邮箱 / FTP / 其他：先做真实 TCP 连通性与首包探测
                try (Socket s = new Socket()) {
                    s.connect(new InetSocketAddress(host, port), 5000);
                    // TCP 三次握手成功即视为可达；banner 只是加分项，服务端不主动发不算失败
                    String banner = "";
                    try {
                        s.setSoTimeout(1200);
                        byte[] buf = new byte[256];
                        int n = s.getInputStream().read(buf);
                        if (n > 0) {
                            banner = new String(buf, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1).trim();
                        }
                    } catch (Exception ignored) {
                    }
                    r.put("success", true);
                    r.put("message", "TCP 端口可达" + (banner.isEmpty() ? "" : "：" + brief(banner, 120)));
                    if (!banner.isEmpty()) r.put("banner", brief(banner, 300));
                } catch (Exception e) {
                    r.put("success", false);
                    r.put("error", brief(e));
                }
            }
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", brief(e));
        }
        r.put("elapsedMs", System.currentTimeMillis() - t0);
        return r;
    }

    private static Map<String, Object> needCred(Map<String, Object> r, String msg) {
        r.put("success", false);
        r.put("needCredentials", true);
        r.put("error", msg);
        return r;
    }

    private Object saveWeb(PortFinding f, String name, String username, String password, Map<String, Object> m) {
        WebConnector c = new WebConnector();
        String id = str(m, "id", "");
        c.id = id;
        c.name = name;
        c.ip = f.host;
        c.port = f.port;
        String homeUrl = str(m, "homeUrl", str(m, "address", f.homeUrl));
        c.homeUrl = homeUrl;
        // address 存业务根路径，兼容既有 baseUrl()/fullUrl() 逻辑
        c.address = pathOf(homeUrl);
        c.loginUrl = str(m, "loginUrl", f.loginUrl);
        c.loginUsername = username;
        c.loginPassword = password;
        c.tokenField = str(m, "tokenField", c.tokenField);
        c.key = str(m, "key", "");
        // MUCP 授权策略 id（form-cookie / token-header / basic / api-key / password / none）
        c.authStrategy = str(m, "authStrategy", "");
        c.usernameField = str(m, "usernameField", "");
        c.passwordField = str(m, "passwordField", "");
        c.authMode = str(m, "authMode", c.authMode);
        // MUCP 系统型号存于 probeInfo（纯字符串 system key，非前端关键展示字段）
        String system = str(m, "system", "");
        if (!system.isEmpty()) c.probeInfo = system;
        // 修改时密码留空：保留原有凭据，避免被清空
        if (!id.isEmpty() && blank(password) && blank(c.key)) {
            WebConnector old = webConnectorService.get(id);
            if (old != null) {
                c.loginPassword = old.loginPassword;
                c.key = old.key;
            }
        }
        c.keyName = str(m, "keyName", c.keyName);
        c.keyPrefix = str(m, "keyPrefix", c.keyPrefix);
        c.lastTestMessage = "由资产发现保存（端口 " + f.port + "）";
        WebConnector saved = webConnectorService.save(c);
        log.info("资产发现保存 Web 连接器: {}:{} home={}", f.host, f.port, saved.homeUrl);
        Map<String, Object> v = ref("WEB", saved.id, saved.name, f.host, f.port);
        v.put("homeUrl", saved.homeUrl);
        v.put("loginUrl", saved.loginUrl);
        return v;
    }
    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private Object saveSsh(PortFinding f, String name, String username, String password, Map<String, Object> m) {
        SshConnection c = new SshConnection();
        c.setId(str(m, "id", ""));
        c.setName(name);
        c.setHost(f.host);
        c.setPort(f.port > 0 ? f.port : 22);
        c.setUsername(username);
        c.setPassword(password);
        c.setHasPassword(password != null && !password.isEmpty());
        // 优先用 MUCP 系统型号（linux/custom），无则用 osType / auto
        String system = str(m, "system", "");
        c.setOsType(system.isEmpty() ? str(m, "osType", "auto") : system);
        c.setRemark("由资产发现保存");
        SshConnection saved = sshConnectionService.save(c);
        log.info("资产发现保存 SSH 连接器: {}:{}", f.host, f.port);
        return ref("SSH", saved.getId(), saved.getName(), f.host, f.port);
    }

    private Object saveDb(PortFinding f, String name, String username, String password, Map<String, Object> m) {
        DataSourceConfig c = new DataSourceConfig();
        String id = str(m, "id", "");
        c.setId(id);
        c.setName(name);
        c.setDbType(str(m, "dbType", guessDbType(f.port)));
        c.setHost(f.host);
        c.setPort(f.port);
        c.setDatabaseName(str(m, "database", ""));
        c.setUsername(username);
        c.setPassword(password);
        // 修改时密码留空：沿用原密码，避免更新后无法连接
        if (!id.isEmpty() && blank(password)) {
            try {
                DataSourceConfig old = dataSourceConfigService.getById(id);
                if (old != null) c.setPassword(old.getPassword());
            } catch (Exception e) {
                log.warn("读取原数据库密码失败，将按空密码保存: {}", e.getMessage());
            }
        }
        c.setStatus(1);
        try {
            dataSourceConfigService.save(c);
        } catch (Exception e) {
            throw new IllegalStateException("保存数据库连接失败: " + e.getMessage(), e);
        }
        log.info("资产发现保存数据库连接: {}:{}/{}", f.host, f.port, c.getDbType());
        return ref("DATABASE", c.getId(), c.getName(), f.host, f.port);
    }

    private Object saveGeneric(PortFinding f, String type, String name,
                               String username, String password, Map<String, Object> m) {
        String id = str(m, "id", "");
        ServiceConnectorRecord r = new ServiceConnectorRecord();
        if (!id.isEmpty()) {
            synchronized (this) {
                loadRecords();
                for (ServiceConnectorRecord old : records) {
                    if (id.equals(old.id)) { r = old; break; }
                }
            }
        }
        r.name = name;
        r.type = type;
        r.host = f.host;
        r.port = f.port;
        r.serviceName = f.serviceName;
        r.username = username;
        if (password == null || password.isEmpty()) {
            // 修改且密码留空时保留原密文
            if (blank(r.passwordEnc)) r.passwordEnc = "";
        } else {
            r.passwordEnc = CryptoKeyStore.sm4Encrypt(password);
        }

        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("serviceName", f.serviceName);
        extra.put("product", f.product);
        extra.put("version", f.version);
        extra.put("banner", f.banner);
        extra.put("protocol", f.protocol);
        extra.put("note", str(m, "note", ""));
        extra.put("system", str(m, "system", ""));
        r.extra = JsonUtil.toJson(extra);

        synchronized (this) {
            loadRecords();
            if (!id.isEmpty()) {
                boolean replaced = false;
                for (int i = 0; i < records.size(); i++) {
                    if (id.equals(records.get(i).id)) { records.set(i, r); replaced = true; break; }
                }
                if (!replaced) records.add(r);
            } else {
                records.add(r);
            }
            persist();
        }
        log.info("资产发现保存通用连接器: type={} {}:{}", type, f.host, f.port);
        return view(r);
    }

    public synchronized List<Map<String, Object>> listGeneric() {
        loadRecords();
        List<Map<String, Object>> out = new ArrayList<>();
        for (ServiceConnectorRecord r : records) out.add(view(r));
        return out;
    }

    /** 取通用连接器（如 MAIL）的明文密码，供 MUCP 按 id 建连时注册凭证引用。 */
    public synchronized String plainPassword(String id) {
        if (id == null || id.trim().isEmpty()) return "";
        loadRecords();
        for (ServiceConnectorRecord r : records) {
            if (id.equals(r.id)) {
                if (blank(r.passwordEnc)) return "";
                try { return CryptoKeyStore.sm4Decrypt(r.passwordEnc); }
                catch (Exception e) { return ""; }
            }
        }
        return "";
    }

    /** 只回传引用信息，避免把含密码的原始对象序列化给前端 */
    private Map<String, Object> ref(String type, String id, String name, String host, int port) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", id);
        v.put("name", name);
        v.put("type", type);
        v.put("host", host);
        v.put("port", port);
        return v;
    }

    private Map<String, Object> view(ServiceConnectorRecord r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", r.id);
        v.put("name", r.name);
        v.put("type", r.type);
        v.put("host", r.host);
        v.put("port", r.port);
        v.put("serviceName", r.serviceName);
        v.put("username", r.username);
        v.put("hasPassword", r.passwordEnc != null && !r.passwordEnc.isEmpty());
        v.put("extra", r.extra);
        return v;
    }

    // ==================== 存储 ====================

    private void loadRecords() {
        if (records != null) return;
        records = new ArrayList<>();
        if (!Files.isRegularFile(file)) return;
        try {
            List<ServiceConnectorRecord> list = MAPPER.readValue(
                    file.toFile(), new TypeReference<List<ServiceConnectorRecord>>() {});
            if (list != null) records.addAll(list);
        } catch (Exception e) {
            log.warn("读取通用连接器失败: {}", e.getMessage());
        }
    }

    private void persist() {
        try {
            Files.createDirectories(file.getParent());
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), records);
        } catch (Exception e) {
            log.warn("保存通用连接器失败: {}", e.getMessage());
        }
    }

    // ==================== 工具 ====================

    private static String defaultName(PortFinding f) {
        return f.serviceName + " " + f.host + ":" + f.port;
    }

    private static String guessDbType(int port) {
        if (port == 3306) return "mysql";
        if (port == 1521) return "oracle";
        if (port == 1433) return "sqlserver";
        if (port == 5432) return "postgresql";
        if (port == 27017) return "mongodb";
        return "mysql";
    }

    /** 从完整首页 URL 中提取业务根路径，兼容既有 address/baseUrl 逻辑 */
    private static String pathOf(String url) {
        if (url == null || url.trim().isEmpty()) return "";
        try {
            String p = java.net.URI.create(url.trim()).getPath();
            return p == null ? "" : p;
        } catch (Exception e) {
            return "";
        }
    }

    private static String brief(Throwable e) {
        String msg = e == null ? "未知错误" : e.getMessage();
        if (msg == null || msg.isEmpty()) msg = e.getClass().getSimpleName();
        return brief(msg, 300);
    }

    private static String brief(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private static String upper(String s) {
        return s == null ? "CUSTOM" : s.trim().toUpperCase();
    }

    private static String str(Map<String, Object> m, String key, String def) {
        Object v = m == null ? null : m.get(key);
        if (v == null) return def == null ? "" : def;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? (def == null ? "" : def) : s;
    }
}
