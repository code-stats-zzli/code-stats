package com.omni.business.assistance.zlang.service;

import com.omni.framework.spring.annotation.Service;
import com.omni.framework.ext.z.host.SourceClasses;
import com.omni.framework.ext.z.host.ZHost;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Z 语言 Web 演示服务（omni-dev 版）。
 *
 * <p>由独立 zlang 项目的 ZDemoService 迁入，底层统一走 {@link ZHost}
 * （源码引擎 + SQL 数据面板 + zdb 统一数据引擎）。每个浏览器会话持有独立
 * ZHost，用 sessionId 隔离；默认会话兼容旧版 zlang 前端（无 sessionId）。</p>
 */
@Service
public class ZlangService {
    private static final Map<String, String> DEMO_DIRS = new LinkedHashMap<String, String>();
    static {
        DEMO_DIRS.put("v2-directory", "examples/v2/directory-demo");
        DEMO_DIRS.put("dynamic-render", "demos/dynamic-render");
    }

    private static final Set<String> WORKSPACE_EXCLUDED_DIRS = new HashSet<String>(Arrays.asList(
            ".git", ".idea", ".workbuddy", ".mvn", "target", "build", "node_modules", ".zrun"));

    private static final String LOOP_CLASS = "TickCounter";
    private static final long LOOP_INTERVAL_MS = 2000L;
    private static final int LOOP_RESET_AT = 100;
    private static final Pattern CLASS_PATTERN = Pattern.compile("\\bclass\\s+([A-Za-z_$][\\w$]*)");
    private static final Pattern NEW_PATTERN = Pattern.compile("\\bnew\\s+([A-Za-z_$][\\w$]*)\\s*\\(");
    private static final Pattern MAIN_PATTERN = Pattern.compile(
            "\\b(?:public\\s+)?static\\s+void\\s+main\\s*\\(\\s*\\)");

    private final ConcurrentHashMap<String, ZHost> sessions = new ConcurrentHashMap<String, ZHost>();
    private final ConcurrentHashMap<String, LoopState> loops = new ConcurrentHashMap<String, LoopState>();
    private final AtomicLong loopIds = new AtomicLong(1);

    private ZHost host(String sessionId) {
        String id = sessionKey(sessionId);
        ZHost cached = sessions.get(id);
        if (cached != null) return cached;
        return sessions.computeIfAbsent(id, key -> {
            try {
                Path dir = Files.createTempDirectory("zlang-omni-" + key.replaceAll("[^A-Za-z0-9_-]", "_") + "-");
                return new ZHost(dir);
            } catch (Exception e) {
                throw new IllegalStateException("创建 Z 运行目录失败", e);
            }
        });
    }

    public String newSession() {
        String id = UUID.randomUUID().toString().substring(0, 8);
        host(id);
        return id;
    }

    private static String sessionKey(String sessionId) {
        return sessionId == null || sessionId.trim().isEmpty() ? "default" : sessionId;
    }

    // ==================== 源码 / SQL / 状态 ====================

    public Map<String, Object> runSource(String sessionId, String source) {
        return host(sessionId).execute(source == null ? "" : source);
    }

    public Map<String, Object> invoke(String sessionId, String source, String function, List<Object> args) {
        ZHost h = host(sessionId);
        if (source != null && !source.trim().isEmpty()) h.load(source);
        return h.invoke(function, args);
    }

    public List<Map<String, Object>> sql(String sessionId, String sql) {
        return host(sessionId).sql(sql == null ? "" : sql);
    }

    public Map<String, Object> status(String sessionId) {
        Map<String, Object> snapshot = host(sessionId).runtimeSnapshot();
        snapshot.put("liveLoop", liveLoopSnapshot(sessionId));
        return snapshot;
    }

    public Map<String, Object> graph(String sessionId) {
        return host(sessionId).graphSnapshot();
    }

    public List<Map<String, Object>> history(String sessionId) {
        return host(sessionId).history();
    }

    public Map<String, Object> setClassLimit(String sessionId, int limit) {
        return host(sessionId).setClassLimit(limit);
    }

    public Map<String, Object> checkpoint(String sessionId) {
        return host(sessionId).checkpoint();
    }

