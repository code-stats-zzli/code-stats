package com.omni.business.assistance.zlang.service;

import com.omni.framework.spring.annotation.Service;
import com.omni.framework.z.console.SqlEngine;
import com.omni.framework.z.console.SqlResult;
import com.omni.framework.z.engine.ZEngine;
import com.omni.framework.z.engine.api.LoadResult;
import com.omni.framework.z.runtime.ZObject;
import com.omni.framework.z.store.Catalog;
import com.omni.framework.z.store.ClassDef;
import com.omni.framework.z.store.ObjectStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * z 语言业务门面：为顶层 zlang tab 提供两个引擎的运行态。
 *
 * <ul>
 *   <li><b>源码引擎</b> {@link ZEngine}：加载 .z 源码、跑 main、invoke 顶层函数；</li>
 *   <li><b>SQL 引擎</b> {@link SqlEngine}：CREATE CLASS / INSERT / SELECT / UPDATE / DELETE / CALL / SHOW，
 *       运行目录默认 {@code .zrun}，快照 + WAL 落盘，重启恢复。</li>
 * </ul>
 *
 * <p>两个引擎都非线程安全，所有方法同步在实例锁上。运行输出按调用收集，回传给前端展示。</p>
 */
@Service
public class ZlangService {
    private static final String DEFAULT_RUNTIME_DIR = ".zrun";
    private static final String DEFAULT_SOURCE =
            "fn main() {\n"
            + "    var a: int = 3;\n"
            + "    var b: int = 4;\n"
            + "    print(a + b * 2);   // 11\n"
            + "}\n"
            + "\n"
            + "fn add(x: int, y: int) -> int {\n"
            + "    return x + y;\n"
            + "}\n";

    private final Object lock = new Object();
    private final List<String> sourceOutput = new ArrayList<String>();
    private final List<Map<String, Object>> sqlHistory = new ArrayList<Map<String, Object>>();
    /** 类数量上限：0 表示不限制，超过时拒绝 CREATE CLASS。 */
    private final AtomicInteger classLimit = new AtomicInteger(0);
    private static final Pattern CREATE_CLASS =
            Pattern.compile("(?is)^\\s*CREATE\\s+CLASS\\s+([A-Za-z_][A-Za-z0-9_]*)");
    private static final int SNAPSHOT_INSTANCE_CAP = 50;
    private static final int SNAPSHOT_LOG_CAP = 40;

    private volatile ZEngine zEngine;
    private volatile SqlEngine sqlEngine;
    private volatile String loadedSource;
    private volatile LoadResult loadResult;
    private volatile String lastRunResult;
    private volatile String lastError;

    // ==================== 概览 ====================

