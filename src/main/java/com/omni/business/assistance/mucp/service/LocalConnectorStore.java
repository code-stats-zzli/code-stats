package com.omni.business.assistance.mucp.service;

import com.omni.business.assistance.discover.model.PortFinding;
import com.omni.business.assistance.discover.service.ConnectorFactory;
import com.omni.business.assistance.sys.model.SshConnection;
import com.omni.business.assistance.sys.service.SshConnectionService;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.business.assistance.transfer.service.WebConnectorService;
import com.omni.business.datasource.service.DataSourceConfigService;
import com.omni.common.datasource.model.DataSourceConfig;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地连接器统一存取：给顶层「连接器」页面用的薄适配层。
 *
 * <p>不另起一套存储，直接复用 {@link ConnectorFactory} 的按类型分发：
 * <ul>
 *   <li>WEB → resources/transfer/connectors.json（WebConnectorService）</li>
 *   <li>SSH → resources/ssh-connections.json（SshConnectionService）</li>
 *   <li>DATABASE → 数据源配置（DataSourceConfigService）</li>
 *   <li>MAIL → resources/discover/connectors.json（通用记录）</li>
 * </ul>
 * 列表视图只回传引用与「是否有密码」，绝不回传明文或密文。</p>
 */
@Service
public class LocalConnectorStore {

    @Autowired
    private ConnectorFactory connectorFactory;
    @Autowired
    private WebConnectorService webConnectorService;
    @Autowired
    private SshConnectionService sshConnectionService;
    @Autowired
    private DataSourceConfigService dataSourceConfigService;

    /** 保存一个手工填写的连接器；form 里允许传 name/host/port/type 与各类型特有字段。 */
    public Object save(Map<String, Object> form) {
        if (form == null || form.isEmpty()) throw new IllegalArgumentException("请求体为空");
        String type = upper(str(form, "type", "CUSTOM"));
        String host = str(form, "host", "");
        if (host.isEmpty()) host = str(form, "ip", "");
        int port = num(form.get("port"));

        PortFinding f = new PortFinding(host, port, 0);
        f.serviceType = type;
        f.serviceName = str(form, "serviceName", defaultServiceName(type));
        f.homeUrl = str(form, "homeUrl", "");
        f.loginUrl = str(form, "loginUrl", "");

        Map<String, Object> payload = new LinkedHashMap<String, Object>(form);
        payload.put("type", type);
        payload.put("host", host);
        payload.put("port", port);
        return connectorFactory.save(f, payload);
    }

    /** 列出已保存的连接器；type 为空时返回四类全部。 */
    public List<Map<String, Object>> list(String type) throws Exception {
        String t = type == null || type.trim().isEmpty() ? "" : type.trim().toUpperCase();
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        if (t.isEmpty() || "WEB".equals(t)) out.addAll(webViews());
        if (t.isEmpty() || "DATABASE".equals(t)) out.addAll(dbViews());
        if (t.isEmpty() || "SSH".equals(t)) out.addAll(sshViews());
        if (t.isEmpty() || "MAIL".equals(t)) out.addAll(mailViews());
        return out;
    }

    // ==================== 脱敏视图 ====================

    private List<Map<String, Object>> webViews() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (WebConnector c : webConnectorService.list()) {
            Map<String, Object> v = base("WEB", c.id, c.name, c.ip, c.port);
            v.put("homeUrl", c.homeUrl);
            v.put("loginUrl", c.loginUrl);
            v.put("username", c.loginUsername);
            v.put("keyName", c.keyName);
            v.put("keyPrefix", c.keyPrefix);
            v.put("tokenField", c.tokenField);
            v.put("hasPassword", !blank(c.loginPassword) || !blank(c.key));
            out.add(v);
        }
        return out;
    }

    private List<Map<String, Object>> dbViews() throws Exception {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (DataSourceConfig c : dataSourceConfigService.listAll()) {
            Map<String, Object> v = base("DATABASE", c.getId(), c.getName(), c.getHost(),
                    c.getPort() == null ? 0 : c.getPort());
            v.put("dbType", c.getDbType());
            v.put("database", c.getDatabaseName());
            v.put("version", c.getVersion());
            v.put("username", c.getUsername());
            v.put("hasPassword", !blank(c.getPassword()));
            out.add(v);
        }
        return out;
    }

    private List<Map<String, Object>> sshViews() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (SshConnection c : sshConnectionService.list()) {
            Map<String, Object> v = base("SSH", c.getId(), c.getName(), c.getHost(), c.getPort());
            v.put("username", c.getUsername());
            v.put("hasPassword", c.isHasPassword() || !blank(c.getPassword()));
            v.put("hasKeyPath", c.isHasKeyPath());
            out.add(v);
        }
        return out;
    }

    private List<Map<String, Object>> mailViews() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> r : connectorFactory.listGeneric()) {
            if (!"MAIL".equalsIgnoreCase(str(r, "type", ""))) continue;
            Map<String, Object> v = base("MAIL", r.get("id"), r.get("name"), r.get("host"), num(r.get("port")));
            v.put("username", r.get("username"));
            v.put("hasPassword", Boolean.TRUE.equals(r.get("hasPassword")));
            v.put("note", noteFromExtra(r.get("extra")));
            out.add(v);
        }
        return out;
    }

    private static Map<String, Object> base(String type, Object id, Object name, Object host, Object port) {
        Map<String, Object> v = new LinkedHashMap<String, Object>();
        v.put("type", type);
        v.put("id", id == null ? "" : String.valueOf(id));
        v.put("name", name == null ? "" : String.valueOf(name));
        v.put("host", host == null ? "" : String.valueOf(host));
        v.put("port", port);
        return v;
    }

    // ==================== 工具 ====================

    /** 从通用记录 extra(JSON) 里取出 note，解析失败时安全返回空。 */
    @SuppressWarnings("unchecked")
    private static String noteFromExtra(Object extra) {
        if (extra == null) return "";
        try {
            Map<String, Object> m = com.omni.framework.mucp.util.JsonUtil.read(
                    String.valueOf(extra), java.util.LinkedHashMap.class);
            Object note = m == null ? null : m.get("note");
            return note == null ? "" : String.valueOf(note);
        } catch (Exception e) {
            return "";
        }
    }

    private static String defaultServiceName(String type) {
        if ("WEB".equals(type)) return "HTTP";
        if ("SSH".equals(type)) return "SSH";
        if ("DATABASE".equals(type)) return "DATABASE";
        if ("MAIL".equals(type)) return "MAIL";
        return type;
    }

    private static String upper(String s) {
        return s == null || s.trim().isEmpty() ? "CUSTOM" : s.trim().toUpperCase();
    }

    private static String str(Map<String, Object> m, String key, String def) {
        Object v = m.get(key);
        if (v == null) return def;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? def : s;
    }

    private static int num(Object v) {
        if (v instanceof Number) return ((Number) v).intValue();
        try { return Integer.parseInt(String.valueOf(v).trim()); }
        catch (Exception e) { return 0; }
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
