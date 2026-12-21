package com.omni.framework.ext.z.db.config;

import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.config.ConfigLoader;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * zdb 后端配置。
 *
 * <p>主配置 {@code application.properties} 只负责两件事：</p>
 * <ol>
 *   <li>{@code storage.backend=zdb|disk} 选择后端；</li>
 *   <li>{@code zdb.config=zdb.properties} 指向 zdb 专属属性文件。</li>
 * </ol>
 *
 * <p>zdb 属性文件优先读工作目录（可直接编辑即时生效），
 * 其次读 classpath 内置默认值；两者都不存在时用代码内默认值，保证开箱即用。</p>
 */
public final class ZdbConfig {
    private static final Logger log = LoggerFactory.getLogger(ZdbConfig.class);

    private static final String BACKEND_ZDB = "zdb";
    private static final String DEFAULT_CONFIG_FILE = "zdb.properties";

    private static final Properties DEFAULTS = new Properties();
    static {
        DEFAULTS.setProperty("zdb.enabled", "true");
        DEFAULTS.setProperty("zdb.database", "omni");
        DEFAULTS.setProperty("zdb.schema.file", "resources/zdb/schema.sql");
        DEFAULTS.setProperty("zdb.load.on.start", "true");
        DEFAULTS.setProperty("zdb.persist.enabled", "true");
        DEFAULTS.setProperty("zdb.persist.interval.seconds", "30");
        DEFAULTS.setProperty("zdb.persist.on.shutdown", "true");
        DEFAULTS.setProperty("zdb.data.dir", "resources");
        DEFAULTS.setProperty("zdb.sql.max.length", "200000");
        DEFAULTS.setProperty("zdb.rows.limit", "500");
        // 配置文件缺失时的兜底表清单，保证开箱即用
        DEFAULTS.setProperty("zdb.tables",
                "database|datasource_config|id,database|driver_jar|id,database|driver_class_override|key,"
                        + "database|web_analysis_task|id,database|page_analysis_task|id,"
                        + "database|connector_page_catalog|connectorId,database|render_engine_config|name,"
                        + "database|render_scene|id,user|user|id,transfer|configs|id,transfer|connectors|id,"
                        + "transfer|tasks|id,transfer|jobs|id,transfer|executions|id,discover|connectors|id");
    }

    private final Properties props = new Properties();
    private final Map<String, TableRef> tables = new LinkedHashMap<String, TableRef>();
    private final String backend;
    private final Path sourcePath;

    private ZdbConfig() {
        backend = trimToEmpty(ConfigLoader.getProperty("storage.backend", BACKEND_ZDB));
        String file = trimToEmpty(ConfigLoader.getProperty("zdb.config", DEFAULT_CONFIG_FILE));
        if (file.isEmpty()) file = DEFAULT_CONFIG_FILE;

        props.putAll(DEFAULTS);
        Path local = Paths.get(System.getProperty("user.dir"), file).toAbsolutePath().normalize();
        sourcePath = Files.isRegularFile(local) ? local : null;
        if (sourcePath != null) {
            loadFile(sourcePath, props);
        } else {
            loadClasspath(file, props);
        }

        parseTables(get("zdb.tables", ""));
    }

    /** 读取当前配置快照。任何修改需重建实例（进程内只建一次）。 */
    public static ZdbConfig load() {
        return new ZdbConfig();
    }

