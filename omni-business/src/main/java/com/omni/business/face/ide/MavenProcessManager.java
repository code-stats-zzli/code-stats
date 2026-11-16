package com.omni.business.face.ide;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 子进程（mvn / java）管理器。
 *
 * 特性：
 *   - 每个会话一个 Session，stdout/stderr 分线程异步读取
 *   - 前端通过 /face/api/ide/console 增量拉取（lastPolled 游标）
 *   - 保留最近 MAX_LINES 行，超限裁剪头部，lastPolled 同步回退
 *   - 进程异常结束也能通过 done/exitCode 通知前端
 *
 * 线程安全：
 *   - SESSIONS 用 ConcurrentHashMap
 *   - Session.lines 用 synchronizedList，addLine / poll 均同步在 lines 上
 *
 * 内存：
 *   - 每个 session 最多 MAX_LINES 行，超出从头裁剪
 *   - 进程结束后 session 不立即清除，前端拉完 done=true 后可不再访问
 *   - 如需长时间运行，可加定时清理：超过 N 分钟且 done=true 的 session
 */
public final class MavenProcessManager {

    public static final class Line {
        public final String level;   // info / ok / warn / error
        public final String text;
        Line(String level, String text) { this.level = level; this.text = text; }
    }

    public static final class Session {
        final Process process;
        final List<Line> lines = Collections.synchronizedList(new ArrayList<Line>());
        final AtomicLong lastPolled = new AtomicLong(0L);
        final String label;
        volatile boolean done = false;
        volatile int exitCode = -1;

        Session(Process p, String label) { this.process = p; this.label = label; }
    }

    private static final Map<String, Session> SESSIONS =
            new ConcurrentHashMap<String, Session>();
    private static final int MAX_LINES = 5000;

    private MavenProcessManager() {}

    /**
     * 启动子进程，返回 sessionId
     */
    public static String start(final List<String> cmd, File workDir,
                               Map<String, String> env, String label) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(workDir);
            pb.redirectErrorStream(false);
            if (env != null && !env.isEmpty()) {
                pb.environment().putAll(env);
            }

            final Process p = pb.start();
            final String sid = UUID.randomUUID().toString();
            final Session s = new Session(p, label == null ? "" : label);
            SESSIONS.put(sid, s);

            if (!s.label.isEmpty()) addLine(s, "info", s.label);

            // stdout
            Thread t1 = new Thread(new Runnable() {
                public void run() { pump(s, p.getInputStream()); }
            }, "ide-stdout-" + sid);
            t1.setDaemon(true);
            t1.start();

            // stderr
            Thread t2 = new Thread(new Runnable() {
                public void run() { pump(s, p.getErrorStream()); }
            }, "ide-stderr-" + sid);
            t2.setDaemon(true);
            t2.start();

            // wait
            Thread t3 = new Thread(new Runnable() {
                public void run() {
                    try {
                        int code = p.waitFor();
                        s.exitCode = code;
                        s.done = true;
                        addLine(s, code == 0 ? "ok" : "error",
                                "\u25b6 \u8fdb\u7a0b\u7ed3\u675f\uff0c\u9000\u51fa\u7801 " + code);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            }, "ide-wait-" + sid);
            t3.setDaemon(true);
            t3.start();

            return sid;
        } catch (IOException e) {
            throw new RuntimeException("start process failed: " + e.getMessage(), e);
        }
    }

    /**
     * 拉取增量输出（一次最多 500 行）
     */
    public static Map<String, Object> poll(String sessionId) {
        Map<String, Object> r = new HashMap<String, Object>(3);
        Session s = SESSIONS.get(sessionId);
        if (s == null) {
            r.put("lines", Collections.emptyList());
            r.put("done", true);
            r.put("exitCode", -1);
            return r;
        }

        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        long from = s.lastPolled.get();
        int size = s.lines.size();
        if (size > from) {
            long to = Math.min(size, from + 500);
            synchronized (s.lines) {
                for (int i = (int) from; i < to; i++) {
                    Line ln = s.lines.get(i);
                    Map<String, Object> m = new HashMap<String, Object>(2);
                    m.put("level", ln.level);
                    m.put("text", ln.text);
                    out.add(m);
                }
            }
            s.lastPolled.set(to);
        }
        r.put("lines", out);
        r.put("done", s.done);
        r.put("exitCode", s.exitCode);
        return r;
    }

    /**
     * 主动停止进程
     */
    public static void stop(String sessionId) {
        Session s = SESSIONS.get(sessionId);
        if (s == null) return;
        Process p = s.process;
        if (p.isAlive()) p.destroy();
    }

    // ---------------- 内部 ----------------

    private static void pump(Session s, InputStream in) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                addLine(s, classify(line), line);
            }
        } catch (IOException ignored) {
            // 流关闭忽略
        } finally {
            if (br != null) {
                try { br.close(); } catch (IOException ignored) {}
            }
        }
    }

    private static void addLine(Session s, String level, String text) {
        if (text == null) return;
        synchronized (s.lines) {
            s.lines.add(new Line(level, text));
            if (s.lines.size() > MAX_LINES) {
                int drop = s.lines.size() - MAX_LINES;
                for (int i = 0; i < drop; i++) s.lines.remove(0);
                long lp = s.lastPolled.get();
                s.lastPolled.set(Math.max(0L, lp - drop));
            }
        }
    }

    private static String classify(String line) {
        if (line == null) return "info";
        String l = line.toLowerCase();
        if (l.contains("error") || l.contains("fail") || l.contains("exception")) return "error";
        if (l.contains("warn")) return "warn";
        if (l.contains("build success") || l.contains("finished at")) return "ok";
        return "info";
    }
}