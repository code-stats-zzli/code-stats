package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模型计划解析与校验（L3：模型为主，规则为兜底）。
 *
 * <p>模型按协议输出 ```plan 围栏 JSON。本类负责容错解析、补齐字段、校验真实资源 id、
 * 套用权限策略，并把带 {@code // path:} 的代码块内容挂到 write 步骤上。</p>
 *
 * <p>任何不合法的步骤都会被转成 skip，而不是丢弃，保证用户看得见模型的意图。</p>
 */
@Service
public class AgentPlanParser {

    private static final Pattern PLAN_FENCE =
            Pattern.compile("```plan[ \\t]*\\r?\\n([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANY_FENCE =
            Pattern.compile("```([A-Za-z0-9_+#\\-]*)[ \\t]*\\r?\\n([\\s\\S]*?)```");
    private static final Pattern PATH_DIRECTIVE =
            Pattern.compile("^\\s*(?://|#|--|/\\*)\\s*(?:path|file)\\s*[:：]\\s*(\\S+)\\s*(?:\\*/)?\\s*\\r?\\n?",
                    Pattern.CASE_INSENSITIVE);

    private static final Set<String> ALLOWED_TYPES = new HashSet<>(Arrays.asList(
            "exec", "ssh", "sql", "maven", "read", "write",
            "tree", "search", "readmany", "sysinfo", "conn", "conntest", "api"));

    private static final int MAX_STEPS = 12;

    private final ObjectMapper mapper = new ObjectMapper()
            .configure(JsonParser.Feature.ALLOW_COMMENTS, true)
            .configure(JsonParser.Feature.ALLOW_SINGLE_QUOTES, true)
            .configure(JsonParser.Feature.ALLOW_TRAILING_COMMA, true);

    @Autowired private WbStore store;

    /** 解析结果 */
    public static class Result {
        public String title = "Agent 执行计划";
        public List<Map<String, Object>> steps = new ArrayList<>();
        public String answer = "";
        public boolean hasPlan = false;
    }

    /**
     * @param text 模型原始回复
     * @param ctx  AgentContextService.build() 的结果
     */
    public Result parse(String text, Map<String, Object> ctx) {
        Result r = new Result();
        if (text == null) return r;

        Matcher pm = PLAN_FENCE.matcher(text);
        if (!pm.find()) {
            r.answer = text.trim();
            return r;
        }

        r.hasPlan = true;
        String json = pm.group(1).trim();
        String title = text.substring(0, pm.start()).trim();
        if (!title.isEmpty() && title.length() < 80) r.title = title.replace('#', ' ').trim();

        JsonNode root = readJson(json);
        if (root == null) {
            r.hasPlan = false;
            r.answer = text.trim();
            return r;
        }
        if (root.has("title") && !root.path("title").asText("").trim().isEmpty()) {
            r.title = root.path("title").asText().trim();
        }

        Map<String, String> codeByPath = collectCodeFiles(text, pm.end());

        JsonNode steps = root.get("steps");
        if (steps != null && steps.isArray()) {
            int i = 0;
            for (JsonNode s : steps) {
                if (i >= MAX_STEPS) break;
                Map<String, Object> step = normalize(s, i + 1, ctx, codeByPath);
                if (step != null) r.steps.add(step);
                i++;
            }
        }

        String remaining = text.substring(0, pm.start()) + text.substring(pm.end());
        r.answer = remaining.trim();
        return r;
    }

    /** 去掉 plan 围栏后的纯文本回答 */
    public String stripPlan(String text) {
        if (text == null) return "";
        return PLAN_FENCE.matcher(text).replaceAll("").trim();
    }

    // ==================== 步骤规范化 ====================

    private Map<String, Object> normalize(JsonNode s, int index, Map<String, Object> ctx,
                                          Map<String, String> codeByPath) {
        String type = s.path("type").asText("").trim().toLowerCase();
        String title = firstNonEmpty(s.path("title").asText(""), defaultTitle(type));
        String detail = firstNonEmpty(s.path("detail").asText(""),
                firstNonEmpty(s.path("cmd").asText(""), s.path("sql").asText(""), s.path("path").asText("")));

        Map<String, Object> st = new LinkedHashMap<>();
        st.put("id", "s" + index);
        st.put("index", index);
        st.put("type", type);
        st.put("title", title);
        st.put("detail", truncate(detail, 240));
        st.put("status", "pending");

        String root = str(ctx.get("root"));
        String mavenDir = str(ctx.get("mavenDir"));
        String javaHome = str(ctx.get("javaHome"));
        boolean allowWrite = Boolean.TRUE.equals(ctx.get("allowWrite"));
        String execTarget = str(ctx.get("execTarget"));

        // 未知类型 → skip
        if (!ALLOWED_TYPES.contains(type)) {
            return skip(st, "不支持的工具类型：" + type);
        }

        // 目标按步骤自身字段决定：sql 必须给出合法 dsId，ssh 必须给出合法 server。
        // 不再因为配置里残留的 db: 目标硬拦截 shell 步骤，避免误伤模型自动规划。

        String cmd = s.path("cmd").asText("");
        String sql = s.path("sql").asText("");
        String path = s.path("path").asText("");
        String server = s.path("server").asText("");
        String dsId = s.path("dsId").asText("");

        switch (type) {
            case "exec":
                if (cmd.trim().isEmpty()) return skip(st, "模型未给出命令");
                String danger = store.checkDangerous(cmd);
                if (danger != null) return skip(st, "已拦截高危命令：" + danger);
                st.put("cmd", cmd);
                st.put("cwd", firstNonEmpty(s.path("cwd").asText(""), root));
                if (s.has("timeout")) st.put("timeout", s.path("timeout").asInt(180));
                break;

            case "ssh":
                if (cmd.trim().isEmpty()) return skip(st, "模型未给出命令");
                if (server.isEmpty()) server = execTarget.startsWith("ssh:") ? execTarget.substring(4) : "";
                if (server.isEmpty() || !hasId(ctx.get("ssh"), server)) {
                    return skip(st, "未找到 id 为 " + server + " 的 SSH 连接，请先在「连接」页保存");
                }
                st.put("cmd", cmd);
                st.put("server", server);
                st.put("target", "ssh:" + server);
                break;

            case "sql":
                if (sql.trim().isEmpty()) return skip(st, "模型未给出 SQL");
                if (dsId.isEmpty()) dsId = execTarget.startsWith("db:") ? execTarget.substring(3) : "";
                if (dsId.isEmpty() || !hasId(ctx.get("databases"), dsId)) {
                    return skip(st, "未找到 id 为 " + dsId + " 的数据源，请先在「连接」页保存");
                }
                st.put("sql", sql);
                st.put("dsId", dsId);
                st.put("db", firstNonEmpty(s.path("db").asText(""), dbName(ctx.get("databases"), dsId)));
                break;

            case "maven":
                if (!cmd.trim().startsWith("mvn")) cmd = "mvn " + cmd.trim();
                if (cmd.trim().equals("mvn")) cmd = "mvn -v";
                st.put("cmd", cmd);
                st.put("cwd", firstNonEmpty(s.path("cwd").asText(""), root));
                st.put("mavenDir", firstNonEmpty(s.path("mavenDir").asText(""), mavenDir));
                st.put("javaHome", firstNonEmpty(s.path("javaHome").asText(""), javaHome));
                st.put("timeout", s.has("timeout") ? s.path("timeout").asInt(600) : 600);
                break;

            case "read":
                if (path.trim().isEmpty()) return skip(st, "模型未给出文件路径");
                if (path.contains("..")) return skip(st, "路径包含非法片段");
                st.put("path", path);
                st.put("cwd", root);
                break;

            case "write":
                if (path.trim().isEmpty()) return skip(st, "模型未给出文件路径");
                if (path.contains("..")) return skip(st, "路径包含非法片段");
                String content = s.path("content").asText("");
                if (content.isEmpty()) content = codeByPath.get(normalizePath(path));
                if (!allowWrite) {
                    return skip(st, "当前为只读模式，代码已生成但未写入磁盘。可在输入框工具条把「权限」切为自动后重试。");
                }
                if (content.isEmpty()) return skip(st, "未找到该文件的内容代码块（首行写 // path: " + path + "）");
                st.put("path", path);
                st.put("content", content);
                break;

            // ============ 新增能力（只读，无写入风险）============
            case "tree":
                st.put("path", path.isEmpty() ? "" : path);
                st.put("depth", s.path("depth").asInt(3));
                st.put("cwd", root);
                if (!path.isEmpty() && path.contains("..")) return skip(st, "路径包含非法片段");
                break;

            case "search":
                String keyword = firstNonEmpty(s.path("keyword").asText(""), s.path("query").asText(""));
                if (keyword.isEmpty()) return skip(st, "模型未给出搜索关键字");
                st.put("keyword", keyword);
                st.put("path", s.path("path").asText(""));
                st.put("ext", s.path("ext").asText(""));
                st.put("cwd", root);
                break;

            case "readmany":
                String paths = firstNonEmpty(s.path("paths").asText(""), path);
                if (paths.isEmpty()) return skip(st, "模型未给出文件路径");
                if (paths.contains("..")) return skip(st, "路径包含非法片段");
                st.put("paths", paths);
                st.put("cwd", root);
                break;

            case "sysinfo":
                st.put("aspect", firstNonEmpty(s.path("aspect").asText(""), "overview"));
                st.put("cwd", root);
                break;

            case "conn":
                // 列出全部 SSH / 数据库连接，无参数
                break;

            case "conntest":
                String target = firstNonEmpty(s.path("target").asText(""), server.isEmpty() ? "" : ("ssh:" + server));
                if (target.isEmpty()) return skip(st, "模型未给出连接目标（ssh:<id> 或 db:<id>）");
                st.put("target", target);
                break;

            case "api":
                st.put("keyword", s.path("keyword").asText(""));
                st.put("cwd", root);
                break;

            default:
                break;
        }
        return st;
    }

    private Map<String, Object> skip(Map<String, Object> base, String note) {
        base.put("type", "skip");
        base.put("status", "pending");
        base.put("note", note);
        base.put("detail", note);
        return base;
    }

    // ==================== 代码块与工具 ====================

    /** 收集模型在 plan 之后输出的带 // path: 指令的代码块 */
    private Map<String, String> collectCodeFiles(String text, int from) {
        Map<String, String> map = new LinkedHashMap<>();
        if (from >= text.length()) return map;
        Matcher m = ANY_FENCE.matcher(text.substring(from));
        while (m.find()) {
            String body = m.group(2);
            Matcher pm = PATH_DIRECTIVE.matcher(body);
            if (pm.find()) {
                map.put(normalizePath(pm.group(1)), body.substring(pm.end()));
            }
        }
        return map;
    }

    private JsonNode readJson(String json) {
        String fixed = json.replace("\u201c", "\"").replace("\u201d", "\"")
                .replaceAll(",\\s*([}\\]])", "$1");
        try {
            return mapper.readTree(fixed);
        } catch (Exception ignored) {}
        int start = fixed.indexOf('{');
        int end = fixed.lastIndexOf('}');
        if (start >= 0 && end > start) {
            try {
                return mapper.readTree(fixed.substring(start, end + 1));
            } catch (Exception ignored2) {}
        }
        return null;
    }

    private static boolean hasId(Object listObj, String id) {
        if (!(listObj instanceof List)) return false;
        for (Object o : (List<?>) listObj) {
            if (!(o instanceof Map)) continue;
            if (id.equals(String.valueOf(((Map<?, ?>) o).get("id")))) return true;
        }
        return false;
    }

    private static String dbName(Object listObj, String id) {
        if (!(listObj instanceof List)) return "";
        for (Object o : (List<?>) listObj) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) o;
            if (id.equals(String.valueOf(m.get("id")))) {
                Object n = m.get("databaseName");
                return n == null ? "" : String.valueOf(n);
            }
        }
        return "";
    }

    private static String normalizePath(String p) {
        return p == null ? "" : p.trim().replace('\\', '/').replaceFirst("^\\./", "");
    }

    /** 每步预估耗时，供前端显示 ETA */
    public static int estimateMs(String type) {
        if (type == null) return 5000;
        switch (type) {
            case "maven": return 90000;
            case "ssh": return 15000;
            case "exec": return 10000;
            case "sql": return 5000;
            case "write": return 3000;
            case "read": return 2000;
            case "tree": return 3000;
            case "search": return 6000;
            case "readmany": return 4000;
            case "sysinfo": return 6000;
            case "conn": return 4000;
            case "conntest": return 15000;
            case "api": return 8000;
            case "skip": return 0;
            default: return 5000;
        }
    }

    private static String defaultTitle(String type) {
        if (type == null) return "执行步骤";
        switch (type) {
            case "ssh": return "SSH 命令";
            case "sql": return "SQL 查询";
            case "maven": return "Maven 构建";
            case "read": return "读取文件";
            case "write": return "写入代码";
            case "tree": return "查看项目目录";
            case "search": return "搜索项目代码";
            case "readmany": return "读取项目文件";
            case "sysinfo": return "查看系统信息";
            case "conn": return "列出连接";
            case "conntest": return "测试连接";
            case "api": return "查看项目API";
            default: return "服务器命令";
        }
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }
}
