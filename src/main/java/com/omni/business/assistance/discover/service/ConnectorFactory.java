package com.omni.business.assistance.discover.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.discover.model.PortFinding;
import com.omni.business.assistance.discover.model.ServiceConnectorRecord;
import com.omni.business.assistance.sys.model.SshConnection;
import com.omni.business.assistance.sys.service.SshConnectionService;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.business.assistance.transfer.service.WebConnectorService;
import com.omni.business.datasource.service.DataSourceConfigService;
import com.omni.common.datasource.model.DataSourceConfig;
import com.omni.framework.crypto.CryptoKeyStore;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.util.JsonUtil;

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

    private Object saveWeb(PortFinding f, String name, String username, String password, Map<String, Object> m) {
        WebConnector c = new WebConnector();
        c.name = name;
        c.ip = f.host;
        c.port = f.port;
        c.loginUrl = str(m, "loginUrl", f.loginUrl);
        c.loginUsername = username;
        c.loginPassword = password;
        c.lastTestMessage = "由资产发现保存（端口 " + f.port + "）";
        WebConnector saved = webConnectorService.save(c);
        log.info("资产发现保存 Web 连接器: {}:{}", f.host, f.port);
        return ref("WEB", saved.id, saved.name, f.host, f.port);
    }

    private Object saveSsh(PortFinding f, String name, String username, String password, Map<String, Object> m) {
        SshConnection c = new SshConnection();
        c.setName(name);
        c.setHost(f.host);
        c.setPort(f.port > 0 ? f.port : 22);
        c.setUsername(username);
        c.setPassword(password);
        c.setHasPassword(password != null && !password.isEmpty());
        c.setOsType(str(m, "osType", "auto"));
        c.setRemark("由资产发现保存");
        SshConnection saved = sshConnectionService.save(c);
        log.info("资产发现保存 SSH 连接器: {}:{}", f.host, f.port);
        return ref("SSH", saved.getId(), saved.getName(), f.host, f.port);
    }

    private Object saveDb(PortFinding f, String name, String username, String password, Map<String, Object> m) {
        DataSourceConfig c = new DataSourceConfig();
        c.setName(name);
        c.setDbType(str(m, "dbType", guessDbType(f.port)));
        c.setHost(f.host);
        c.setPort(f.port);
        c.setDatabaseName(str(m, "database", ""));
        c.setUsername(username);
        c.setPassword(password);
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
        ServiceConnectorRecord r = new ServiceConnectorRecord();
        r.name = name;
        r.type = type;
        r.host = f.host;
        r.port = f.port;
        r.serviceName = f.serviceName;
        r.username = username;
        r.passwordEnc = (password == null || password.isEmpty()) ? "" : CryptoKeyStore.sm4Encrypt(password);

        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("serviceName", f.serviceName);
        extra.put("product", f.product);
        extra.put("version", f.version);
        extra.put("banner", f.banner);
        extra.put("protocol", f.protocol);
        extra.put("note", str(m, "note", ""));
        r.extra = JsonUtil.toJson(extra);

        synchronized (this) {
            loadRecords();
            records.add(r);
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
