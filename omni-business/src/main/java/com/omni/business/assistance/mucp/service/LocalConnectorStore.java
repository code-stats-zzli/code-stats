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

    /**
     * 按已保存连接器的 id 补全连接目标：把脱敏列表里缺失的密码 / 系统型号等
     * 从四类底层存储取回并填入 target（仅服务端进程内使用，不回传前端）。
     *
     * <p>前端选中已保存连接器后只带 id + 主机端口（列表不含密码），connect/probe/test
     * 必须经这里补回明文凭证，MUCP 才能 registerCredential 生成 credentialRef，
     * 否则 builder 拿到空引用会抛「缺少 credential 引用」。</p>
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> resolveTarget(String type, Map<String, Object> target) {
        Map<String, Object> t = target == null ? new LinkedHashMap<String, Object>() : target;
        String id = str(t, "id", "");
        if (id.isEmpty()) return t;                    // 临时配置：表单已带明文凭证
        String tp = upper(type);

        if ("WEB".equals(tp)) {
            WebConnector c = webConnectorService.get(id);
            if (c == null) return t;
            putIfBlank(t, "username", c.loginUsername);
            putIfBlank(t, "password", c.plainLoginPassword());
            putIfBlank(t, "key", c.key);
            putIfBlank(t, "homeUrl", c.homeUrl);
            putIfBlank(t, "loginUrl", c.loginUrl);
            putIfBlank(t, "keyName", c.keyName);
            putIfBlank(t, "keyPrefix", c.keyPrefix);
            putIfBlank(t, "tokenField", c.tokenField);
            putIfBlank(t, "authStrategy", c.authStrategy);
            putIfBlank(t, "usernameField", c.usernameField);
            putIfBlank(t, "passwordField", c.passwordField);
            putIfBlank(t, "system", c.probeInfo);      // system 型号存于 probeInfo（见 saveWeb）
            putIfBlank(t, "ip", c.ip);
            putIfBlank(t, "host", c.ip);
            if (!t.containsKey("port") || num(t.get("port")) <= 0) t.put("port", c.port);
        } else if ("DATABASE".equals(tp)) {
            try {
                DataSourceConfig c = dataSourceConfigService.getById(id);
                if (c != null) {
                    putIfBlank(t, "username", c.getUsername());
                    putIfBlank(t, "password", c.getPassword());   // getById 已解密
                    putIfBlank(t, "dbType", c.getDbType());
                    putIfBlank(t, "system", c.getDbType());
                    putIfBlank(t, "database", c.getDatabaseName());
                    putIfBlank(t, "version", c.getVersion());
                    putIfBlank(t, "host", c.getHost());
                    if (!t.containsKey("port") || num(t.get("port")) <= 0) t.put("port", c.getPort());
                }
            } catch (Exception e) {
                // 读不到就沿用前端已带的字段，由后续建连给出明确错误
            }
        } else if ("SSH".equals(tp)) {
            SshConnection c = sshConnectionService.get(id);
            if (c != null) {
                putIfBlank(t, "username", c.getUsername());
                putIfBlank(t, "password", sshConnectionService.passwordOf(id)); // 密码在缓存里，get(id) 不含
                putIfBlank(t, "host", c.getHost());
                putIfBlank(t, "system", c.getOsType());
                if (!t.containsKey("port") || num(t.get("port")) <= 0) t.put("port", c.getPort());
            }
        } else if ("MAIL".equals(tp)) {
            for (Map<String, Object> r : connectorFactory.listGeneric()) {
                if (id.equals(String.valueOf(r.get("id")))) {
                    putIfBlank(t, "username", str(r, "username", ""));
                    putIfBlank(t, "password", connectorFactory.plainPassword(id));
                    putIfBlank(t, "host", str(r, "host", ""));
                    putIfBlank(t, "system", systemFromExtra(r.get("extra")));
                    if (!t.containsKey("port") || num(t.get("port")) <= 0) t.put("port", num(r.get("port")));
                    break;
                }
            }
        }
        return t;
    }

    private static void putIfBlank(Map<String, Object> t, String key, Object value) {
        Object cur = t.get(key);
        if (cur == null || String.valueOf(cur).trim().isEmpty()) {
            if (value != null) t.put(key, value);
        }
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
            v.put("authStrategy", c.authStrategy);
            v.put("usernameField", c.usernameField);
            v.put("passwordField", c.passwordField);
            v.put("system", c.probeInfo);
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
            v.put("system", c.getDbType());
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
            v.put("system", c.getOsType());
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
            v.put("system", systemFromExtra(r.get("extra")));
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
    private static String noteFromExtra(Object extra) {
        return extraValue(extra, "note");
    }

    /** 从通用记录 extra(JSON) 里取出 MUCP 系统型号 system。 */
    private static String systemFromExtra(Object extra) {
        return extraValue(extra, "system");
    }

    @SuppressWarnings("unchecked")
    private static String extraValue(Object extra, String key) {
        if (extra == null) return "";
        try {
            Map<String, Object> m = com.omni.framework.ext.mucp.util.JsonUtil.read(
                    String.valueOf(extra), java.util.LinkedHashMap.class);
            Object v = m == null ? null : m.get(key);
            return v == null ? "" : String.valueOf(v);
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
