package com.omni.business.assistance.workbench.agent.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 工具执行命令助手：本地命令执行（Win cmd.exe / Linux sh -c）。
 *
 * <p>提供统一的进程执行能力：高危命令拦截（复用 WbStore.checkDangerous）、
 * 120s 超时、输出读取与截断。供 exec_command、maven_build、git_status 等工具复用。</p>
 */
public class ProcessCommandRunner {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ProcessCommandRunner() {}

    public static class Result {
        public boolean success;
        public String output = "";
        public int exitCode = -1;
        public long durationMs;
        public boolean dangerBlocked;
        public String danger;
    }

    /** 高危命令检查：命中返回拦截提示（非 null 表示拦截），否则 null */
    public static String checkDangerous(String cmd) {
        if (cmd == null) return null;
        String lower = cmd.toLowerCase();
        String[] dangerous = {
                "rm -rf /", "rm -rf /*", "del /f /s /q c:\\", "format c:", "mkfs",
                "shutdown", "halt -p", "dd if=/dev/zero", ":(){:|:&};:"
        };
        for (String d : dangerous) {
            if (lower.contains(d)) return d;
        }
        return null;
    }

    /**
     * 执行本地命令。
     *
     * @param cmd    要执行的命令
     * @param cwd    工作目录（null 用进程工作目录）
     * @param timeoutSec 超时秒数（≤0 默认 120）
     * @return 执行结果（success 由 exitCode==0 决定；超时/拦截置 false）
     */
    public static Result exec(String cmd, java.nio.file.Path cwd, int timeoutSec) {
        Result r = new Result();
        long t0 = System.currentTimeMillis();
        if (cmd == null || cmd.trim().isEmpty()) {
            r.success = false;
            r.output = "命令为空";
            return r;
        }
        String danger = checkDangerous(cmd);
        if (danger != null) {
            r.dangerBlocked = true;
            r.danger = danger;
            r.success = false;
            r.output = "[已拦截高危命令: " + danger + "]";
            return r;
        }
        if (timeoutSec <= 0) timeoutSec = 120;
        try {
            ProcessBuilder pb = isWindows()
                    ? new ProcessBuilder("cmd.exe", "/c", cmd)
                    : new ProcessBuilder("sh", "-c", cmd);
            java.io.File wd = (cwd != null && java.nio.file.Files.isDirectory(cwd))
                    ? cwd.toFile() : new java.io.File(System.getProperty("user.dir"));
            pb.directory(wd);
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            StringBuilder out = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (java.io.InputStream in = proc.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.append(new String(buf, 0, n, "UTF-8"));
                } catch (Exception ignored) {}
            });
            reader.setDaemon(true);
            reader.start();
            boolean done = proc.waitFor(timeoutSec, java.util.concurrent.TimeUnit.SECONDS);
            if (!done) {
                proc.destroyForcibly();
                r.success = false;
                r.output = "命令超时（" + timeoutSec + "s）\n" + truncate(out.toString().trim(), 200000);
            } else {
                r.exitCode = proc.exitValue();
                r.success = r.exitCode == 0;
                r.output = "exit=" + r.exitCode + " (" + (System.currentTimeMillis() - t0) + "ms)\n"
                        + truncate(out.toString().trim(), 200000);
            }
        } catch (Exception e) {
            r.success = false;
            r.output = "执行异常: " + e.getMessage();
        }
        r.durationMs = System.currentTimeMillis() - t0;
        return r;
    }

    public static String truncate(String s, int max) {
        return AgentToolRegistry.truncate(s, max);
    }

    public static boolean isWindows() {
        return AgentToolRegistry.isWindows();
    }

    /** 构造 JSON 输出文本 */
    public static String json(Object o) {
        try {
            return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(o);
        } catch (Exception e) {
            return String.valueOf(o);
        }
    }

    private static ObjectNode obj() {
        return MAPPER.createObjectNode();
    }
}