    private static void loadFile(Path path, Properties target) {
        try (Reader reader = new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8)) {
            target.load(reader);
        } catch (Exception e) {
            log.warn("读取 zdb 配置失败: " + path, e);
        }
    }

    private static void loadClasspath(String name, Properties target) {
        String path = name.startsWith("/") ? name.substring(1) : name;
        try (InputStream is = ZdbConfig.class.getClassLoader().getResourceAsStream(path)) {
            if (is == null) return;
            try (Reader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                target.load(reader);
            }
        } catch (Exception e) {
            log.warn("读取 classpath zdb 配置失败: " + name, e);
        }
    }

    private void parseTables(String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        for (String item : raw.split(",")) {
            String part = item.trim();
            if (part.isEmpty()) continue;
            String[] seg = part.split("\\|");
            if (seg.length < 2) {
                log.warn("忽略非法 zdb.tables 条目: " + part);
                continue;
            }
            String group = seg[0].trim();
            String table = seg[1].trim();
            String idField = seg.length > 2 && !seg[2].trim().isEmpty() ? seg[2].trim() : "id";
            String key = key(group, table);
            tables.put(key, new TableRef(group, table, idField));
        }
    }

    public static String key(String group, String table) {
        return nullToEmpty(group) + "__" + nullToEmpty(table);
    }

    public boolean enabled() {
        return BACKEND_ZDB.equalsIgnoreCase(backend) && bool("zdb.enabled", true);
    }

    public String backend() {
        return backend;
    }

    public String database() {
        return get("zdb.database", "omni");
    }

    public Path schemaFile() {
        return Paths.get(System.getProperty("user.dir"), get("zdb.schema.file", "resources/zdb/schema.sql"))
                .toAbsolutePath().normalize();
    }

    public Path dataRoot() {
        return Paths.get(System.getProperty("user.dir"), get("zdb.data.dir", "resources"))
                .toAbsolutePath().normalize();
    }

    public Path tableFile(String group, String table) {
        String g = group == null || group.trim().isEmpty() ? "database" : group.trim();
        return dataRoot().resolve(g).resolve(table + ".json");
    }

    public boolean loadOnStart() {
        return bool("zdb.load.on.start", true);
    }

    public boolean persistEnabled() {
        return bool("zdb.persist.enabled", true);
    }

    public long persistIntervalSeconds() {
        return num("zdb.persist.interval.seconds", 30);
    }

    public boolean persistOnShutdown() {
        return bool("zdb.persist.on.shutdown", true);
    }

    public int sqlMaxLength() {
        return (int) num("zdb.sql.max.length", 200000);
    }

    public int rowsLimit() {
        return (int) num("zdb.rows.limit", 500);
    }

    public Collection<TableRef> tableRefs() {
        return Collections.unmodifiableCollection(tables.values());
    }

    public TableRef tableRef(String group, String table) {
        return tables.get(key(group, table));
    }

    public String get(String name, String def) {
        String v = props.getProperty(name);
        return v == null || v.trim().isEmpty() ? def : v.trim();
    }

    private boolean bool(String name, boolean def) {
        return Boolean.parseBoolean(get(name, String.valueOf(def)));
    }

    private long num(String name, long def) {
        try { return Long.parseLong(get(name, String.valueOf(def))); }
        catch (NumberFormatException e) { return def; }
    }

    public Map<String, Object> describe() {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        map.put("backend", backend);
        map.put("enabled", enabled());
        map.put("database", database());
        map.put("configSource", sourcePath == null ? "classpath/default" : sourcePath.toString());
        map.put("schemaFile", schemaFile().toString());
        map.put("dataDir", dataRoot().toString());
        map.put("loadOnStart", loadOnStart());
        map.put("persistEnabled", persistEnabled());
        map.put("persistIntervalSeconds", persistIntervalSeconds());
        map.put("persistOnShutdown", persistOnShutdown());
        map.put("sqlMaxLength", sqlMaxLength());
        map.put("rowsLimit", rowsLimit());
        List<Map<String, Object>> refs = new ArrayList<Map<String, Object>>();
        for (TableRef ref : tables.values()) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("group", ref.group);
            m.put("table", ref.table);
            m.put("idField", ref.idField);
            m.put("zdbTable", ref.zdbTable());
            refs.add(m);
        }
        map.put("tables", refs);
        return map;
    }

    public static final class TableRef {
        public final String group;
        public final String table;
        public final String idField;

        public TableRef(String group, String table, String idField) {
            this.group = group;
            this.table = table;
            this.idField = idField;
        }

        public String zdbTable() {
            return key(group, table);
        }
    }

    private static String trimToEmpty(String s) {
        return s == null ? "" : s.trim();
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
