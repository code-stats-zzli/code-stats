package com.omni.business.assistance.workbench.agent.service;

import com.omni.framework.spring.annotation.Service;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 命令执行器：供 Agent 编排复用。
 *
 * <p>与 ExecService 的差异：支持逐行回调（前端可见实时输出）、可注入 JAVA_HOME / MAVEN_HOME、
 * 并强制超时保护。不依赖请求上下文，可在任意线程调用。</p>
 */
@Service
public class CommandRunner {

    /** 单次命令最多回传的行数，避免刷屏 */
    private static final int MAX_LINES = 4000;

    public static class Result {
        public int exitCode = -1;
        public boolean timeout;
        public long durationMs;
        public String output = "";
    }

    /**
     * 执行命令。
     *
     * @param cmd            完整命令（含参数）
     * @param cwd            工作目录，为空则用当前进程目录
     * @param javaHome       JAVA_HOME，可为空
     * @param timeoutSeconds 超时秒数
     * @param onLine         逐行回调，可为空
     */
    public Result run(String cmd, String cwd, String javaHome, int timeoutSeconds, Consumer<String> onLine) {
        Result result = new Result();
        long start = System.currentTimeMillis();
        int timeout = timeoutSeconds <= 0 ? 120 : Math.min(timeoutSeconds, 1800);

        ProcessBuilder pb = isWindows()
                ? new ProcessBuilder("cmd.exe", "/c", cmd)
                : new ProcessBuilder("sh", "-c", cmd);
        File workDir = resolveDir(cwd);
        if (workDir != null) pb.directory(workDir);
        pb.redirectErrorStream(true);

        if (javaHome != null && !javaHome.trim().isEmpty()) {
            Map<String, String> env = pb.environment();
            env.put("JAVA_HOME", javaHome.trim());
            String sep = isWindows() ? ";" : ":";
            String path = env.get("PATH");
            env.put("PATH", javaHome.trim() + File.separator + "bin" + (path == null ? "" : sep + path));
        }

        try {
            Process process = pb.start();

            Thread watchdog = new Thread(() -> {
                try {
                    if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
                        result.timeout = true;
                        process.destroyForcibly();
                    }
                } catch (Exception ignored) {}
            }, "agent-cmd-watchdog");
            watchdog.setDaemon(true);
            watchdog.start();

            StringBuilder sb = new StringBuilder();
            int lines = 0;
            try (InputStream in = process.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null && lines < MAX_LINES) {
                    lines++;
                    sb.append(line).append('\n');
                    if (onLine != null) {
                        try { onLine.accept(line); } catch (Exception ignore) {}
                    }
                }
            }

            process.waitFor(timeout, TimeUnit.SECONDS);
            result.exitCode = process.isAlive() ? -1 : process.exitValue();
            result.output = sb.toString();
        } catch (Exception e) {
            result.exitCode = -1;
            result.output = (result.output == null ? "" : result.output) + "\n[执行异常] " + e.getMessage();
        }
        result.durationMs = System.currentTimeMillis() - start;
        return result;
    }

    /**
     * 组装 Maven 可执行路径。
     *
     * @param mavenHome mvn 所在 bin 目录或其上级 MAVEN_HOME，留空则使用 PATH 中的 mvn
     */
    public String mvnCommand(String mavenHome, String args) {
        String bin = mavenHome == null ? "" : mavenHome.trim().replace('\\', '/');
        if (bin.isEmpty()) return "mvn " + (args == null ? "" : args);

        if (bin.endsWith("/")) bin = bin.substring(0, bin.length() - 1);
        String exe;
        if (bin.endsWith("/bin") || bin.endsWith("\\bin")) {
            exe = bin + (isWindows() ? "/mvn.cmd" : "/mvn");
        } else {
            String rootExe = bin + (isWindows() ? "/mvn.cmd" : "/mvn");
            exe = new File(rootExe).isFile() ? rootExe : bin + (isWindows() ? "/bin/mvn.cmd" : "/bin/mvn");
        }
        return quote(exe) + " " + (args == null ? "" : args);
    }

    public boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private File resolveDir(String cwd) {
        if (cwd != null && !cwd.trim().isEmpty()) {
            File f = new File(cwd.trim());
            if (f.isDirectory()) return f;
        }
        return new File(System.getProperty("user.dir"));
    }

    private String quote(String s) {
        return "\"" + s + "\"";
    }

    /** 安全拆分：把多行命令按行拆成独立命令（用于逐条回显） */
    public List<String> splitCommands(String script) {
        List<String> list = new ArrayList<>();
        if (script == null) return list;
        for (String line : script.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            list.add(t);
        }
        return list;
    }
}
