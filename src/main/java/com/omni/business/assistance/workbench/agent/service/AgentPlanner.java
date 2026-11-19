package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.sys.model.SshConnection;
import com.omni.business.assistance.sys.service.SshConnectionService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Agent 任务规划器：把一句自然语言需求拆解为可执行的工具步骤。
 *
 * <p>设计原则（确定性优先）：</p>
 * <ol>
 *   <li><b>显式步骤</b>：前端已给出 steps（例如点击代码块「运行」）→ 原样校验后执行；</li>
 *   <li><b>围栏代码块</b>：从问题中解析 ```bash / ```sql / ```maven / 带 path 指令的代码块；</li>
 *   <li><b>轻量意图推断</b>：识别磁盘、端口、内存、mvn 等高频运维语句；</li>
 *   <li>无法识别时返回空计划，由对话模型正常回答（不猜测、不乱执行）。</li>
 * </ol>
 */
@Service
public class AgentPlanner {

    /** ```lang\n body ``` */
    private static final Pattern FENCE = Pattern.compile("```([A-Za-z0-9_+#\\-]*)[ \\t]*\\r?\\n([\\s\\S]*?)```");
    /** 代码块首行的落盘指令：// path: a/b/C.java */
    private static final Pattern PATH_DIRECTIVE =
            Pattern.compile("^\\s*(?://|#|--|/\\*)\\s*(?:path|file)\\s*[:：]\\s*(\\S+)\\s*(?:\\*/)?\\s*\\r?\\n?", Pattern.CASE_INSENSITIVE);
    /** 行内 mvn 命令 */
    private static final Pattern MVN = Pattern.compile("(mvn\\s+[^\\n`]+)");

    private static final int MAX_STEPS = 12;

    @Autowired private SshConnectionService sshService;

    /** 规划结果 */
    public static class Plan {
        public String title = "执行计划";
        public String summary = "";
        public List<Map<String, Object>> steps = new ArrayList<>();
        public String planner = "rule";
    }

    public Plan plan(JsonNode root) {
        Plan plan = new Plan();
        JsonNode ctx = root.path("context");
        String execTarget = text(ctx, "execTarget", "local");
        String rootDir = text(ctx, "root", System.getProperty("user.dir"));
        String mavenDir = text(ctx, "mavenDir", "");
        String javaHome = text(ctx, "javaHome", "");
        String dsId = text(ctx, "dsId", "");
        String db = text(ctx, "db", "");
        boolean allowWrite = ctx.path("allowWrite").asBoolean(false);

        // 1) 显式步骤
        if (root.has("steps") && root.get("steps").isArray() && root.get("steps").size() > 0) {
            plan.planner = "explicit";
            plan.title = "执行指定步骤";
            for (JsonNode s : root.get("steps")) {
                if (plan.steps.size() >= MAX_STEPS) break;
                Map<String, Object> step = normalizeStep(s, plan.steps.size() + 1);
                if (step != null) plan.steps.add(step);
            }
            plan.summary = "共 " + plan.steps.size() + " 个步骤";
            return plan;
        }

        String question = text(root, "question", "");
        String targetLabel = labelOf(execTarget);

        // 2) 围栏代码块
        Matcher m = FENCE.matcher(question);
        while (m.find() && plan.steps.size() < MAX_STEPS) {
            String lang = m.group(1) == null ? "" : m.group(1).toLowerCase();
            String body = m.group(2) == null ? "" : m.group(2);
            if (body.trim().isEmpty()) continue;

            String pathDirective = extractPath(body);
            if (pathDirective != null && isCodeLang(lang)) {
                if (allowWrite) {
                    plan.steps.add(step(plan.steps.size() + 1, "write", "写入文件",
                            pathDirective, "path", pathDirective, "content", stripDirective(body)));
                } else {
                    plan.steps.add(step(plan.steps.size() + 1, "skip", "生成代码（未开启写入）",
                            pathDirective, "path", pathDirective, "note",
                            "当前为只读模式，已生成代码但未写入磁盘。可在「权限」中切换为自动后重试。"));
                }
                continue;
            }

            if (isShellLang(lang)) {
                String type = execTarget.startsWith("ssh:") ? "ssh" : "exec";
                String cmd = body.trim();
                Map<String, Object> st = step(plan.steps.size() + 1, type,
                        type.equals("ssh") ? "SSH 命令" : "服务器命令",
                        firstLine(cmd), "cmd", cmd);
                st.put("cwd", rootDir);
                st.put("target", execTarget);
                st.put("targetLabel", targetLabel);
                plan.steps.add(st);
            } else if (isSqlLang(lang)) {
                Map<String, Object> st = step(plan.steps.size() + 1, "sql", "SQL 查询",
                        firstLine(body), "sql", body.trim());
                st.put("dsId", dsId);
                st.put("db", db);
                plan.steps.add(st);
            } else if ("maven".equals(lang) || "mvn".equals(lang)) {
                String cmd = body.trim();
                if (!cmd.startsWith("mvn")) cmd = "mvn " + cmd;
                Map<String, Object> st = step(plan.steps.size() + 1, "maven", "Maven 构建", cmd, "cmd", cmd);
                st.put("cwd", rootDir);
                st.put("mavenDir", mavenDir);
                st.put("javaHome", javaHome);
                plan.steps.add(st);
            }
        }

        // 3) 轻量意图推断
        if (plan.steps.isEmpty()) inferByKeyword(plan, question, execTarget, targetLabel, rootDir, mavenDir, javaHome);

        if (plan.steps.isEmpty()) {
            plan.summary = "";
            return plan;
        }
        plan.title = "执行计划 · " + plan.steps.size() + " 步";
        plan.summary = buildSummary(plan);
        return plan;
    }

    // ==================== 意图推断 ====================

    private void inferByKeyword(Plan plan, String q, String target, String targetLabel,
                                String rootDir, String mavenDir, String javaHome) {
        if (q == null || q.trim().isEmpty()) return;
        String text = q.toLowerCase();
        boolean remote = target.startsWith("ssh:");
        boolean windowsLocal = !remote && isWindows();

        Matcher mvn = MVN.matcher(q);
        if (mvn.find()) {
            String cmd = mvn.group(1).trim();
            Map<String, Object> st = step(plan.steps.size() + 1, "maven", "Maven 构建", cmd, "cmd", cmd);
            st.put("cwd", rootDir);
            st.put("mavenDir", mavenDir);
            st.put("javaHome", javaHome);
            st.put("inferred", true);
            plan.steps.add(st);
            return;
        }

        if (containsAny(text, "磁盘", "空间占用", "df -h", "disk")) {
            String cmd = remote ? "df -h"
                    : (windowsLocal ? "powershell -NoProfile -Command \"Get-PSDrive -PSProvider FileSystem | Select-Object Name,Used,Free\""
                    : "df -h");
            plan.steps.add(inferred(plan, remote, "查看磁盘空间", cmd, target, targetLabel, rootDir));
            return;
        }
        if (containsAny(text, "内存", "memory", "free -m")) {
            String cmd = remote ? "free -m"
                    : (windowsLocal ? "powershell -NoProfile -Command \"Get-CimInstance Win32_OperatingSystem | Select-Object TotalVisibleMemorySize,FreePhysicalMemory\""
                    : "free -m");
            plan.steps.add(inferred(plan, remote, "查看内存使用", cmd, target, targetLabel, rootDir));
            return;
        }
        if (containsAny(text, "端口", "监听", "port", "listen")) {
            String cmd = remote ? "ss -tlnp || netstat -tlnp"
                    : (windowsLocal ? "netstat -ano | findstr LISTENING" : "ss -tlnp || netstat -tlnp");
            plan.steps.add(inferred(plan, remote, "查看监听端口", cmd, target, targetLabel, rootDir));
            return;
        }
        if (containsAny(text, "进程", "process", "ps aux")) {
            String cmd = remote ? "ps aux --sort=-%cpu | head -15"
                    : (windowsLocal ? "tasklist | findstr /I java" : "ps aux --sort=-%cpu | head -15");
            plan.steps.add(inferred(plan, remote, "查看进程", cmd, target, targetLabel, rootDir));
        }
    }

    private Map<String, Object> inferred(Plan plan, boolean remote, String title, String cmd,
                                         String target, String targetLabel, String rootDir) {
        Map<String, Object> st = step(plan.steps.size() + 1, remote ? "ssh" : "exec", title, cmd, "cmd", cmd);
        st.put("cwd", rootDir);
        st.put("target", target);
        st.put("targetLabel", targetLabel);
        st.put("inferred", true);
        return st;
    }

    // ==================== 工具 ====================

    private Map<String, Object> step(int index, String type, String title, String detail, String k1, Object v1) {
        Map<String, Object> st = new LinkedHashMap<>();
        st.put("id", "s" + index);
        st.put("index", index);
        st.put("type", type);
        st.put("title", title);
        st.put("detail", truncate(detail, 240));
        st.put(k1, v1);
        st.put("status", "pending");
        return st;
    }

    private Map<String, Object> step(int index, String type, String title, String detail,
                                     String k1, Object v1, String k2, Object v2) {
        Map<String, Object> st = step(index, type, title, detail, k1, v1);
        st.put(k2, v2);
        return st;
    }

    /** 前端传入的显式步骤 → 规范化 */
    private Map<String, Object> normalizeStep(JsonNode s, int index) {
        String type = s.path("type").asText("");
        if (type.isEmpty()) return null;
        Map<String, Object> st = new LinkedHashMap<>();
        st.put("id", s.path("id").asText("s" + index));
        st.put("index", index);
        st.put("type", type);
        st.put("title", s.path("title").asText(defaultTitle(type)));
        String detail = s.path("detail").asText("");
        if (detail.isEmpty()) detail = s.path("cmd").asText(s.path("sql").asText(""));
        st.put("detail", truncate(detail, 240));
        copy(s, st, "cmd");
        copy(s, st, "cwd");
        copy(s, st, "target");
        copy(s, st, "targetLabel");
        copy(s, st, "server");
        copy(s, st, "dsId");
        copy(s, st, "db");
        copy(s, st, "sql");
        copy(s, st, "path");
        copy(s, st, "content");
        copy(s, st, "mavenDir");
        copy(s, st, "javaHome");
        st.put("status", "pending");
        return st;
    }

    private void copy(JsonNode src, Map<String, Object> dst, String key) {
        if (src.has(key) && !src.get(key).isNull()) dst.put(key, src.get(key).asText());
    }

    private String defaultTitle(String type) {
        switch (type) {
            case "ssh": return "SSH 命令";
            case "sql": return "SQL 查询";
            case "maven": return "Maven 构建";
            case "write": return "写入文件";
            case "read": return "读取文件";
            case "skip": return "未执行";
            default: return "服务器命令";
        }
    }

    private boolean isShellLang(String lang) {
        return containsAny(lang, "bash", "sh", "shell", "zsh", "console", "cmd", "bat", "powershell", "ps1", "terminal");
    }

    private boolean isSqlLang(String lang) {
        return containsAny(lang, "sql", "mysql", "postgres", "pgsql", "sqlite", "oracle");
    }

    private boolean isCodeLang(String lang) {
        return !lang.isEmpty() && !isShellLang(lang) && !isSqlLang(lang);
    }

    private String extractPath(String body) {
        Matcher m = PATH_DIRECTIVE.matcher(body);
        if (m.find()) return m.group(1).trim();
        return null;
    }

    private String stripDirective(String body) {
        Matcher m = PATH_DIRECTIVE.matcher(body);
        return m.find() ? body.substring(m.end()) : body;
    }

    private String firstLine(String s) {
        if (s == null) return "";
        int idx = s.indexOf('\n');
        String first = idx >= 0 ? s.substring(0, idx) : s;
        return truncate(first.trim(), 200);
    }

    private String buildSummary(Plan plan) {
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> st : plan.steps) {
            if (sb.length() > 0) sb.append(" → ");
            sb.append(st.get("title"));
        }
        return sb.toString();
    }

    private String labelOf(String target) {
        if (target == null || target.isEmpty() || "local".equals(target)) return "服务器本地";
        if (target.startsWith("ssh:")) {
            String id = target.substring(4);
            try {
                for (SshConnection c : sshService.list()) {
                    if (id.equals(c.getId())) {
                        return c.getName() == null || c.getName().isEmpty()
                                ? (c.getUsername() + "@" + c.getHost()) : c.getName();
                    }
                }
            } catch (Exception ignored) {}
            return "SSH 服务器";
        }
        return target;
    }

    private boolean containsAny(String text, String... keys) {
        if (text == null) return false;
        for (String k : keys) if (text.contains(k)) return true;
        return false;
    }

    private String text(JsonNode node, String key, String def) {
        if (node == null || node.isMissingNode()) return def;
        JsonNode v = node.get(key);
        if (v == null || v.isNull()) return def;
        String s = v.asText();
        return s == null || s.isEmpty() ? def : s;
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }
}