    public Map<String, Object> overview() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        synchronized (lock) {
            m.put("sourceEngine", sourceEngineStatus());
            m.put("sqlEngine", sqlEngineStatus());
            m.put("runtimeDir", runtimeDir().toString());
            m.put("examples", examples());
        }
        return m;
    }

    private Map<String, Object> sourceEngineStatus() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("loaded", zEngine != null);
        m.put("sourceLength", loadedSource == null ? 0 : loadedSource.length());
        m.put("functions", loadResult == null ? 0 : loadResult.functions);
        m.put("classes", loadResult == null ? 0 : loadResult.classes);
        m.put("reloadCount", loadResult == null ? 0 : loadResult.reloadCount);
        m.put("lastRun", lastRunResult);
        m.put("lastError", lastError);
        return m;
    }

    private Map<String, Object> sqlEngineStatus() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("open", sqlEngine != null);
        m.put("runtimeDir", runtimeDir().toString());
        m.put("classCount", sqlEngine == null ? 0 : sqlEngine.catalog().size());
        m.put("objectCount", sqlEngine == null ? 0 : sqlEngine.store().all().size());
        m.put("classLimit", classLimit.get());
        m.put("history", new ArrayList<Map<String, Object>>(sqlHistory));
        return m;
    }

    /** 内置示例：源码示例 + SQL 示例，供前端一键填充。 */
    public List<Map<String, Object>> examples() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        list.add(example("source-basic", "源码 · 算术与函数", "source",
                "fn main() {\n"
                + "    var a: int = 3;\n"
                + "    var b: int = 4;\n"
                + "    print(a + b * 2);   // 11\n"
                + "}\n"
                + "\n"
                + "fn add(x: int, y: int) -> int {\n"
                + "    return x + y;\n"
                + "}\n"));
        list.add(example("source-loop", "源码 · 循环求和", "source",
                "fn main() {\n"
                + "    var sum: int = 0;\n"
                + "    var i: int = 1;\n"
                + "    while (i <= 5) {\n"
                + "        sum = sum + i;\n"
                + "        i = i + 1;\n"
                + "    }\n"
                + "    print(sum);   // 15\n"
                + "}\n"));
        list.add(example("sql-class", "SQL · 建类/增删改查", "sql",
                "CREATE CLASS Counter (value INT DEFAULT 0);\n"
                + "INSERT INTO Counter (value) VALUES (10);\n"
                + "SELECT OID, value FROM Counter;\n"
                + "UPDATE Counter SET value = 20 WHERE OID = @1;\n"
                + "SELECT OID, value FROM Counter;"));
        list.add(example("sql-show", "SQL · 目录与状态", "sql",
                "SHOW CLASSES;\n"
                + "DESCRIBE CLASS Counter;\n"
                + "SHOW STATUS;\n"
                + "SHOW COMMANDS;"));
        list.add(example("sql-txn", "SQL · 事务", "sql",
                "BEGIN;\n"
                + "INSERT INTO Counter (value) VALUES (99);\n"
                + "ROLLBACK;\n"
                + "SELECT OID, value FROM Counter;"));
        return list;
    }

    private Map<String, Object> example(String id, String title, String kind, String content) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("title", title);
        m.put("kind", kind);
        m.put("content", content);
        return m;
    }

    // ==================== 源码引擎 ====================

    /** 加载源码（不运行）。 */
    public Map<String, Object> load(String source) {
        synchronized (lock) {
            if (source == null || source.trim().isEmpty()) throw new IllegalArgumentException("源码为空");
            try {
                ZEngine engine = ZEngine.withOutput(sourceOutput::add);
                LoadResult r = engine.loadSource(source, "<web>");
                zEngine = engine;
                loadedSource = source;
                loadResult = r;
                lastError = null;
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("loaded", true);
                m.put("functions", r.functions);
                m.put("classes", r.classes);
                m.put("reloadCount", r.reloadCount);
                m.put("output", new ArrayList<String>(sourceOutput));
                return m;
            } catch (Exception e) {
                lastError = describe(e);
                throw e;
            }
        }
    }

    /** 运行已加载源码的 main，收集 print 输出。 */
    public Map<String, Object> run() {
        synchronized (lock) {
            ensureEngine();
            sourceOutput.clear();
            try {
                Object ret = zEngine.runMain();
                lastError = null;
                lastRunResult = "OK";
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("output", new ArrayList<String>(sourceOutput));
                m.put("return", ret == null ? null : String.valueOf(ret));
                return m;
            } catch (Exception e) {
                lastError = describe(e);
                lastRunResult = "ERROR";
                throw e;
            }
        }
    }

    /** 加载 + 运行一步到位。 */
    public Map<String, Object> execute(String source) {
        synchronized (lock) {
            load(source);
            return run();
        }
    }

    /** 调用顶层函数。 */
    public Map<String, Object> invoke(String name, List<Object> args) {
        synchronized (lock) {
            ensureEngine();
            sourceOutput.clear();
            Object[] argv = args == null ? new Object[0] : args.toArray();
            Object ret = zEngine.invoke(name, argv);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("output", new ArrayList<String>(sourceOutput));
            m.put("return", ret == null ? null : String.valueOf(ret));
            return m;
        }
    }

    /** 重置为内置示例源码。 */
    public Map<String, Object> resetSource() {
        return execute(DEFAULT_SOURCE);
    }

    private void ensureEngine() {
        if (zEngine == null) {
            ZEngine engine = ZEngine.withOutput(sourceOutput::add);
            LoadResult r = engine.loadSource(DEFAULT_SOURCE, "<default>");
            zEngine = engine;
            loadedSource = DEFAULT_SOURCE;
            loadResult = r;
        }
    }

    public String source() {
        synchronized (lock) {
            return loadedSource == null ? DEFAULT_SOURCE : loadedSource;
        }
    }

    // ==================== SQL 引擎 ====================

    /** 执行一条或多条 SQL（分号分隔），逐条返回结果。 */
    public List<Map<String, Object>> sql(String command) {
        synchronized (lock) {
            if (command == null || command.trim().isEmpty()) throw new IllegalArgumentException("SQL 为空");
            SqlEngine engine = ensureSqlEngine();
            List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
            for (String one : command.split(";")) {
                String stmt = one.trim();
                if (stmt.isEmpty()) continue;
                if (stmt.equalsIgnoreCase("EXIT")) {
                    Map<String, Object> m = new LinkedHashMap<String, Object>();
                    m.put("ok", true);
                    m.put("command", stmt);
                    m.put("message", "EXIT（Web 会话忽略）");
                    out.add(m);
                    continue;
                }
                Matcher creating = CREATE_CLASS.matcher(stmt);
                if (creating.find() && classLimit.get() > 0) {
                    String newName = creating.group(1);
                    if (!engine.catalog().has(newName) && engine.catalog().size() >= classLimit.get()) {
                        Map<String, Object> m = new LinkedHashMap<String, Object>();
                        m.put("ok", false);
                        m.put("command", stmt);
                        m.put("status", "LIMIT");
                        m.put("message", null);
                        m.put("error", "类数量已达上限 " + classLimit.get() + "（运行态面板可调整上限，0 表示不限）");
                        m.put("rows", new ArrayList<Object>());
                        out.add(m);
                        continue;
                    }
                }
                SqlResult r = engine.sql(stmt + ";");
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("ok", r.ok());
                m.put("command", stmt);
                m.put("status", r.status.name());
                m.put("message", r.message);
                m.put("error", r.error);
                m.put("rows", r.rows);
                out.add(m);
                Map<String, Object> h = new LinkedHashMap<String, Object>();
                h.put("sql", stmt);
                h.put("ok", r.ok());
                h.put("at", System.currentTimeMillis());
                sqlHistory.add(h);
                while (sqlHistory.size() > 50) sqlHistory.remove(0);
            }
            return out;
        }
    }

    /** 命令历史。 */
    public List<Map<String, Object>> history() {
        synchronized (lock) {
            return new ArrayList<Map<String, Object>>(sqlHistory);
        }
    }

    // ==================== 运行态快照（类 / 实例 / 日志） ====================

    /**
     * 一次读取两个引擎的活状态，供前端轮询「实时显示运行中的类和实例」。
     * 只读、不触发执行；未初始化的引擎返回 open=false。
     */
    public Map<String, Object> runtimeSnapshot() {
        synchronized (lock) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("at", System.currentTimeMillis());
            m.put("sourceEngine", sourceRuntime());
            m.put("sqlEngine", sqlRuntime());
            return m;
        }
    }

    private Map<String, Object> sourceRuntime() {
        Map<String, Object> s = new LinkedHashMap<String, Object>();
        boolean loaded = zEngine != null;
        s.put("loaded", loaded);
        s.put("classes", loadResult == null ? 0 : loadResult.classes);
        s.put("functions", loadResult == null ? 0 : loadResult.functions);
        s.put("liveObjects", loaded ? zEngine.liveCount() : 0);
        s.put("gcCount", loaded ? zEngine.gcCount() : 0);
        s.put("maxCallDepth", loaded ? zEngine.maxCallDepth() : 0);
        s.put("lastRun", lastRunResult);
        s.put("lastError", lastError);
        s.put("output", tail(sourceOutput, SNAPSHOT_LOG_CAP));
        return s;
    }

    private Map<String, Object> sqlRuntime() {
        Map<String, Object> s = new LinkedHashMap<String, Object>();
        s.put("open", sqlEngine != null);
        s.put("classLimit", classLimit.get());
        if (sqlEngine == null) {
            s.put("classCount", 0);
            s.put("objectCount", 0);
            s.put("classes", new ArrayList<Map<String, Object>>());
            return s;
        }
        Catalog catalog = sqlEngine.catalog();
        ObjectStore store = sqlEngine.store();
        List<Map<String, Object>> classes = new ArrayList<Map<String, Object>>();
        int totalObjects = 0;
        for (String name : catalog.names()) {
            ClassDef def = catalog.get(name);
            List<ZObject> objects = store.ofClass(name);
            totalObjects += objects.size();

            Map<String, Object> c = new LinkedHashMap<String, Object>();
            c.put("name", name);
            c.put("version", def.version);
            List<Map<String, Object>> fields = new ArrayList<Map<String, Object>>();
            for (ClassDef.FieldDef f : def.fields) {
                Map<String, Object> fm = new LinkedHashMap<String, Object>();
                fm.put("name", f.name);
                fm.put("type", String.valueOf(f.type));
                fm.put("default", String.valueOf(f.defaultValue));
                fields.add(fm);
            }
            c.put("fields", fields);
            c.put("methods", def.methods.size());
            c.put("instances", objects.size());

            List<Map<String, Object>> inst = new ArrayList<Map<String, Object>>();
            for (int i = 0; i < objects.size() && i < SNAPSHOT_INSTANCE_CAP; i++) {
                ZObject o = objects.get(i);
                Map<String, Object> om = new LinkedHashMap<String, Object>();
                om.put("oid", "@" + o.oid);
                Map<String, String> vals = new LinkedHashMap<String, String>();
                for (Map.Entry<String, Object> e : o.fields.entrySet()) {
                    vals.put(e.getKey(), String.valueOf(e.getValue()));
                }
                om.put("values", vals);
                inst.add(om);
            }
            c.put("objects", inst);
            c.put("truncated", objects.size() > SNAPSHOT_INSTANCE_CAP);
            classes.add(c);
        }
        s.put("classCount", catalog.size());
        s.put("objectCount", totalObjects);
        s.put("classes", classes);
        s.put("logSeq", sqlEngine.logSeq());
        s.put("history", tailMaps(sqlHistory, 10));
        return s;
    }

    private static List<String> tail(List<String> src, int n) {
        int from = Math.max(0, src.size() - n);
        return new ArrayList<String>(src.subList(from, src.size()));
    }

    private static List<Map<String, Object>> tailMaps(List<Map<String, Object>> src, int n) {
        int from = Math.max(0, src.size() - n);
        return new ArrayList<Map<String, Object>>(src.subList(from, src.size()));
    }

    /** 设置类数量上限（0 = 不限）。 */
    public Map<String, Object> setClassLimit(int limit) {
        synchronized (lock) {
            int v = limit < 0 ? 0 : limit;
            classLimit.set(v);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("classLimit", v);
            m.put("classCount", sqlEngine == null ? 0 : sqlEngine.catalog().size());
            return m;
        }
    }

    /** 检查点：把内存状态落盘到快照。 */
    public Map<String, Object> checkpoint() {
        synchronized (lock) {
            SqlResult r = ensureSqlEngine().sql("CHECKPOINT;");
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("ok", r.ok());
            m.put("message", r.message);
            m.put("error", r.error);
            return m;
        }
    }

    private SqlEngine ensureSqlEngine() {
        if (sqlEngine == null) {
            try {
                Path dir = runtimeDir();
                Files.createDirectories(dir);
                sqlEngine = SqlEngine.open(dir);
            } catch (IOException e) {
                throw new IllegalStateException("打开 z SQL 运行目录失败: " + runtimeDir(), e);
            }
        }
        return sqlEngine;
    }

    private Path runtimeDir() {
        String configured = System.getProperty("zlang.runtime.dir", DEFAULT_RUNTIME_DIR);
        return Paths.get(System.getProperty("user.dir"), configured).toAbsolutePath().normalize();
    }

    private static String describe(Throwable e) {
        StringBuilder sb = new StringBuilder();
        sb.append(e.getClass().getSimpleName());
        if (e.getMessage() != null) sb.append(": ").append(e.getMessage());
        Throwable cause = e.getCause();
        if (cause != null && cause != e && cause.getMessage() != null) {
            sb.append(" <- ").append(cause.getClass().getSimpleName()).append(": ").append(cause.getMessage());
        }
        return sb.toString();
    }
}