    public Map<String, Object> health() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("ok", true);
        m.put("engine", "zlang-core");
        m.put("mode", "zdb-unified");
        return m;
    }

    // ==================== 内置示例 ====================

    public List<Map<String, Object>> examples() {
        return host("default").examples();
    }

    public Map<String, Object> runDemo(String sessionId, String id) {
        Map<String, Object> demo = null;
        if (id != null) {
            for (Map<String, Object> e : examples()) {
                if (id.equals(e.get("id"))) { demo = e; break; }
            }
        }
        if (demo == null) throw new IllegalArgumentException("未知示例: " + id);
        String kind = String.valueOf(demo.get("kind"));
        String content = String.valueOf(demo.get("content"));
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("id", id);
        out.put("title", demo.get("title"));
        out.put("kind", kind);
        out.put("content", content);
        if ("sql".equals(kind)) {
            out.put("results", sql(sessionId, content));
        } else {
            out.put("results", Collections.singletonList(runSource(sessionId, content)));
        }
        return out;
    }

    // ==================== 白名单示例目录 ====================

    public Map<String, Object> runDirectory(String sessionId, String dirId) throws Exception {
        Path dir = demoDir(dirId);
        ZHost h = host(sessionId);
        Map<String, Object> loaded = h.loadDirectory(dir);
        Map<String, Object> executed = h.run();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("id", dirId);
        out.put("title", demoTitle(dirId));
        out.put("directory", dir.toAbsolutePath().normalize().toString());
        out.put("loaded", loaded);
        out.put("result", executed);
        return out;
    }

    public List<Map<String, Object>> directories() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        for (Map.Entry<String, String> e : DEMO_DIRS.entrySet()) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("id", e.getKey());
            item.put("title", demoTitle(e.getKey()));
            item.put("path", e.getValue());
            item.put("mainClass", mainClassOf(e.getValue()));
            list.add(item);
        }
        return list;
    }

    public List<Map<String, Object>> sourceBrowser() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        for (Map.Entry<String, String> e : DEMO_DIRS.entrySet()) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("id", e.getKey());
            item.put("title", demoTitle(e.getKey()));
            item.put("path", e.getValue());
            item.put("mainClass", mainClassOf(e.getValue()));
            List<Map<String, Object>> files = new ArrayList<Map<String, Object>>();
            Path dir = projectRoot().resolve(e.getValue()).toAbsolutePath().normalize();
            if (Files.isDirectory(dir)) {
                try (Stream<Path> stream = Files.walk(dir)) {
                    List<Path> paths = stream.filter(Files::isRegularFile)
                            .filter(p -> p.toString().endsWith(".z"))
                            .sorted(Comparator.comparing(Path::toString))
                            .collect(Collectors.toList());
                    for (Path path : paths) {
                        Map<String, Object> f = new LinkedHashMap<String, Object>();
                        f.put("name", dir.relativize(path).toString().replace('\\', '/'));
                        f.put("size", Files.size(path));
                        f.put("content", readSource(path));
                        files.add(f);
                    }
                } catch (Exception ignored) { }
            }
            item.put("files", files);
            list.add(item);
        }
        return list;
    }

    public Map<String, Object> createClassesFromSource(String sessionId, String dirId, String file) throws Exception {
        return createClassesUnder(sessionId, demoDir(dirId), dirId, file);
    }

    public Map<String, Object> createClassesFromWorkspace(String sessionId, String dirPath, String file) throws Exception {
        Path target = workspacePath(dirPath);
        if (Files.isRegularFile(target)) {
            if (!target.toString().endsWith(".z")) throw new IllegalArgumentException("工作目录文件必须是 .z 源码: " + dirPath);
            return createClassesUnder(sessionId, target.getParent(), dirPath, target.getFileName().toString());
        }
        if (!Files.isDirectory(target)) throw new IllegalArgumentException("工作目录路径不存在: " + dirPath);
        return createClassesUnder(sessionId, target, dirPath, file);
    }

    private Map<String, Object> createClassesUnder(String sessionId, Path dir, String dirLabel, String file) throws Exception {
        List<Path> selected = new ArrayList<Path>();
        if (file != null && !file.trim().isEmpty()) {
            Path single = dir.resolve(file).normalize();
            Path base = dir.toAbsolutePath().normalize();
            if (!single.toAbsolutePath().normalize().startsWith(base) || !Files.isRegularFile(single)) {
                throw new IllegalArgumentException("文件不在指定目录内: " + file);
            }
            selected.add(single);
        } else {
            try (Stream<Path> stream = Files.walk(dir)) {
                selected.addAll(stream.filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith(".z"))
                        .sorted(Comparator.comparing(Path::toString))
                        .collect(Collectors.toList()));
            }
        }
        if (selected.isEmpty()) throw new IllegalArgumentException("目录中没有 .z 源码文件");

        StringBuilder combined = new StringBuilder();
        List<Map<String, Object>> files = new ArrayList<Map<String, Object>>();
        for (Path path : selected) {
            String content = readSource(path);
            Map<String, Object> f = new LinkedHashMap<String, Object>();
            f.put("name", dir.relativize(path).toString().replace('\\', '/'));
            f.put("content", content);
            files.add(f);
            combined.append(content).append('\n');
        }

        ZHost h = host(sessionId);
        boolean wholeDir = file == null || file.trim().isEmpty();
        List<Map<String, Object>> created = new ArrayList<Map<String, Object>>();
        int registered = 0;
        for (Map.Entry<String, String> entry : SourceClasses.extract(combined.toString()).entrySet()) {
            String name = entry.getKey();
            String sql = "CREATE OR REPLACE CLASS " + name + " FROM SOURCE $$" + entry.getValue() + "$$;";
            List<Map<String, Object>> results = h.sql(sql);
            boolean ok = true;
            for (Map<String, Object> r : results) {
                if (!Boolean.TRUE.equals(r.get("ok"))) ok = false;
            }
            if (ok) registered++;
            Map<String, Object> c = new LinkedHashMap<String, Object>();
            c.put("class", name);
            c.put("sql", sql);
            c.put("results", results);
            c.put("ok", ok);
            created.add(c);
        }
        String fileNames = files.stream().map(f -> String.valueOf(f.get("name"))).collect(Collectors.joining(", "));
        String classNames = created.stream().map(c -> String.valueOf(c.get("class"))).collect(Collectors.joining(", "));
        String scope = wholeDir ? "（整个目录）" : " / " + file;
        String head = "目录: " + dirLabel + scope + "\n加载文件: " + fileNames + "\n";
        boolean allOk = registered > 0 && registered == created.size();
        String summary = created.isEmpty()
                ? head + "未发现完整 class 定义；仅按类加载，未执行入口或顶层函数。"
                : head + "注册类: " + classNames + "\n" + (allOk ? "[OK] " : "[ERR] ")
                  + registered + "/" + created.size() + " 个完整类已注册（仅类加载，不运行 main / 顶层函数）";
        h.logSql("[代码页] 完整类加载 " + dirLabel, allOk, summary);

        Map<String, Object> loaded = new LinkedHashMap<String, Object>();
        loaded.put("mode", "class-only");
        loaded.put("files", fileNames);
        loaded.put("classes", created.size());
        loaded.put("note", "仅注册完整类定义，不执行 main 或顶层函数");
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("dir", dirLabel);
        out.put("file", wholeDir ? null : file);
        out.put("files", files);
        out.put("loaded", loaded);
        out.put("created", created);
        out.put("message", summary);
        return out;
    }

    // ==================== 工作目录浏览 / 运行 ====================

    public Map<String, Object> workspaceTree() {
        Path root = projectRoot().toAbsolutePath().normalize();
        List<Map<String, Object>> dirs = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> files = new ArrayList<Map<String, Object>>();
        try (Stream<Path> stream = Files.walk(root)) {
            List<Path> paths = stream.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".z"))
                    .filter(p -> !excludedByParent(root, p))
                    .sorted(Comparator.comparing(Path::toString))
                    .collect(Collectors.toList());
            Set<String> seenDirs = new HashSet<String>();
            for (Path path : paths) {
                Map<String, Object> f = new LinkedHashMap<String, Object>();
                f.put("path", relativeToRoot(root, path));
                f.put("size", Files.size(path));
                String content = readSource(path);
                f.put("content", content);
                f.put("className", firstClassName(content));
                files.add(f);
                Path parent = path.getParent();
                while (parent != null && !parent.equals(root) && parent.startsWith(root)) {
                    String rel = relativeToRoot(root, parent);
                    if (seenDirs.add(rel)) {
                        Map<String, Object> d = new LinkedHashMap<String, Object>();
                        d.put("path", rel);
                        dirs.add(d);
                    }
                    parent = parent.getParent();
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("读取工作目录失败", e);
        }
        dirs.sort(Comparator.comparing(d -> String.valueOf(d.get("path"))));
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("root", root.toString());
        out.put("directories", dirs);
        out.put("files", files);
        return out;
    }

    public List<Map<String, Object>> workspaceRunTargets() {
        Map<String, Object> tree = workspaceTree();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> files = (List<Map<String, Object>>) tree.get("files");
        List<Map<String, Object>> targets = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> file : files) {
            String path = String.valueOf(file.get("path"));
            String content = file.get("content") == null ? "" : String.valueOf(file.get("content"));
            boolean hasMain = MAIN_PATTERN.matcher(content).find();
            String entry = hasMain ? path : findEntryInDir(files, parentPath(path));
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("id", path);
            item.put("path", path);
            item.put("dir", parentPath(path));
            item.put("hasMain", hasMain);
            item.put("entry", entry);
            item.put("mainClass", mainClassOfSource(content));
            item.put("className", firstClassName(content));
            item.put("runnable", entry != null);
            String name = hasMain && item.get("mainClass") != null
                    ? String.valueOf(item.get("mainClass")) : String.valueOf(item.get("className"));
            item.put("label", name == null || name.trim().isEmpty() ? baseName(path) : name);
            item.put("title", path + (hasMain ? " · main()"
                    : (entry == null ? " · 无 main()" : " · 入口 " + entry)));
            targets.add(item);
        }
        Collections.sort(targets, (a, b) -> {
            int pa = runPriority(a);
            int pb = runPriority(b);
            if (pa != pb) return Integer.compare(pa, pb);
            return String.valueOf(a.get("path")).compareTo(String.valueOf(b.get("path")));
        });
        return targets;
    }

    private static int runPriority(Map<String, Object> target) {
        String path = String.valueOf(target.get("path"));
        if ("demos/live-graph/main.z".equals(path)) return 0;
        if ("examples/v2/directory-demo/main.z".equals(path)) return 1;
        return 2;
    }

    public Map<String, Object> runWorkspaceFile(String sessionId, String path) {
        Path target = workspacePath(path);
        if (!Files.isRegularFile(target) || !path.endsWith(".z")) {
            throw new IllegalArgumentException("不是 .z 源码文件: " + path);
        }
        String rel = relativeToRoot(projectRoot().toAbsolutePath().normalize(), target);
        String dir = parentPath(rel);
        Map<String, Object> tree = workspaceTree();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> files = (List<Map<String, Object>>) tree.get("files");
        String entry = null;
        String entryContent = null;
        for (Map<String, Object> file : files) {
            String p = String.valueOf(file.get("path"));
            if (!rel.equals(p)) continue;
            String c = String.valueOf(file.get("content") == null ? "" : file.get("content"));
            if (MAIN_PATTERN.matcher(c).find()) { entry = p; entryContent = c; break; }
        }
        if (entry == null) {
            for (Map<String, Object> file : files) {
                String p = String.valueOf(file.get("path"));
                if (!dir.equals(parentPath(p))) continue;
                String c = String.valueOf(file.get("content") == null ? "" : file.get("content"));
                if (!MAIN_PATTERN.matcher(c).find()) continue;
                entry = p; entryContent = c;
                if ("main.z".equals(p) || p.endsWith("/main.z")) break;
            }
        }
        if (entry == null) throw new IllegalArgumentException("源码没有 main() 入口: " + path);

        List<String> selected = new ArrayList<String>();
        selected.add(entry);
        for (Map<String, Object> file : files) {
            String p = String.valueOf(file.get("path"));
            if (!dir.equals(parentPath(p)) || entry.equals(p)) continue;
            String c = String.valueOf(file.get("content") == null ? "" : file.get("content"));
            if (MAIN_PATTERN.matcher(c).find()) continue;
            selected.add(p);
        }
        Collections.sort(selected);
        StringBuilder combined = new StringBuilder();
        for (String f : selected) {
            try {
                combined.append("// ===== ").append(f).append(" =====\n")
                        .append(readSource(workspacePath(f))).append('\n');
            } catch (Exception e) {
                throw new IllegalStateException("读取源码失败: " + f, e);
            }
        }
        ZHost h = host(sessionId);
        Map<String, Object> loaded = h.load(combined.toString());
        Map<String, Object> executed = h.run();
        Map<String, Object> published = h.publishSourceObjects();
        String message = "工作目录运行 " + rel + " · 入口 " + entry
                + " · 主类 " + (mainClassOfSource(entryContent) == null ? "main()" : mainClassOfSource(entryContent))
                + " · 加载 " + selected.size() + " 个源码"
                + " · 堆对象 +" + published.get("objectsAdded") + "（共 " + published.get("objectCount") + "）";
        h.log("run", message);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("path", rel);
        out.put("entry", entry);
        out.put("mainClass", mainClassOfSource(entryContent));
        out.put("files", selected);
        out.put("loaded", loaded);
        out.put("result", executed);
        out.put("published", published);
        out.put("message", message);
        return out;
    }

    public Map<String, Object> workspaceFile(String relPath) {
        Path path = workspacePath(relPath);
        if (!Files.isRegularFile(path) || !path.toString().endsWith(".z")) {
            throw new IllegalArgumentException("不是 .z 源码文件: " + relPath);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("path", relPath);
        try { out.put("content", readSource(path)); }
        catch (Exception e) { throw new IllegalStateException("读取源码失败", e); }
        return out;
    }

    // ==================== 循环运行实例 ====================

    public Map<String, Object> startLiveLoop(String sessionId) {
        return startLiveLoop(sessionId, LOOP_INTERVAL_MS, LOOP_RESET_AT, 0);
    }

    public Map<String, Object> startLiveLoop(String sessionId, long intervalMs, int resetAt, int stopAfter) {
        String key = sessionKey(sessionId);
        LoopState state = loops.computeIfAbsent(key, k -> new LoopState());
        synchronized (state) {
            if (state.running) { state.lastMessage = "循环实例已在运行"; return snapshot(state); }
            state.running = true; state.error = null; state.cycles = 0; state.current = 0;
            state.startedAt = System.currentTimeMillis(); state.stoppedAt = 0;
            state.resetAt = resetAt; state.intervalMs = intervalMs; state.stopAfter = stopAfter;
            state.mode = "method"; state.dirId = null; state.mainClass = LOOP_CLASS;
            state.targetLabel = "循环实例 · TickCounter.step()";
            state.oid = null;
            ZHost h = host(sessionId);
            try {
                state.oid = ensureLoopTarget(h, resetAt);
                state.lastMessage = "循环实例已启动，目标 " + state.oid;
                h.log("loop", state.lastMessage);
            } catch (Throwable t) {
                state.running = false; state.error = describe(t);
                state.stoppedAt = System.currentTimeMillis();
                return snapshot(state);
            }
            Thread thread = new Thread(() -> runLoop(sessionId, h, state), "zlang-loop-" + loopIds.getAndIncrement());
            thread.setDaemon(true);
            state.thread = thread;
            thread.start();
            return snapshot(state);
        }
    }

    public Map<String, Object> startExampleLoop(String sessionId, String dirId, long intervalMs, int stopAfter) {
        String key = sessionKey(sessionId);
        LoopState state = loops.computeIfAbsent(key, k -> new LoopState());
        synchronized (state) {
            if (state.running) { state.lastMessage = "循环已在运行，请先停止或替换运行示例"; return snapshot(state); }
            String target = demoTitle(dirId);
            state.running = true; state.error = null; state.cycles = 0; state.current = 0;
            state.startedAt = System.currentTimeMillis(); state.stoppedAt = 0;
            state.resetAt = 0; state.intervalMs = intervalMs; state.stopAfter = stopAfter;
            state.mode = "example"; state.dirId = dirId;
            state.mainClass = mainClassOf(DEMO_DIRS.get(dirId));
            state.targetLabel = target + (state.mainClass == null ? "" : " · " + state.mainClass);
            state.oid = null;
            ZHost h = host(sessionId);
            state.lastMessage = "示例循环已启动 · " + state.targetLabel;
            h.log("loop", state.lastMessage);
            Thread thread = new Thread(() -> runLoop(sessionId, h, state), "zlang-example-loop-" + loopIds.getAndIncrement());
            thread.setDaemon(true);
            state.thread = thread;
            thread.start();
            return snapshot(state);
        }
    }

    public Map<String, Object> startWorkspaceLoop(String sessionId, String sourcePath, long intervalMs, int stopAfter) {
        Path target = workspacePath(sourcePath);
        if (!Files.isRegularFile(target) || !sourcePath.endsWith(".z")) {
            throw new IllegalArgumentException("不是 .z 源码文件: " + sourcePath);
        }
        String key = sessionKey(sessionId);
        LoopState state = loops.computeIfAbsent(key, k -> new LoopState());
        synchronized (state) {
            if (state.running) { state.lastMessage = "循环已在运行，请先停止或替换运行源码"; return snapshot(state); }
            String rel = relativeToRoot(projectRoot().toAbsolutePath().normalize(), target);
            String mainClass = null;
            String entry = rel;
            for (Map<String, Object> item : workspaceRunTargets()) {
                if (rel.equals(item.get("path"))) {
                    mainClass = (String) item.get("mainClass");
                    entry = item.get("entry") == null ? rel : String.valueOf(item.get("entry"));
                    break;
                }
            }
            state.running = true; state.error = null; state.cycles = 0; state.current = 0;
            state.startedAt = System.currentTimeMillis(); state.stoppedAt = 0;
            state.resetAt = 0; state.intervalMs = intervalMs; state.stopAfter = stopAfter;
            state.mode = "workspace"; state.sourcePath = rel; state.dirId = null;
            state.mainClass = mainClass;
            state.targetLabel = rel + (mainClass == null ? " · main()" : " · " + mainClass)
                    + (entry.equals(rel) ? "" : " · 入口 " + entry);
            state.oid = null;
            ZHost h = host(sessionId);
            state.lastMessage = "工作目录循环已启动 · " + state.targetLabel;
            h.log("loop", state.lastMessage);
            Thread thread = new Thread(() -> runLoop(sessionId, h, state), "zlang-workspace-loop-" + loopIds.getAndIncrement());
            thread.setDaemon(true);
            state.thread = thread;
            thread.start();
            return snapshot(state);
        }
    }

    public Map<String, Object> stopLiveLoop(String sessionId) {
        LoopState state = loops.get(sessionKey(sessionId));
        if (state == null) return emptyLoopSnapshot();
        synchronized (state) {
            state.running = false;
            state.stoppedAt = System.currentTimeMillis();
            state.lastMessage = "循环实例已停止";
            Thread thread = state.thread;
            if (thread != null) thread.interrupt();
            ZHost h = sessions.get(sessionKey(sessionId));
            if (h != null) h.log("loop", state.lastMessage);
            return snapshot(state);
        }
    }

    public Map<String, Object> liveLoopSnapshot(String sessionId) {
        LoopState state = loops.get(sessionKey(sessionId));
        return state == null ? emptyLoopSnapshot() : snapshot(state);
    }

    private String ensureLoopTarget(ZHost h, int resetAt) {
        String source = "public class " + LOOP_CLASS + " {\n"
                + "  private int tick = 0;\n"
                + "  public " + LOOP_CLASS + "(int tick) { this.tick = tick; }\n"
                + "  public int step() {\n"
                + "    this.tick = this.tick + 1;\n"
                + "    if (this.tick > " + Math.max(1, resetAt) + ") { this.tick = 0; }\n"
                + "    return this.tick;\n"
                + "  }\n"
                + "}\n";
        List<Map<String, Object>> created = h.sql("CREATE OR REPLACE CLASS " + LOOP_CLASS + " FROM SOURCE $$" + source + "$$;");
        assertAllOk(created, "创建循环类失败");
        List<Map<String, Object>> selected = h.sql("SELECT OID, tick FROM " + LOOP_CLASS + ";");
        assertAllOk(selected, "查询循环实例失败");
        String oid = firstOid(selected);
        if (oid == null) {
            List<Map<String, Object>> inserted = h.sql("INSERT INTO " + LOOP_CLASS + " (tick) VALUES (0) RETURN OID;");
            assertAllOk(inserted, "创建循环实例失败");
            oid = firstOid(inserted);
        }
        if (oid == null) throw new IllegalStateException("循环实例 OID 为空");
        return oid;
    }

    @SuppressWarnings("unchecked")
    private void runLoop(String sessionId, ZHost h, LoopState state) {
        try {
            while (state.running) {
                if ("example".equals(state.mode)) {
                    Map<String, Object> executed;
                    try { executed = runDirectory(sessionId, state.dirId); }
                    catch (Exception e) { throw new IllegalStateException("运行示例失败", e); }
                    Map<String, Object> result = (Map<String, Object>) executed.get("result");
                    synchronized (state) {
                        state.cycles++;
                        state.current = (int) state.cycles;
                        state.lastMessage = "第 " + state.cycles + " 次运行示例 · " + state.targetLabel
                                + (result == null || result.get("output") == null ? "" : " · " + result.get("output"));
                    }
                } else if ("workspace".equals(state.mode)) {
                    Map<String, Object> executed = runWorkspaceFile(sessionId, state.sourcePath);
                    Map<String, Object> result = (Map<String, Object>) executed.get("result");
                    synchronized (state) {
                        state.cycles++;
                        state.current = (int) state.cycles;
                        state.lastMessage = "第 " + state.cycles + " 次运行工作目录 · " + state.targetLabel
                                + (result == null || result.get("output") == null ? "" : " · " + result.get("output"));
                    }
                } else {
                    List<Map<String, Object>> results = h.sql("CALL " + state.oid + ".step();");
                    String value = firstResult(results);
                    synchronized (state) {
                        state.cycles++;
                        state.current = parseInt(value, state.current + 1);
                        state.lastMessage = "第 " + state.cycles + " 次执行，tick=" + state.current;
                    }
                }
                h.log("loop", state.lastMessage);
                if (state.stopAfter > 0 && state.cycles >= state.stopAfter) break;
                Thread.sleep(Math.max(1L, state.intervalMs));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            synchronized (state) {
                state.error = describe(t);
                state.lastMessage = "循环实例异常: " + state.error;
            }
            h.log("error", state.lastMessage);
        } finally {
            synchronized (state) {
                state.running = false;
                state.stoppedAt = System.currentTimeMillis();
            }
        }
    }

    private Map<String, Object> snapshot(LoopState state) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("mode", state.mode);
        m.put("className", state.mainClass == null ? LOOP_CLASS : state.mainClass);
        m.put("mainClass", state.mainClass);
        m.put("dirId", state.dirId);
        m.put("path", state.sourcePath);
        m.put("target", state.targetLabel);
        m.put("running", state.running);
        m.put("cycles", state.cycles);
        m.put("current", state.current);
        m.put("oid", state.oid);
        m.put("intervalMs", state.intervalMs);
        m.put("resetAt", state.resetAt);
        m.put("startedAt", state.startedAt);
        m.put("stoppedAt", state.stoppedAt);
        m.put("lastMessage", state.lastMessage);
        m.put("error", state.error);
        return m;
    }

    private Map<String, Object> emptyLoopSnapshot() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("mode", "method");
        m.put("className", LOOP_CLASS);
        m.put("mainClass", LOOP_CLASS);
        m.put("dirId", null);
        m.put("path", null);
        m.put("target", "循环实例 · TickCounter.step()");
        m.put("running", false);
        m.put("cycles", 0);
        m.put("current", 0);
        m.put("oid", null);
        m.put("intervalMs", LOOP_INTERVAL_MS);
        m.put("resetAt", LOOP_RESET_AT);
        m.put("startedAt", 0);
        m.put("stoppedAt", 0);
        m.put("lastMessage", "未启动");
        m.put("error", null);
        return m;
    }

    // ==================== 兼容旧 API（无 sessionId）====================

    public Map<String, Object> overview() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("engine", health());
        m.put("examples", examples());
        m.put("source", source());
        return m;
    }

    public String source() { return host("default").source(); }

    public Map<String, Object> load(String source) { return host("default").load(source); }

    public Map<String, Object> run() { return host("default").run(); }

    public Map<String, Object> execute(String source) { return runSource("default", source); }

    public Map<String, Object> invoke(String name, List<Object> args) { return invoke("default", null, name, args); }

    public Map<String, Object> resetSource() { return host("default").resetSource(); }

    public List<Map<String, Object>> sql(String sql) { return sql("default", sql); }

    public Map<String, Object> checkpoint() { return checkpoint("default"); }

    public Map<String, Object> runtimeSnapshot() { return status("default"); }

    public Map<String, Object> setClassLimit(int limit) { return setClassLimit("default", limit); }

    // ==================== 工具 ====================

    private static void assertAllOk(List<Map<String, Object>> results, String message) {
        if (results == null || results.isEmpty()) throw new IllegalStateException(message);
        for (Map<String, Object> r : results) {
            if (!Boolean.TRUE.equals(r.get("ok"))) throw new IllegalStateException(message + ": " + r.get("error"));
        }
    }

    private static String firstOid(List<Map<String, Object>> results) {
        if (results == null || results.isEmpty()) return null;
        Object rows = results.get(0).get("rows");
        if (!(rows instanceof List) || ((List<?>) rows).isEmpty()) return null;
        Object first = ((List<?>) rows).get(0);
        if (!(first instanceof Map)) return null;
        Object oid = ((Map<?, ?>) first).get("OID");
        return oid == null ? null : String.valueOf(oid);
    }

    private static String firstResult(List<Map<String, Object>> results) {
        if (results == null || results.isEmpty()) return null;
        Object rows = results.get(0).get("rows");
        if (!(rows instanceof List) || ((List<?>) rows).isEmpty()) return null;
        Object first = ((List<?>) rows).get(0);
        if (!(first instanceof Map)) return null;
        Object value = ((Map<?, ?>) first).get("result");
        return value == null ? null : String.valueOf(value);
    }

    private static int parseInt(String text, int fallback) {
        try { return Integer.parseInt(text == null ? "" : text.trim()); }
        catch (NumberFormatException e) { return fallback; }
    }

    private static String describe(Throwable t) {
        return t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage());
    }

    private static String readSource(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static Path demoDir(String id) {
        String relative = DEMO_DIRS.get(id);
        if (relative == null) throw new IllegalArgumentException("未知示例目录: " + id);
        Path dir = projectRoot().resolve(relative).toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) throw new IllegalArgumentException("示例目录不存在: " + dir);
        return dir;
    }

    private static String demoTitle(String id) {
        return "v2-directory".equals(id) ? "多文件目录 · Java 语法"
                : "dynamic-render".equals(id) ? "动态渲染 · 热重载演示" : id;
    }

    private static String mainClassOf(String relativeDir) {
        Path dir = projectRoot().resolve(relativeDir).toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) return null;
        List<String> classes = new ArrayList<String>();
        String mainSource = null;
        try (Stream<Path> stream = Files.walk(dir)) {
            List<Path> paths = stream.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".z"))
                    .sorted(Comparator.comparing(Path::toString))
                    .collect(Collectors.toList());
            for (Path path : paths) {
                String text = readSource(path);
                Matcher cm = CLASS_PATTERN.matcher(text);
                while (cm.find()) { if (!classes.contains(cm.group(1))) classes.add(cm.group(1)); }
                if (mainSource == null && text.contains("main")) mainSource = text;
            }
        } catch (Exception ignored) { }
        if (mainSource != null) {
            Matcher nm = NEW_PATTERN.matcher(mainSource);
            if (nm.find()) return nm.group(1);
        }
        return classes.isEmpty() ? null : classes.get(0);
    }

    private static String firstClassName(String content) {
        Matcher m = CLASS_PATTERN.matcher(content == null ? "" : content);
        return m.find() ? m.group(1) : null;
    }

    private static String mainClassOfSource(String content) {
        Matcher m = NEW_PATTERN.matcher(content == null ? "" : content);
        return m.find() ? m.group(1) : firstClassName(content);
    }

    private static String findEntryInDir(List<Map<String, Object>> files, String dir) {
        for (Map<String, Object> f : files) {
            String p = String.valueOf(f.get("path"));
            if (!dir.equals(parentPath(p))) continue;
            String c = String.valueOf(f.get("content") == null ? "" : f.get("content"));
            if (MAIN_PATTERN.matcher(c).find()) return p;
        }
        return null;
    }

    private static String baseName(String path) {
        int slash = path == null ? -1 : path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    private static String parentPath(String path) {
        if (path == null) return "";
        int i = path.lastIndexOf('/');
        return i < 0 ? "" : path.substring(0, i);
    }

    private static Path workspacePath(String relPath) {
        Path root = projectRoot().toAbsolutePath().normalize();
        if (relPath == null || relPath.trim().isEmpty()) return root;
        Path target = root.resolve(relPath).normalize();
        if (!target.startsWith(root) || excludedByParent(root, target)) {
            throw new IllegalArgumentException("路径超出工作目录: " + relPath);
        }
        return target;
    }

    private static boolean excludedByParent(Path root, Path target) {
        Path cur = target;
        while (cur != null && !cur.equals(root) && cur.startsWith(root)) {
            String name = cur.getFileName().toString();
            if (WORKSPACE_EXCLUDED_DIRS.contains(name)) return true;
            if (name.startsWith(".")) return true;
            cur = cur.getParent();
        }
        return false;
    }

    private static String relativeToRoot(Path root, Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }

    /** 项目根：包含 pom.xml 的目录，向上查找。 */
    private static Path projectRoot() {
        Path start = Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        for (Path p = start; p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("pom.xml"))) return p;
        }
        return start;
    }

    private static final class LoopState {
        volatile boolean running;
        volatile String mode = "method";
        volatile String dirId;
        volatile String sourcePath;
        volatile String mainClass = LOOP_CLASS;
        volatile String targetLabel = "循环实例 · TickCounter.step()";
        volatile Thread thread;
        volatile long cycles;
        volatile int current;
        volatile int resetAt = LOOP_RESET_AT;
        volatile long intervalMs = LOOP_INTERVAL_MS;
        volatile int stopAfter;
        volatile String oid;
        volatile long startedAt;
        volatile long stoppedAt;
        volatile String lastMessage = "未启动";
        volatile String error;
    }
}
