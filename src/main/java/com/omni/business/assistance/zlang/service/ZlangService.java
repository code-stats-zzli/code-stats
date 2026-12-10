package com.omni.business.assistance.zlang.service;

import com.omni.framework.spring.annotation.Service;
import com.omni.framework.z.console.SqlEngine;
import com.omni.framework.z.console.SqlResult;
import com.omni.framework.z.engine.ZEngine;
import com.omni.framework.z.engine.api.LoadResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
