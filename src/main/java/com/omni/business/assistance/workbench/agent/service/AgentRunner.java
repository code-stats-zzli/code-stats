package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.sys.service.SshConnectionService;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Agent 执行器：按计划顺序执行工具步骤，并把每一步的状态与输出实时抛给前端。
 *
 * <p>支持的工具：exec（服务器命令）、ssh（远程命令）、sql（数据库）、maven（构建）、
 * read（读文件）、write（按目录结构落盘代码）、skip（只读模式跳过）。</p>
 */
@Service
public class AgentRunner {

    /** 单步输出上限，避免 SSE 帧过大 */
    private static final int MAX_OUTPUT = 6000;
    private static final int DEFAULT_TIMEOUT = 180;

    @Autowired private CommandRunner commandRunner;
    @Autowired private SshConnectionService sshService;
    @Autowired private DbToolService dbToolService;
    @Autowired private AgentCapabilityService capability;
    @Autowired private WbStore store;

    /**
     * 执行计划。
     *
     * @param root 请求体（含 steps 数组）
     * @param emit 事件回调：{type: step|step_delta}
     * @return 汇总文本（Markdown）
     */
    public String run(JsonNode root, Consumer<Map<String, Object>> emit) {
        long start = System.currentTimeMillis();
        List<String> summary = new ArrayList<>();
        JsonNode steps = root.get("steps");

        if (steps == null || !steps.isArray() || steps.size() == 0) {
            return "没有可执行的步骤。";
        }

        int index = 0;
        int failed = 0;
        for (JsonNode step : steps) {
            index++;
            String id = step.path("id").asText("s" + index);
            String type = step.path("type").asText("exec");
            String title = step.path("title").asText("步骤 " + index);
            String detail = step.path("detail").asText("");

            emitStep(emit, id, "running", title, detail, null, null, null);
            long t0 = System.currentTimeMillis();

            try {
                // 接口优先：先走专用能力工具；失败再按映射尝试命令兜底（连接/数据库/SSH 不降级）
                String output = executeWithFallback(type, step, id, emit);
                long ms = System.currentTimeMillis() - t0;
                emitStep(emit, id, "done", title, detail, output, 0, ms);
                summary.add(renderResult(index, title, true, output, ms));
            } catch (Exception e) {
                long ms = System.currentTimeMillis() - t0;
                failed++;
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                emitStep(emit, id, "error", title, detail, msg, -1, ms);
                summary.add(renderResult(index, title, false, msg, ms));
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("### 执行完成\n\n");
        sb.append("共 ").append(index).append(" 个步骤，成功 ")
                .append(index - failed).append(" 个");
        if (failed > 0) sb.append("，失败 ").append(failed).append(" 个");
        sb.append("。耗时 ").append(System.currentTimeMillis() - start).append(" ms。\n\n");
        for (String s : summary) sb.append(s).append('\n');
        return sb.toString();
    }

    // ==================== 接口优先 → 命令兜底 ====================

    /**
     * 执行一步：先走专用能力接口；接口返回"软失败"时，按映射表尝试服务器命令兜底。
     * conntest / sql / ssh / conn 不降级到命令，避免工具混用（例如数据库测试跑成 SSH 命令）。
     */
    private String executeWithFallback(String type, JsonNode step, String id,
                                       Consumer<Map<String, Object>> emit) throws Exception {
        String out;
        Exception primaryEx = null;
        try {
            out = execute(type, step, id, emit);
        } catch (Exception e) {
            primaryEx = e;
            out = null;
        }

        boolean softFail = out == null || isSoftFailure(out);
        String fallbackCmd = fallbackCommand(type, step);
        if (!softFail || fallbackCmd == null) {
            if (primaryEx != null) throw primaryEx;
            return out == null ? "" : out;
        }

        // 发降级事件：让前端看到"专用接口未成功，尝试命令"
        emitFallback(emit, id, type, fallbackCmd,
                primaryEx != null ? primaryEx.getMessage() : trimForEvent(out));

        // 尝试命令兜底（带安全校验，路径来自步骤参数）
        try {
            String danger = store.checkDangerous(fallbackCmd);
            if (danger != null) throw new SecurityException("兜底命令被拦截：" + danger);
            String cwd = step.path("cwd").asText("");
            if (cwd.isEmpty()) cwd = projectRoot(step);
            CommandRunner.Result r = commandRunner.run(fallbackCmd, cwd, "", 60, line -> {});
            String fbOut = r.output == null ? "" : r.output;
            if (!r.timeout && r.exitCode == 0 && fbOut.trim().length() > 0) {
                return "【命令兜底成功 · 专用接口未返回有效结果】\n" + truncate(fbOut);
            }
            emitFallback(emit, id, type, fallbackCmd,
                    "命令兜底亦失败（退出码 " + r.exitCode + "）");
        } catch (Exception fe) {
            emitFallback(emit, id, type, fallbackCmd, "命令兜底异常：" + fe.getMessage());
        }

        // 降级也失败：保留原始结果/异常，交给上层回灌模型换办法
        if (primaryEx != null) throw primaryEx;
        return out == null ? "" : out;
    }

    /** 这些类型失败时不降级到命令（避免工具混用） */
    private static final java.util.Set<String> NO_FALLBACK =
            new java.util.HashSet<>(java.util.Arrays.asList("conntest", "sql", "ssh", "conn", "api", "maven", "write", "skip"));

    /** 专用接口失败时对应的服务器命令；返回 null 表示不降级 */
    private String fallbackCommand(String type, JsonNode step) {
        if (NO_FALLBACK.contains(type)) return null;
        boolean win = System.getProperty("os.name", "").toLowerCase().contains("win");
        switch (type) {
            case "tree": {
                String p = step.path("path").asText("");
                String dir = p.isEmpty() ? "." : p;
                return win ? "dir /b \"" + dir + "\"" : "ls -R \"" + dir + "\" | head -200";
            }
            case "search": {
                String kw = step.path("keyword").asText("");
                if (kw.trim().isEmpty()) return null;
                return win ? "findstr /s /i /n \"" + kw + "\" *.java *.xml *.yml"
                        : "grep -rni \"" + kw + "\" . | head -80";
            }
            case "read": {
                String p = step.path("path").asText("");
                if (p.trim().isEmpty()) return null;
                return win ? "type \"" + p + "\"" : "head -200 \"" + p + "\"";
            }
            case "readmany": {
                String paths = step.path("paths").asText("");
                if (paths.trim().isEmpty()) return null;
                String first = paths.split(",")[0].trim();
                return win ? "type \"" + first + "\"" : "head -200 \"" + first + "\"";
            }
            case "sysinfo": {
                String aspect = step.path("aspect").asText("overview");
                if (win) {
                    if ("disk".equals(aspect)) return "wmic logicaldisk get caption,freespace,size";
                    if ("memory".equals(aspect)) return "wmic OS get TotalVisibleMemorySize,FreePhysicalMemory";
                    if ("process".equals(aspect)) return "tasklist";
                    if ("network".equals(aspect)) return "netstat -ano";
                    return "systeminfo";
                }
                if ("disk".equals(aspect)) return "df -h";
                if ("memory".equals(aspect)) return "free -h";
                if ("process".equals(aspect)) return "ps aux";
                if ("network".equals(aspect)) return "netstat -tlnp";
                return "uname -a";
            }
            default:
                return null;
        }
    }

    /** 软失败：接口返回了但内容明显是"没成功" */
    private boolean isSoftFailure(String out) {
        if (out == null || out.trim().isEmpty()) return true;
        String t = out.trim();
        String[] bad = {"未找到", "未发现", "未配置", "缺少", "失败", "错误", "异常", "不存在",
                "目录不存在", "扫描 API 失败", "无法识别", "不支持的", "读取失败"};
        for (String b : bad) if (t.startsWith(b)) return true;
        return false;
    }

    private void emitFallback(Consumer<Map<String, Object>> emit, String id, String from,
                              String cmd, String reason) {
        Map<String, Object> ev = new LinkedHashMap<>();
        ev.put("type", "fallback");
        ev.put("id", id);
        ev.put("from", from);
        ev.put("to", "exec");
        ev.put("cmd", cmd);
        ev.put("reason", trimForEvent(reason));
        try { emit.accept(ev); } catch (Exception ignore) {}
    }

    private static String trimForEvent(String s) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > 200 ? t.substring(0, 200) : t;
    }

    // ==================== 分类型执行 ====================

    private String execute(String type, JsonNode step, String id, Consumer<Map<String, Object>> emit) throws Exception {
        switch (type) {
            case "exec":      return execLocal(step, id, emit);
            case "ssh":       return execSsh(step);
            case "sql":       return execSql(step);
            case "maven":     return execMaven(step, id, emit);
            case "read":      return readFile(step);
            case "write":     return writeFile(step);
            // 新增能力
            case "tree":      return truncate(capability.tree(projectRoot(step),
                    step.path("path").asText(""), step.path("depth").asInt(3)));
            case "search":    return truncate(capability.search(projectRoot(step),
                    step.path("keyword").asText(""), step.path("path").asText(""),
                    step.path("ext").asText("")));
            case "readmany":  return truncate(capability.readMany(projectRoot(step),
                    step.path("paths").asText("")));
            case "sysinfo":   return truncate(capability.sysInfo(step.path("aspect").asText(""),
                    projectRoot(step)));
            case "conn":      return truncate(capability.listConnections());
            case "conntest":  return truncate(capability.testConnection(step.path("target").asText("")));
            case "api": {
                String mode = step.path("mode").asText("");
                if ("modules".equals(mode)) {
                    return truncate(capability.apiModules(projectRoot(step)));
                }
                String kw = step.path("keyword").asText("");
                if (kw.isEmpty()) kw = step.path("module").asText("");
                return truncate(capability.apiList(projectRoot(step), kw));
            }
            case "skip":      return step.path("note").asText("已跳过");
            default:          return "未知步骤类型：" + type;
        }
    }

    private String projectRoot(JsonNode step) {
        String root = step.path("cwd").asText("");
        if (root.isEmpty()) root = step.path("root").asText("");
        if (root.isEmpty()) {
            JsonNode cfg = store.readJsonObject(WbStore.CONFIG_FILE);
            root = cfg.path("workspace").path("path").asText("");
            if (root.isEmpty()) root = cfg.path("ide").path("rootDir").asText("");
        }
        return root;
    }

    private String execLocal(JsonNode step, String id, Consumer<Map<String, Object>> emit) {
        String cmd = step.path("cmd").asText("");
        if (cmd.trim().isEmpty()) throw new IllegalArgumentException("缺少命令");
        String danger = store.checkDangerous(cmd);
        if (danger != null) throw new SecurityException("已拦截高危命令：" + danger);

        String cwd = step.path("cwd").asText("");
        String javaHome = step.path("javaHome").asText("");
        int timeout = step.path("timeout").asInt(DEFAULT_TIMEOUT);

        CommandRunner.Result r = commandRunner.run(cmd, cwd, javaHome, timeout, line -> {
            Map<String, Object> ev = new LinkedHashMap<>();
            ev.put("type", "step_delta");
            ev.put("id", id);
            ev.put("text", line);
            emit.accept(ev);
        });
        if (r.timeout) throw new IllegalStateException("命令执行超时（" + timeout + " 秒）\n" + truncate(r.output));
        if (r.exitCode != 0) {
            throw new IllegalStateException("退出码 " + r.exitCode + "\n" + truncate(r.output));
        }
        return truncate(r.output);
    }

    private String execSsh(JsonNode step) throws Exception {
        String cmd = step.path("cmd").asText("");
        if (cmd.trim().isEmpty()) throw new IllegalArgumentException("缺少命令");
        String server = step.path("server").asText("");
        if (server.isEmpty()) {
            String target = step.path("target").asText("");
            if (target.startsWith("ssh:")) server = target.substring(4);
        }
        if (server.isEmpty()) throw new IllegalArgumentException("未选择 SSH 连接");

        Map<String, Object> r = sshService.exec(server, cmd);
        Object stdout = r.get("stdout");
        Object stderr = r.get("stderr");
        Object exit = r.get("exitCode");
        StringBuilder sb = new StringBuilder();
        if (stdout != null) sb.append(stdout);
        if (stderr != null && !String.valueOf(stderr).trim().isEmpty()) sb.append("\n[stderr] ").append(stderr);
        int code = exit instanceof Number ? ((Number) exit).intValue() : 0;
        if (code != 0) throw new IllegalStateException("退出码 " + code + "\n" + truncate(sb.toString()));
        return truncate(sb.toString());
    }

    private String execSql(JsonNode step) throws Exception {
        String sql = step.path("sql").asText("");
        String dsId = step.path("dsId").asText("");
        String db = step.path("db").asText("");
        List<Map<String, Object>> rows = dbToolService.query(dsId, db, sql);
        return truncate(dbToolService.toTextTable(rows));
    }

    private String execMaven(JsonNode step, String id, Consumer<Map<String, Object>> emit) {
        String cmd = step.path("cmd").asText("");
        if (cmd.trim().isEmpty()) cmd = "mvn -v";
        if (!cmd.trim().startsWith("mvn")) cmd = "mvn " + cmd;
        String args = cmd.trim().substring(3).trim();

        String mavenDir = step.path("mavenDir").asText("");
        String javaHome = step.path("javaHome").asText("");
        String cwd = step.path("cwd").asText("");
        int timeout = step.path("timeout").asInt(600);

        String full = commandRunner.mvnCommand(mavenDir, args);
        CommandRunner.Result r = commandRunner.run(full, cwd, javaHome, timeout, line -> {
            Map<String, Object> ev = new LinkedHashMap<>();
            ev.put("type", "step_delta");
            ev.put("id", id);
            ev.put("text", line);
            emit.accept(ev);
        });
        if (r.timeout) throw new IllegalStateException("Maven 构建超时（" + timeout + " 秒）\n" + truncate(r.output));
        if (r.exitCode != 0) throw new IllegalStateException("构建失败（退出码 " + r.exitCode + "）\n" + truncate(r.output));
        return truncate(r.output);
    }

    private String readFile(JsonNode step) throws Exception {
        String path = step.path("path").asText("");
        if (path.isEmpty()) throw new IllegalArgumentException("缺少文件路径");
        Path p = safePath(path);
        if (!Files.isRegularFile(p)) throw new IllegalArgumentException("文件不存在：" + path);
        List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        int max = Math.min(lines.size(), 200);
        for (int i = 0; i < max; i++) sb.append(lines.get(i)).append('\n');
        if (lines.size() > max) sb.append("...（共 ").append(lines.size()).append(" 行，已截断）");
        return truncate(sb.toString());
    }

    private String writeFile(JsonNode step) throws Exception {
        String path = step.path("path").asText("");
        String content = step.path("content").asText("");
        if (path.isEmpty()) throw new IllegalArgumentException("缺少目标路径");
        Path p = safePath(path);
        File parent = p.getParent() == null ? null : p.getParent().toFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IllegalStateException("无法创建目录：" + parent.getAbsolutePath());
        }
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        Files.write(p, data);
        return "已写入 " + p.toString().replace('\\', '/') + "（" + data.length + " 字节）";
    }

