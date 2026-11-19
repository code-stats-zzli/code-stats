package com.omni.business.assistance.workbench.agent.service;

import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 确定性意图编排器：把自然语言需求映射成真实工具步骤，不依赖模型输出 plan。
 *
 * <p>弱模型（1.5B）经常不遵守 plan 协议，直接编一段答案（例如臆造 API 名）。
 * 本类在调用模型之前，先用关键词识别常见的「能力类」问题，直接编排真实工具；
 * 执行结果回灌后可继续编排下一步（如先 conn 拿真实 dsId，再 sql 查库表），
 * 直到满足完成条件，再由真实结果生成答案。这构成了确定性的执行闭环。</p>
 */
@Service
public class AgentIntentPlanner {

    /** 编排结果 */
    public static class IntentPlan {
        public String intent = "";
        public String title = "";
        public List<Map<String, Object>> steps = new ArrayList<>();
        public boolean complete = false;
        public String answer = "";
    }

    private static final Pattern FENCE_SQL = Pattern.compile("```(?:sql|mysql|postgres|pgsql|sqlite|oracle)[ \\t]*\\r?\\n([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);
    private static final Pattern FENCE_SH = Pattern.compile("```(?:bash|sh|shell|zsh|console|cmd|powershell|ps1)[ \\t]*\\r?\\n([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);
    private static final Pattern DS_ID = Pattern.compile("id\\s*=\\s*([A-Za-z0-9_\\-]+)");
    private static final Pattern QUOTED = Pattern.compile("[「\"'《]([^」\"'》]{1,120})[」\"'》]");

    /**
     * 识别问题所属的能力意图。返回 null 表示不是能力类问题，交给模型正常对话。
     */
    public String detect(String question) {
        if (question == null || question.trim().isEmpty()) return null;
        String q = question.toLowerCase(Locale.ROOT);

        // 连接检查：优先于 conn / conntest / ssh，避免"列出连接并测试连通性"被 ssh 关键词抢走
        if (has(q, "检查连接", "检查所有连接", "测试连通", "逐个测试", "测试全部连接", "连接是否正常",
                "连接是否可用", "测试所有连接", "测试连接可用性", "检查连接状态")) return "conn_check";

        if (has(q, "api", "接口", "endpoint", "controller", "对外提供", "有哪些接口", "所有接口")) return "api";
        if (has(q, "库表", "表结构", "有哪些表", "有什么表", "所有表", "show tables", "数据表", "数据库表")) return "db_tables";
        if (has(q, "测试连接", "连接测试", "连接是否可用", "conn test")) return "conntest";
        if (has(q, "有哪些连接", "连接列表", "列出连接", "列出已配置", "数据源列表", "所有连接",
                "列出数据源", "ssh连接", "ssh 连接", "数据库连接", "已配置的连接")) return "conn";
        if (has(q, "系统信息", "系统状态", "服务器状态", "服务器信息", "磁盘", "内存", "cpu",
                "进程", "主机信息", "环境变量")) return "sysinfo";
        if (has(q, "项目结构", "目录结构", "梳理项目", "项目目录", "文件结构", "代码结构",
                "有哪些模块", "代码在哪")) return "project";
        if (has(q, "读取文件", "读文件", "查看文件", "打开文件", "文件内容", "读一下")) return "file_read";
        if (has(q, "搜索", "查找", "定位代码", "哪个类", "哪个文件", "在哪定义", "哪里有")) return "search";
        if (has(q, "编译", "构建", "打包", "mvn ", "maven", "clean package")) return "build";
        if (has(q, "查询", "执行sql", "执行 sql", "select ", "数据库查询", "查数据")) return "db_query";
        // SSH 意图必须带明确的"执行/远程"动词，不能只靠裸 "ssh"（否则"列出 SSH 连接"会被误判）
        if (has(q, "远程执行", "远程命令", "ssh 执行", "ssh执行", "通过ssh执行", "在服务器上执行",
                "ssh 上运行", "ssh运行")) return "ssh_cmd";
        if (has(q, "执行命令", "运行命令", "执行一下", "跑一下", "系统命令", "查看端口",
                "监听端口", "netstat", "进程列表")) return "exec_cmd";
        return null;
    }

    /**
     * 根据意图、上下文与已收集结果，编排下一批步骤（闭环的一步）。
     * gathered: 已成功执行的工具类型 -> 输出文本；用于决定下一步与避免重复执行。
     */
    public IntentPlan next(String intent, String question, Map<String, Object> ctx,
                           Map<String, String> gathered) {
        IntentPlan p = new IntentPlan();
        p.intent = intent;
        String root = str(ctx.get("root"));
        if (intent == null) return p;

        switch (intent) {
            case "api": {
                p.title = "读取项目 API 接口清单";
                if (gathered.containsKey("api")) {
                    done(p, "api", gathered.get("api"));
                } else {
                    p.steps.add(tool("api", "swag 扫描全部 API 接口", "keyword", keywordOf(question), "cwd", root));
                }
                break;
            }
            case "project": {
                p.title = "梳理项目结构";
                if (gathered.containsKey("tree")) {
                    done(p, "tree", gathered.get("tree"));
                } else {
                    p.steps.add(tool("tree", "列出项目目录树", "path", "", "depth", 4, "cwd", root));
                }
                break;
            }
            case "sysinfo": {
                p.title = "查看系统信息与状态";
                if (gathered.containsKey("sysinfo")) {
                    done(p, "sysinfo", gathered.get("sysinfo"));
                } else {
                    p.steps.add(tool("sysinfo", "读取服务器系统信息", "aspect", aspectOf(question), "cwd", root));
                }
                break;
            }
            case "conn": {
                p.title = "列出已配置连接";
                if (gathered.containsKey("conn")) {
                    done(p, "conn", gathered.get("conn"));
                } else {
                    p.steps.add(tool("conn", "列出数据库/SSH 连接"));
                }
                break;
            }
            case "conn_check": {
                p.title = "检查所有连接的连通性";
                // 已经测过至少一条 → 收敛（避免和逐条测试无限循环）
                if (gathered.containsKey("conntest")) {
                    p.complete = true;
                    p.answer = "【连接检查结果】\n\n" + gathered.get("conntest");
                    break;
                }
                // 还没拿连接清单 → 先 conn（真实 id 只能从这里来，严禁臆造）
                if (!gathered.containsKey("conn")) {
                    p.steps.add(tool("conn", "先获取真实的连接 id"));
                    break;
                }
                // 有清单了 → 对每一条真实 id 生成 conntest 步骤
                List<String> targets = allTargets(gathered.get("conn"));
                if (targets.isEmpty()) {
                    p.complete = true;
                    p.answer = "未发现已配置的数据库或 SSH 连接，请先在「连接」页添加。";
                    break;
                }
                for (String target : targets) {
                    p.steps.add(tool("conntest", "测试 " + target, "target", target));
                }
                break;
            }
            case "conntest": {
                p.title = "测试连接可用性";
                if (gathered.containsKey("conntest")) {
                    done(p, "conntest", gathered.get("conntest"));
                    break;
                }
                String target = targetOf(question);
                if (target.isEmpty() && gathered.containsKey("conn")) {
                    target = firstId(gathered.get("conn"), question);
                }
                if (!target.isEmpty()) {
                    p.steps.add(tool("conntest", "测试 " + target, "target", target));
                } else if (!gathered.containsKey("conn")) {
                    p.steps.add(tool("conn", "先获取真实连接 id"));
                } else {
                    done(p, "conntest", "未在问题或连接清单中找到可测试的目标（格式 db:<id> 或 ssh:<id>）");
                }
                break;
            }
            case "db_tables": {
                p.title = "查看数据库库表";
                if (gathered.containsKey("sql")) {
                    done(p, "sql", gathered.get("sql"));
                    break;
                }
                String dsId = dsIdOf(question);
                String db = dbOf(question, ctx, dsId);
                if (dsId.isEmpty() && gathered.containsKey("conn")) {
                    dsId = firstId(gathered.get("conn"), "数据库");
                }
                if (!dsId.isEmpty()) {
                    String sql = sqlForTables(ctx, dsId);
                    p.steps.add(tool("sql", "查询库表清单", "sql", sql, "dsId", dsId, "db", db));
                } else if (!gathered.containsKey("conn")) {
                    p.steps.add(tool("conn", "先获取真实数据源 id"));
                } else {
                    done(p, "sql", "未找到已配置的数据源 id，请先在「连接」页配置数据库");
                }
                break;
            }
            case "db_query": {
                p.title = "执行数据库查询";
                if (gathered.containsKey("sql")) {
                    done(p, "sql", gathered.get("sql"));
                    break;
                }
                String sql = firstFence(question, FENCE_SQL);
                if (sql.isEmpty()) sql = question.trim();
                String dsId = dsIdOf(question);
                String db = dbOf(question, ctx, dsId);
                if (dsId.isEmpty() && gathered.containsKey("conn")) dsId = firstId(gathered.get("conn"), "数据库");
                if (!dsId.isEmpty()) {
                    p.steps.add(tool("sql", "执行 SQL 查询", "sql", sql, "dsId", dsId, "db", db));
                } else if (!gathered.containsKey("conn")) {
                    p.steps.add(tool("conn", "先获取真实数据源 id"));
                } else {
                    done(p, "sql", "未找到已配置的数据源 id，请先在「连接」页配置数据库");
                }
                break;
            }
            case "ssh_cmd": {
                p.title = "SSH 远程执行";
                if (gathered.containsKey("ssh")) {
                    done(p, "ssh", gathered.get("ssh"));
                    break;
                }
                String cmd = firstFence(question, FENCE_SH);
                if (cmd.isEmpty()) cmd = afterKeyword(question, "执行", "运行", "ssh");
                String server = serverOf(question);
                if (server.isEmpty() && gathered.containsKey("conn")) server = firstId(gathered.get("conn"), "ssh");
                if (cmd.isEmpty()) cmd = "uname -a";
                if (!server.isEmpty()) {
                    p.steps.add(tool("ssh", "SSH 执行命令", "cmd", cmd, "server", server));
                } else if (!gathered.containsKey("conn")) {
                    p.steps.add(tool("conn", "先获取真实 SSH 连接 id"));
                } else {
                    done(p, "ssh", "未找到已配置的 SSH id，请先在「连接」页配置 SSH");
                }
                break;
            }
            case "file_read": {
                p.title = "读取项目文件";
                if (gathered.containsKey("read") || gathered.containsKey("readmany")) {
                    done(p, "read", gathered.containsKey("readmany") ? gathered.get("readmany") : gathered.get("read"));
                } else {
                    String path = firstQuoted(question);
                    if (path.isEmpty()) path = pathAfterKeyword(question);
                    if (path.isEmpty()) {
                        // 没给路径 → 先看目录树
                        if (gathered.containsKey("tree")) {
                            done(p, "tree", gathered.get("tree"));
                        } else {
                            p.steps.add(tool("tree", "先列出目录以便选择文件", "path", "", "depth", 4, "cwd", root));
                        }
                    } else if (path.indexOf(',') > 0) {
                        p.steps.add(tool("readmany", "读取多个文件", "paths", path, "cwd", root));
                    } else {
                        p.steps.add(tool("read", "读取文件 " + path, "path", path, "cwd", root));
                    }
                }
                break;
            }
            case "search": {
                p.title = "搜索项目代码";
                if (gathered.containsKey("search")) {
                    done(p, "search", gathered.get("search"));
                } else {
                    String kw = firstQuoted(question);
                    if (kw.isEmpty()) kw = searchKeyword(question);
                    if (kw.isEmpty()) kw = question.trim();
                    p.steps.add(tool("search", "搜索 " + kw, "keyword", kw, "cwd", root));
                }
                break;
            }
            case "build": {
                p.title = "Maven 构建";
                if (gathered.containsKey("maven")) {
                    done(p, "maven", gathered.get("maven"));
                } else {
                    String cmd = firstFence(question, FENCE_SH);
                    if (cmd.isEmpty()) {
                        Matcher m = Pattern.compile("(mvn\\s+[^\\n，。]+)").matcher(question);
                        cmd = m.find() ? m.group(1).trim() : "clean package -DskipTests";
                    }
                    p.steps.add(tool("maven", "Maven " + cmd, "cmd", cmd, "cwd", root,
                            "mavenDir", str(ctx.get("mavenDir")), "javaHome", str(ctx.get("javaHome"))));
                }
                break;
            }
            case "exec_cmd": {
                p.title = "执行服务器命令";
                if (gathered.containsKey("exec")) {
                    done(p, "exec", gathered.get("exec"));
                } else {
                    String cmd = firstFence(question, FENCE_SH);
                    if (cmd.isEmpty()) cmd = afterKeyword(question, "执行", "运行", "跑一下", "查看端口");
                    if (cmd.isEmpty()) cmd = question.trim();
                    p.steps.add(tool("exec", "执行命令", "cmd", cmd, "cwd", root));
                }
                break;
            }
            default:
                break;
        }
        return p;
    }

    /** 用真实工具结果生成"有依据"的最终答案，绝不臆造接口名/类名 */
    public String groundedAnswer(String intent, String question, Map<String, String> gathered) {
        StringBuilder sb = new StringBuilder();
        String data = "";
        for (Map.Entry<String, String> e : gathered.entrySet()) {
            if (e.getValue() != null && !e.getValue().trim().isEmpty()) {
                data = e.getValue();
                break;
            }
        }
        if (data.isEmpty()) return "已执行工具，但未返回有效数据。请检查配置或换一种问法。";
        String label = titleOfIntent(intent);
        sb.append("根据工具读取的真实数据，").append(label).append("如下：\n\n");
        sb.append(data);
        return sb.toString();
    }

    // ==================== 内部工具 ====================

    private void done(IntentPlan p, String type, String data) {
        p.complete = true;
        p.answer = groundedAnswer(p.intent, "", oneMap(type, data));
    }

    private static Map<String, String> oneMap(String k, String v) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(k, v);
        return m;
    }

    private static Map<String, Object> tool(String type, String title, Object... kv) {
        Map<String, Object> st = new LinkedHashMap<>();
        st.put("type", type);
        st.put("title", title);
        st.put("detail", title);
        for (int i = 0; i + 1 < kv.length; i += 2) st.put(String.valueOf(kv[i]), kv[i + 1]);
        st.put("status", "pending");
        return st;
    }

    private static String titleOfIntent(String intent) {
        if (intent == null) return "结果";
        switch (intent) {
            case "api": return "项目 API 接口清单";
            case "project": return "项目结构";
            case "sysinfo": return "系统信息与状态";
            case "conn": return "已配置连接";
            case "conntest": return "连接测试结果";
            case "db_tables": return "数据库库表";
            case "db_query": return "数据库查询结果";
            case "ssh_cmd": return "SSH 执行结果";
            case "file_read": return "文件内容";
            case "search": return "搜索结果";
            case "build": return "构建结果";
            case "exec_cmd": return "命令执行结果";
            default: return "结果";
        }
    }

    private static boolean has(String text, String... keys) {
        for (String k : keys) if (text.contains(k.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    private static String aspectOf(String q) {
        if (has(q, "磁盘", "空间", "disk")) return "disk";
        if (has(q, "内存", "memory", "堆")) return "memory";
        if (has(q, "进程", "process")) return "process";
        if (has(q, "网络", "network", "ip")) return "network";
        if (has(q, "环境", "env")) return "env";
        if (has(q, "java", "jdk", "构建环境")) return "java";
        return "overview";
    }

    private static String sqlForTables(Map<String, Object> ctx, String dsId) {
        String dbType = "";
        Object dbs = ctx.get("databases");
        if (dbs instanceof List) {
            for (Object o : (List<?>) dbs) {
                if (o instanceof Map && dsId.equals(str(((Map<?, ?>) o).get("id")))) {
                    dbType = str(((Map<?, ?>) o).get("dbType")).toLowerCase(Locale.ROOT);
                    break;
                }
            }
        }
        if (dbType.contains("postgres") || dbType.contains("pg")) {
            return "SELECT table_name FROM information_schema.tables WHERE table_schema='public' ORDER BY table_name";
        }
        if (dbType.contains("sqlite")) {
            return "SELECT name FROM sqlite_master WHERE type='table' ORDER BY name";
        }
        if (dbType.contains("oracle")) {
            return "SELECT table_name FROM user_tables ORDER BY table_name";
        }
        return "SHOW TABLES";
    }

    private static String firstFence(String text, Pattern p) {
        Matcher m = p.matcher(text == null ? "" : text);
        return m.find() ? m.group(1).trim() : "";
    }

    private static String firstQuoted(String text) {
        Matcher m = QUOTED.matcher(text == null ? "" : text);
        return m.find() ? m.group(1).trim() : "";
    }

    private static String afterKeyword(String text, String... keys) {
        if (text == null) return "";
        for (String k : keys) {
            int i = text.indexOf(k);
            if (i >= 0) {
                String rest = text.substring(i + k.length()).replaceFirst("^[:：\\s]*", "").trim();
                if (!rest.isEmpty()) return rest;
            }
        }
        return "";
    }

    private static String pathAfterKeyword(String text) {
        String s = afterKeyword(text, "读取文件", "读文件", "查看文件", "打开文件", "文件内容", "读一下");
        return s.replaceFirst("^(的|下|一下)+", "").trim();
    }

    private static String searchKeyword(String text) {
        return afterKeyword(text, "搜索", "查找", "定位代码", "哪个类", "哪个文件", "在哪定义", "哪里有")
                .replaceFirst("^(关于|一下|的)+", "").trim();
    }

    private static String dsIdOf(String text) {
        Matcher m = Pattern.compile("(?:dsId|数据源|datasource)\\s*[:：=]?\\s*([A-Za-z0-9_\\-]+)", Pattern.CASE_INSENSITIVE)
                .matcher(text == null ? "" : text);
        return m.find() ? m.group(1) : "";
    }

    private static String serverOf(String text) {
        Matcher m = Pattern.compile("(?:server|ssh)\\s*[:：=]\\s*([A-Za-z0-9_\\-]+)", Pattern.CASE_INSENSITIVE)
                .matcher(text == null ? "" : text);
        return m.find() ? m.group(1) : "";
    }

    private static String targetOf(String text) {
        Matcher m = Pattern.compile("((?:db|ssh)\\s*:\\s*[A-Za-z0-9_\\-]+)", Pattern.CASE_INSENSITIVE)
                .matcher(text == null ? "" : text);
        return m.find() ? m.group(1).replaceAll("\\s", "") : "";
    }

    private static String keywordOf(String text) {
        String s = firstQuoted(text);
        return s;
    }

    private static String dbOf(String text, Map<String, Object> ctx, String dsId) {
        Matcher m = Pattern.compile("(?:db|数据库|库)\\s*[:：=]\\s*([A-Za-z0-9_\\-]+)", Pattern.CASE_INSENSITIVE)
                .matcher(text == null ? "" : text);
        if (m.find()) return m.group(1);
        Object dbs = ctx.get("databases");
        if (dbs instanceof List && !dsId.isEmpty()) {
            for (Object o : (List<?>) dbs) {
                if (o instanceof Map && dsId.equals(str(((Map<?, ?>) o).get("id")))) {
                    return str(((Map<?, ?>) o).get("databaseName"));
                }
            }
        }
        return "";
    }

    /** 从 conn 工具输出里提取全部 id，按段落生成 ssh:/db: 目标（用于逐条测试闭环） */
    private static List<String> allTargets(String connText) {
        List<String> out = new ArrayList<>();
        if (connText == null) return out;
        Matcher m = DS_ID.matcher(connText);
        while (m.find()) {
            int pos = m.start();
            String id = m.group(1);
            // 取最近的段落标题判断该 id 属于 SSH 还是数据库段（避免把数据库 id 当 ssh —— 本次 bug 的反面）
            int lastSsh = connText.lastIndexOf("SSH 连接", pos);
            int lastDb = connText.lastIndexOf("数据库连接", pos);
            boolean isDb = lastDb > lastSsh;
            out.add((isDb ? "db:" : "ssh:") + id);
        }
        return out;
    }

    /** 从 conn 工具输出里挑第一个匹配意图的 id */
    private static String firstId(String connText, String hint) {
        Matcher m = DS_ID.matcher(connText == null ? "" : connText);
        String first = "";
        while (m.find()) {
            String id = m.group(1);
            if (first.isEmpty()) first = id;
            String lower = hint.toLowerCase(Locale.ROOT);
            if (id.toLowerCase(Locale.ROOT).contains(lower)) return id;
        }
        return first;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
