package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据源清单文件存储：仅用于模型临时连接/查询的"数据源登记簿"。
 *
 * <p>存 {@code resources/agent/db-sources.json}，与库表无关：
 * <pre>
 * { "sources" : [ {
 *   "id":"default", "name":"系统默认数据源", "dbType":"mysql",
 *   "url":"jdbc:mysql://...", "username":"...", "password":"...",
 *   "database":"...", "label":"默认数据源", "from":"file"
 * } ] }
 * </pre>
 *
 * <p>首次读取自动用 application.properties 的 db.* 初始化 default 源。模型 db_add_source 新增的源写这里。
 * 数据库工具统一从此文件读，不再依赖 datasource_config 库表。
 */
@Service
public class DbSourceFileStore {

    private static final Logger log = LoggerFactory.getLogger(DbSourceFileStore.class);

    private static final Path DB_SOURCES_FILE = Paths.get(
            System.getProperty("user.dir"), "resources", "agent", "db-sources.json");

    private final ObjectMapper mapper = new ObjectMapper();

    // ==================== 读取 ====================

    /** 全部数据源（Map 列表，字段与 db_datasets 输出一致）。文件不存在/损坏时自动初始化默认源。 */
    public List<Map<String, Object>> listAll() {
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            ensureDefaultSource();
            JsonNode root = mapper.readTree(Files.readAllBytes(DB_SOURCES_FILE));
            JsonNode arr = root == null ? null : root.get("sources");
            if (arr != null && arr.isArray()) {
                for (JsonNode n : arr) {
                    Map<String, Object> m = nodeToMap(n);
                    if (!"default".equals(m.get("id")) || m.get("url") != null) {
                        list.add(m);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("读 db-sources.json 失败，回退默认源: {}", e.getMessage());
        }
        // 兜底：没有 default 就塞入默认源
        boolean hasDefault = list.stream().anyMatch(m -> "default".equals(m.get("id")));
        if (!hasDefault) {
            list.add(0, defaultEntry());
        }
        return list;
    }

    /** 新增/更新数据源（按 id）写回文件 */
    public boolean save(Map<String, Object> source) {
        if (source == null || source.get("id") == null) return false;
        try {
            ensureDefaultSource();
            ObjectNode root = (ObjectNode) mapper.readTree(Files.readAllBytes(DB_SOURCES_FILE));
            ArrayNode arr = root.has("sources") && root.get("sources").isArray()
                    ? (ArrayNode) root.get("sources") : root.putArray("sources");
            boolean found = false;
            for (int i = 0; i < arr.size(); i++) {
                if (source.get("id").equals(str(arr.get(i), "id"))) {
                    arr.set(i, mapToNode(source));
                    found = true;
                    break;
                }
            }
            if (!found) arr.add(mapToNode(source));
            Files.write(DB_SOURCES_FILE, mapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsBytes(root));
            return true;
        } catch (Exception e) {
            log.error("写 db-sources.json 失败: {}", e.getMessage());
            return false;
        }
    }

    /** 删除数据源（按 id） */
    public boolean delete(String id) {
        if (id == null || id.isEmpty()) return false;
        try {
            ensureDefaultSource();
            ObjectNode root = (ObjectNode) mapper.readTree(Files.readAllBytes(DB_SOURCES_FILE));
            ArrayNode arr = root.has("sources") && root.get("sources").isArray()
                    ? (ArrayNode) root.get("sources") : root.putArray("sources");
            boolean removed = false;
            for (int i = arr.size() - 1; i >= 0; i--) {
                if (id.equals(str(arr.get(i), "id"))) { arr.remove(i); removed = true; }
            }
            if (removed) {
                Files.write(DB_SOURCES_FILE, mapper.writerWithDefaultPrettyPrinter()
                        .writeValueAsBytes(root));
            }
            return removed;
        } catch (Exception e) {
            log.error("删 db-sources.json 数据源失败: {}", e.getMessage());
            return false;
        }
    }

    /** 按 id 取单个（无则 null） */
    public Map<String, Object> getById(String id) {
        for (Map<String, Object> m : listAll()) {
            if (id != null && id.equals(m.get("id"))) return m;
        }
        return null;
    }

    // ==================== 内部 ====================

    /** 确保默认源存在：文件不存在先建，缺 default 源则写入 */
    private void ensureDefaultSource() throws Exception {
        ObjectNode root;
        if (Files.exists(DB_SOURCES_FILE)) {
            JsonNode n = mapper.readTree(Files.readAllBytes(DB_SOURCES_FILE));
            root = n != null && n.isObject() ? (ObjectNode) n : mapper.createObjectNode();
        } else {
            root = mapper.createObjectNode();
        }
        ArrayNode arr = root.has("sources") && root.get("sources").isArray()
                ? (ArrayNode) root.get("sources") : root.putArray("sources");
        boolean hasDefault = false;
        for (JsonNode n : arr) {
            if ("default".equals(str(n, "id"))) { hasDefault = true; break; }
        }
        if (!hasDefault) {
            arr.insertObject(0)
                    .put("id", "default")
                    .put("name", "系统默认数据源")
                    .put("dbType", defaultDbType())
                    .put("url", defaultUrl())
                    .put("username", defaultUser())
                    .put("password", defaultPass())
                    .put("database", defaultDbName())
                    .put("label", "默认数据源")
                    .put("from", "file");
        }
        Path parent = DB_SOURCES_FILE.getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.write(DB_SOURCES_FILE, mapper.writerWithDefaultPrettyPrinter()
                .writeValueAsBytes(root));
    }

    private Map<String, Object> defaultEntry() {
        Map<String, Object> def = new LinkedHashMap<>();
        def.put("id", "default");
        def.put("name", "系统默认数据源");
        def.put("dbType", defaultDbType());
        def.put("url", defaultUrl());
        def.put("username", defaultUser());
        def.put("password", defaultPass());
        def.put("database", defaultDbName());
        def.put("label", "默认数据源");
        return def;
    }

    private Map<String, Object> nodeToMap(JsonNode n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", str(n, "id"));
        m.put("name", str(n, "name"));
        m.put("dbType", str(n, "dbType"));
        if (n.hasNonNull("url")) m.put("url", n.get("url").asText());
        if (n.hasNonNull("host")) m.put("host", n.get("host").asText());
        if (n.hasNonNull("port")) m.put("port", n.get("port").asInt());
        m.put("username", str(n, "username"));
        m.put("password", str(n, "password"));
        m.put("database", str(n, "database"));
        m.put("label", str(n, "label"));
        m.put("from", str(n, "from"));
        return m;
    }

    private ObjectNode mapToNode(Map<String, Object> m) {
        ObjectNode n = mapper.createObjectNode();
        for (Map.Entry<String, Object> e : m.entrySet()) {
            if (e.getValue() == null) continue;
            if (e.getValue() instanceof Number) n.put(e.getKey(), ((Number) e.getValue()).intValue());
            else if (e.getValue() instanceof Boolean) n.put(e.getKey(), (Boolean) e.getValue());
            else n.put(e.getKey(), String.valueOf(e.getValue()));
        }
        if (!n.has("from")) n.put("from", "file");
        return n;
    }

    private String str(JsonNode n, String key) {
        return n != null && n.hasNonNull(key) ? n.get(key).asText("") : null;
    }

    private String defaultUrl() {
        return ConfigLoader.getProperty("db.url", "jdbc:mysql://127.0.0.1:3306/idx_center_kf");
    }

    private String defaultUser() {
        return ConfigLoader.getProperty("db.username", "my_root");
    }

    private String defaultPass() {
        return ConfigLoader.getProperty("db.password", "");
    }

    private String defaultDbName() {
        String url = defaultUrl();
        try {
            String s = url.substring(url.lastIndexOf('/') + 1);
            int q = s.indexOf('?');
            if (q >= 0) s = s.substring(0, q);
            return s.isEmpty() ? "idx_center_kf" : s;
        } catch (Exception e) { return "idx_center_kf"; }
    }

    private String defaultDbType() {
        String u = defaultUrl().toLowerCase();
        if (u.contains("oracle")) return "oracle";
        if (u.contains("postgresql")) return "postgresql";
        if (u.contains("dm")) return "dm";
        return "mysql";
    }

    /** 数据源文件绝对路径（展示给用户） */
    public String filePath() {
        return DB_SOURCES_FILE.toAbsolutePath().toString();
    }
}