    // ==================== 事件与格式化 ====================

    private void emitStep(Consumer<Map<String, Object>> emit, String id, String status, String title,
                          String detail, String output, Integer exitCode, Long durationMs) {
        Map<String, Object> ev = new LinkedHashMap<>();
        ev.put("type", "step");
        ev.put("id", id);
        ev.put("status", status);
        ev.put("title", title);
        ev.put("detail", detail == null ? "" : detail);
        if (output != null) ev.put("output", output);
        if (exitCode != null) ev.put("exitCode", exitCode);
        if (durationMs != null) ev.put("durationMs", durationMs);
        try { emit.accept(ev); } catch (Exception ignore) {}
    }

    private String renderResult(int index, String title, boolean ok, String output, long ms) {
        StringBuilder sb = new StringBuilder();
        sb.append("**").append(index).append(". ").append(title).append("** ")
                .append(ok ? "✅" : "❌").append("  \n");
        sb.append("<sub>").append(ms).append(" ms</sub>\n\n");
        if (output != null && !output.trim().isEmpty()) {
            String text = output.length() > 1200 ? output.substring(0, 1200) + "\n..." : output;
            sb.append("```\n").append(text.replace("```", "'''")).append("\n```\n");
        }
        return sb.toString();
    }

    private Path safePath(String path) {
        String p = path.trim().replace("\u0000", "");
        for (String seg : p.split("[/\\\\]")) {
            if ("..".equals(seg)) throw new SecurityException("路径包含非法片段：..");
        }
        return Paths.get(p).toAbsolutePath().normalize();
    }

    private String truncate(String s) {
        if (s == null) return "";
        return s.length() > MAX_OUTPUT ? s.substring(0, MAX_OUTPUT) + "\n...(输出已截断)" : s;
    }
}
