package com.omni.framework.ext.z.db.runtime;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.ext.z.db.api.Database;
import com.omni.framework.ext.z.db.api.ResultSet;
import com.omni.framework.ext.z.db.api.Session;
import com.omni.framework.ext.z.db.common.Row;
import com.omni.framework.ext.z.db.config.ZdbConfig;
import com.omni.framework.ext.z.db.engine.Catalog;
import com.omni.framework.ext.z.db.engine.Table;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * zdb 内存库运行时：把原本落在磁盘 JSON 的表搬到内存，SQL 一律走 zdb，定时回写文件。
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li><b>一张逻辑表 = 一张 zdb 表</b>，列固定为 {@code (id VARCHAR PRIMARY KEY, payload VARCHAR)}；
 *       payload 存整行 JSON，绕开 zdb 0.1.0 只支持标量、不支持 NULL 的限制，且对调用方字段完全透明。</li>
 *   <li>所有读写同步在 {@link #lock} 上——zdb Session 不是线程安全的。</li>
 *   <li>启动顺序：建表 → 从磁盘加载 → 启动定时持久化；文件不可用不阻断启动。</li>
 *   <li>未登记的表首次访问时自动建表，配置里的 zdb.tables 只是预加载清单。</li>
 * </ul>
 */
public final class ZdbRuntime implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(ZdbRuntime.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<Map<String, Object>>> ROWS_TYPE =
            new TypeReference<List<Map<String, Object>>>() {};

    private static volatile ZdbRuntime instance;

    private final Object lock = new Object();
    private final ZdbConfig config;
    private final Database database;
    private final Session session;
    private final Set<String> dirty = new HashSet<String>();
    private final Map<String, ZdbConfig.TableRef> refs = new LinkedHashMap<String, ZdbConfig.TableRef>();
    /** 磁盘原始行顺序：id 列表。持久化时按此顺序输出，避免无意义的 diff。 */
    private final Map<String, List<String>> diskOrder = new LinkedHashMap<String, List<String>>();
    private final List<Map<String, Object>> statements = new ArrayList<Map<String, Object>>();

    private ScheduledExecutorService scheduler;
    private volatile long lastPersistAt;
    private volatile int persistCount;
    private volatile boolean closed;

    private ZdbRuntime(ZdbConfig config) {
        this.config = config;
        this.database = Database.openInMemory();
        this.session = database.createSession();
        for (ZdbConfig.TableRef ref : config.tableRefs()) {
            refs.put(ref.zdbTable(), ref);
        }
    }

    /** 进程内单例；未启用时返回 null，调用方应回退磁盘模式。 */
    public static ZdbRuntime get() {
        if (instance == null) {
            synchronized (ZdbRuntime.class) {
                if (instance == null) {
                    ZdbConfig config = ZdbConfig.load();
                    if (!config.enabled()) return null;
                    instance = new ZdbRuntime(config);
                    try {
                        instance.start();
                    } catch (Exception e) {
                        log.warn("zdb 初始化失败，回退磁盘模式", e);
                        instance = null;
                    }
                }
            }
        }
        return instance;
    }

    /** 仅用于测试或显式重建；会关闭现有实例。 */
    public static synchronized ZdbRuntime reset(ZdbConfig config) {
        if (instance != null) {
            try { instance.close(); } catch (Exception ignored) { }
            instance = null;
        }
        if (!config.enabled()) return null;
        instance = new ZdbRuntime(config);
        instance.start();
        return instance;
    }

    private void start() {
        synchronized (lock) {
            executeSchema();
            if (config.loadOnStart()) {
                for (ZdbConfig.TableRef ref : new ArrayList<ZdbConfig.TableRef>(refs.values())) {
                    loadFromDisk(ref);
                }
            }
        }
        if (config.persistEnabled()) {
            startScheduler();
        }
        if (config.persistOnShutdown()) {
            Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
                @Override public void run() {
                    try { persistNow(); } catch (Exception e) {
                        log.warn("zdb 退出持久化失败", e);
                    }
                }
            }, "zdb-shutdown-persist"));
        }
        log.info("zdb 内存库已就绪: database={}, tables={}, persistInterval={}s",
                config.database(), refs.size(), config.persistIntervalSeconds());
    }

    // ==================== 建表与磁盘加载 ====================

    private void executeSchema() {
        String ddl;
        Path path = config.schemaFile();
        if (Files.isRegularFile(path)) {
            try {
                ddl = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            } catch (Exception e) {
                log.warn("读取 zdb schema 失败，使用内置建表: " + path, e);
                ddl = null;
            }
        } else {
            ddl = null;
        }
        if (ddl == null || ddl.trim().isEmpty()) {
            ddl = builtinSchema();
        }
        for (String stmt : ddl.split(";")) {
            String sql = stripComments(stmt).trim();
            if (sql.isEmpty()) continue;
            try {
                session.execute(sql);
            } catch (RuntimeException e) {
                // 表已存在属于正常情况（显式重启同一 JVM 时）
                if (e.getMessage() == null || !e.getMessage().contains("表已存在")) {
                    log.warn("zdb 建表失败: " + sql + " -> " + e.getMessage());
                }
            }
        }
        // 配置中有但 schema 未覆盖的表，自动补齐
        for (ZdbConfig.TableRef ref : refs.values()) {
            ensureTable(ref.zdbTable());
        }
    }

    private String builtinSchema() {
        StringBuilder sb = new StringBuilder();
        for (ZdbConfig.TableRef ref : refs.values()) {
            sb.append("CREATE TABLE ").append(ref.zdbTable())
                    .append(" (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));\n");
        }
        return sb.toString();
    }

    private static String stripComments(String sql) {
        StringBuilder sb = new StringBuilder();
        for (String line : sql.split("\\r?\\n")) {
            String t = line.trim();
            if (t.startsWith("--") || t.startsWith("#")) continue;
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    private void loadFromDisk(ZdbConfig.TableRef ref) {
        Path file = config.tableFile(ref.group, ref.table);
        if (!Files.isRegularFile(file)) return;
        try {
            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length == 0) return;
            List<Map<String, Object>> rows = MAPPER.readValue(bytes, ROWS_TYPE);
            if (rows == null || rows.isEmpty()) return;
            // 记录磁盘原始顺序（id），持久化时复用
            List<String> order = new ArrayList<String>();
            for (Map<String, Object> row : rows) {
                if (row != null) order.add(idOf(row, ref.idField));
            }
            diskOrder.put(ref.zdbTable(), order);
            // 先清空内存表，保证磁盘是启动时的唯一真相
            session.execute("DELETE FROM " + ref.zdbTable());
            int loaded = 0;
            for (Map<String, Object> row : rows) {
                if (row == null) continue;
                String id = idOf(row, ref.idField);
                session.execute("INSERT INTO " + ref.zdbTable() + " VALUES ("
                        + quote(id) + ", " + quote(toJson(row)) + ")");
                loaded++;
            }
            log.info("zdb 加载磁盘表: {}/{} -> {} 行", ref.group, ref.table, loaded);
        } catch (Exception e) {
            log.warn("zdb 加载磁盘表失败: " + file, e);
        }
    }

    // ==================== 表映射与 CRUD ====================

    private ZdbConfig.TableRef ensureRef(String group, String table) {
        String key = ZdbConfig.key(group, table);
        ZdbConfig.TableRef ref = refs.get(key);
        if (ref == null) {
            ref = new ZdbConfig.TableRef(group, table, "id");
            refs.put(key, ref);
        }
        return ref;
    }

    private void ensureTable(String zdbTable) {
        if (database.engine().catalog().findTable(zdbTable) != null) return;
        session.execute("CREATE TABLE " + zdbTable
                + " (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000))");
    }

    /** 读取整张逻辑表。 */
    public List<Map<String, Object>> rows(String group, String table) {
        synchronized (lock) {
            ZdbConfig.TableRef ref = ensureRef(group, table);
            String zdbTable = ref.zdbTable();
            ensureTable(zdbTable);
            ResultSet rs = session.execute("SELECT id, payload FROM " + zdbTable);
            List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
            for (Row row : rs.rows()) {
                Object payload = row.get("payload");
                if (payload == null) continue;
                try {
                    Map<String, Object> map = MAPPER.readValue(String.valueOf(payload),
                            new TypeReference<Map<String, Object>>() {});
                    out.add(map);
                } catch (Exception e) {
                    log.warn("zdb 行反序列化失败: table=" + zdbTable + ", id=" + row.get("id"));
                }
            }
            return out;
        }
    }

    /** 按磁盘原始顺序取行：已存在的按顺序，新增的追加在末尾。 */
    private List<Map<String, Object>> rowsInDiskOrder(String group, String table, String idField, String zdbTable) {
        Map<String, Map<String, Object>> byId = new LinkedHashMap<String, Map<String, Object>>();
        for (Map<String, Object> row : rows(group, table)) {
            byId.put(idOf(row, idField), row);
        }
        List<Map<String, Object>> ordered = new ArrayList<Map<String, Object>>();
        List<String> order = diskOrder.get(zdbTable);
        if (order != null) {
            for (String id : order) {
                Map<String, Object> row = byId.remove(id);
                if (row != null) ordered.add(row);
            }
        }
        ordered.addAll(byId.values());
        return ordered;
    }

    /** 按字段匹配（JsonTableStore.exists 语义）。 */
    public boolean exists(String group, String table, String field, Object value) {
        if (value == null) return false;
        synchronized (lock) {
            for (Map<String, Object> row : rows(group, table)) {
                Object v = row.get(field);
                if (v != null && String.valueOf(value).equalsIgnoreCase(String.valueOf(v))) return true;
            }
            return false;
        }
    }

    /** 按主键取一行。 */
    public Map<String, Object> get(String group, String table, String idField, Object id) {
        if (id == null) return null;
        synchronized (lock) {
            ZdbConfig.TableRef ref = ensureRef(group, table);
            ensureTable(ref.zdbTable());
            ResultSet rs = session.execute("SELECT payload FROM " + ref.zdbTable()
                    + " WHERE id = " + quote(String.valueOf(id)));
            if (rs.rows().isEmpty()) return null;
            Object payload = rs.rows().get(0).get("payload");
            try {
                return MAPPER.readValue(String.valueOf(payload),
                        new TypeReference<Map<String, Object>>() {});
            } catch (Exception e) {
                return null;
            }
        }
    }

    /** 插入或按主键覆盖（zdb 0.1.0 无 UPSERT，先删后插）。 */
    public void upsert(String group, String table, String idField, Map<String, Object> row) {
        synchronized (lock) {
            ZdbConfig.TableRef ref = ensureRef(group, table);
            String zdbTable = ref.zdbTable();
            ensureTable(zdbTable);
            String id = idOf(row, idField);
            session.execute("DELETE FROM " + zdbTable + " WHERE id = " + quote(id));
            session.execute("INSERT INTO " + zdbTable + " VALUES ("
                    + quote(id) + ", " + quote(toJson(row)) + ")");
            dirty.add(zdbTable);
        }
    }

    public boolean delete(String group, String table, String idField, Object id) {
        if (id == null) return false;
        synchronized (lock) {
            ZdbConfig.TableRef ref = ensureRef(group, table);
            String zdbTable = ref.zdbTable();
            ensureTable(zdbTable);
            ResultSet rs = session.execute("DELETE FROM " + zdbTable
                    + " WHERE id = " + quote(String.valueOf(id)));
            boolean removed = rs.getUpdateCount() > 0;
            if (removed) dirty.add(zdbTable);
            return removed;
        }
    }

    /** 整表覆盖（JsonTableStore.writeRows 语义）。 */
    public void writeRows(String group, String table, List<Map<String, Object>> rows) {
        synchronized (lock) {
            ZdbConfig.TableRef ref = ensureRef(group, table);
            String zdbTable = ref.zdbTable();
            ensureTable(zdbTable);
            session.execute("DELETE FROM " + zdbTable);
            if (rows != null) {
                for (Map<String, Object> row : rows) {
                    if (row == null) continue;
                    String id = idOf(row, ref.idField);
                    session.execute("INSERT INTO " + zdbTable + " VALUES ("
                            + quote(id) + ", " + quote(toJson(row)) + ")");
                }
            }
            dirty.add(zdbTable);
        }
    }

    // ==================== SQL 控制台 ====================

    /** 执行任意 SQL，返回结构化结果（供前端命令行展示）。 */
    public Map<String, Object> executeSql(String sql) {
        if (sql == null || sql.trim().isEmpty()) throw new IllegalArgumentException("SQL 为空");
        if (sql.length() > config.sqlMaxLength()) {
            throw new IllegalArgumentException("SQL 超过长度上限 " + config.sqlMaxLength());
        }
        long start = System.currentTimeMillis();
        synchronized (lock) {
            List<ResultSet> results = session.executeAll(sql);
            List<Map<String, Object>> outputs = new ArrayList<Map<String, Object>>();
            for (ResultSet rs : results) {
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                if (rs.getUpdateCount() >= 0) {
                    out.put("type", "update");
                    out.put("updateCount", rs.getUpdateCount());
                } else {
                    out.put("type", "select");
                    out.put("columns", rs.columnNames());
                    List<List<Object>> data = new ArrayList<List<Object>>();
                    for (Row row : rs.rows()) {
                        List<Object> cells = new ArrayList<Object>();
                        for (int i = 0; i < rs.columnNames().size(); i++) {
                            cells.add(row.get(i));
                        }
                        data.add(cells);
                    }
                    out.put("rows", data);
                    out.put("rowCount", data.size());
                }
                outputs.add(out);
            }
            for (ZdbConfig.TableRef ref : refs.values()) dirty.add(ref.zdbTable());
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("results", outputs);
            result.put("elapsedMs", System.currentTimeMillis() - start);
            result.put("sql", sql.trim());
            record(sql.trim(), outputs.size());
            return result;
        }
    }

    private void record(String sql, int count) {
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("sql", sql.length() > 300 ? sql.substring(0, 300) + "..." : sql);
        entry.put("resultSets", count);
        entry.put("at", System.currentTimeMillis());
        statements.add(entry);
        while (statements.size() > 50) statements.remove(0);
    }

    public List<Map<String, Object>> history() {
        synchronized (lock) {
            return new ArrayList<Map<String, Object>>(statements);
        }
    }

    // ==================== 表元数据 ====================

    public List<Map<String, Object>> tables() {
        synchronized (lock) {
            Catalog catalog = database.engine().catalog();
            List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
            for (String name : catalog.listTables()) {
                Table table = catalog.findTable(name);
                ZdbConfig.TableRef ref = refs.get(name);
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("name", name);
                m.put("group", ref == null ? guessGroup(name) : ref.group);
                m.put("table", ref == null ? name : ref.table);
                m.put("idField", ref == null ? "id" : ref.idField);
                m.put("rowCount", table == null ? 0 : table.rowCount());
                m.put("schema", table == null ? "" : table.schema().toString());
                m.put("dirty", dirty.contains(name));
                list.add(m);
            }
            return list;
        }
    }

    private static String guessGroup(String name) {
        int i = name.indexOf("__");
        return i > 0 ? name.substring(0, i) : "database";
    }

    public Map<String, Object> status() {
        synchronized (lock) {
            Catalog catalog = database.engine().catalog();
            int total = 0;
            for (String name : catalog.listTables()) {
                Table t = catalog.findTable(name);
                if (t != null) total += t.rowCount();
            }
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("enabled", true);
            m.put("database", config.database());
            m.put("backend", "zdb");
            m.put("version", com.omni.framework.ext.z.db.Zdb.VERSION);
            m.put("tableCount", catalog.listTables().size());
            m.put("rowCount", total);
            m.put("dirtyTables", new ArrayList<String>(dirty));
            m.put("lastPersistAt", lastPersistAt);
            m.put("persistCount", persistCount);
            m.put("persistIntervalSeconds", config.persistIntervalSeconds());
            m.put("closed", closed);
            return m;
        }
    }

    // ==================== 持久化 ====================

    private void startScheduler() {
        scheduler = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "zdb-persist");
                t.setDaemon(true);
                return t;
            }
        });
        long interval = Math.max(1, config.persistIntervalSeconds());
        scheduler.scheduleWithFixedDelay(new Runnable() {
            @Override public void run() {
                try { persistNow(); }
                catch (Exception e) { log.warn("zdb 定时持久化失败", e); }
            }
        }, interval, interval, TimeUnit.SECONDS);
    }

    /** 把内存表写回磁盘 JSON；无脏表时直接跳过。 */
    public void persistNow() {
        synchronized (lock) {
            if (closed) return;
            List<String> targets = new ArrayList<String>();
            if (dirty.isEmpty()) {
                for (ZdbConfig.TableRef ref : refs.values()) targets.add(ref.zdbTable());
            } else {
                targets.addAll(dirty);
            }
            for (String zdbTable : targets) {
                ZdbConfig.TableRef ref = refs.get(zdbTable);
                if (ref == null) continue;
                try {
                    List<Map<String, Object>> rows = rowsInDiskOrder(ref.group, ref.table, ref.idField, zdbTable);
                    writeFileAtomic(config.tableFile(ref.group, ref.table), rows);
                    dirty.remove(zdbTable);
                } catch (Exception e) {
                    log.warn("zdb 持久化表失败: " + zdbTable, e);
                }
            }
            lastPersistAt = System.currentTimeMillis();
            persistCount++;
        }
    }

    private static void writeFileAtomic(Path path, List<Map<String, Object>> rows) throws Exception {
        Path parent = path.getParent();
        if (parent != null) Files.createDirectories(parent);
        byte[] bytes = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(rows);
        // 每次写用唯一临时文件名：避免多实例/残留 .zdb.tmp 互相占用导致 move 失败
        Path tmp = path.resolveSibling(path.getFileName().toString() + ".zdb." +
                UUID.randomUUID().toString().replace("-", "") + ".tmp");
        Files.write(tmp, bytes);
        try {
            // 先尝试原子替换；Windows 上目标被浏览器/编辑器/杀软占用时会抛 AccessDeniedException
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (java.nio.file.AccessDeniedException locked) {
            // 兜底：目标文件被占用无法替换时，直接截断覆盖写同路径（同一字节流，不依赖 rename）
            // 若仍被占用则抛出，由 persistNow 记录并保留 tmp 供下次重试
            Files.write(path, bytes);
            Files.deleteIfExists(tmp);
        } catch (Exception other) {
            // 其它 move 异常也尝试直接覆盖，覆盖失败再抛原始异常
            try {
                Files.write(path, bytes);
                Files.deleteIfExists(tmp);
            } catch (Exception writeFail) {
                throw other;
            }
        }
    }

    // ==================== 工具 ====================

    private static String idOf(Map<String, Object> row, String idField) {
        Object v = row == null ? null : row.get(idField);
        if (v == null && row != null) v = row.get("id");
        return v == null ? UUID.randomUUID().toString().replace("-", "") : String.valueOf(v);
    }

    private static String toJson(Map<String, Object> row) {
        try { return MAPPER.writeValueAsString(row == null ? Collections.emptyMap() : row); }
        catch (Exception e) { throw new IllegalStateException("行序列化失败", e); }
    }

    /** zdb SQL 字符串字面量转义：单引号翻倍。 */
    private static String quote(String value) {
        String s = value == null ? "" : value;
        return "'" + s.replace("'", "''") + "'";
    }

    public ZdbConfig config() {
        return config;
    }

    @Override
    public void close() {
        if (closed) return;
        synchronized (lock) {
            if (config.persistOnShutdown()) {
                try { persistNow(); } catch (Exception ignored) { }
            }
            closed = true;
            if (scheduler != null) scheduler.shutdownNow();
            try { session.close(); } catch (Exception ignored) { }
            try { database.close(); } catch (Exception ignored) { }
        }
    }
}
