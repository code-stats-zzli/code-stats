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
        /** 非空：需要用模型基于真实表清单生成 SQL（值是原始问题） */
        public String sqlGen = "";
        public String dsId = "";
        public String db = "";
    }

    private static final Pattern FENCE_SQL = Pattern.compile("```(?:sql|mysql|postgres|pgsql|sqlite|oracle)[ \\t]*\\r?\\n([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);
    private static final Pattern FENCE_SH = Pattern.compile("```(?:bash|sh|shell|zsh|console|cmd|powershell|ps1)[ \\t]*\\r?\\n([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);
    private static final Pattern DS_ID = Pattern.compile("id\\s*=\\s*([A-Za-z0-9_\\-]+)");
    private static final Pattern QUOTED = Pattern.compile("[「\"'《]([^」\"'》]{1,120})[」\"'》]");
    /** SQL 动词（必须跟空白+参数，避免把 "desc" 这类词误判） */
    private static final Pattern SQL_VERB = Pattern.compile(
            "(?i)\\b(select|insert|update|delete|show|describe|desc|explain|with)\\b\\s+\\S");
    private static final Pattern SQL_START = Pattern.compile(
            "(?i)^\\s*(select|insert|update|delete|show|describe|desc|explain|with)\\b\\s+\\S");
    /**
     * 数据名词 + 查询动词：用于识别"用自然语言问数据"（此时应让模型写 SQL）。
     * 注意不能用单字"行/条"——"执行""条件"都含这些字，会把开发指令误判成查库。
     */
    private static final String[] DATA_NOUNS = {"数据库", "数据", "库", "表", "记录", "字段", "行数"};
    private static final String[] QUERY_VERBS = {"查询", "查一下", "查查", "查看", "统计", "多少", "几条",
            "列出", "列一下", "有哪些", "给我", "看看", "前10", "前 10"};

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
        // 数据库查询：必须是"真的有 SQL"或"用自然语言问数据"，
        // 不能因为出现"查询/sql"就把整句中文当 SQL 发给数据库（会得到语法错误）
        if (hasSqlStatement(q) || (hasAny(q, QUERY_VERBS) && hasAny(q, DATA_NOUNS))) return "db_query";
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
                // 真实 id 直接来自服务端连接配置（ctx），不解析文本、更不猜
                List<String> targets = targetsFromCtx(ctx);
                if (targets.isEmpty()) targets = allTargets(gathered.get("conn"));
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
                if (target.isEmpty()) target = soleTarget(question, ctx);
                if (!target.isEmpty()) {
                    p.steps.add(tool("conntest", "测试 " + target, "target", target));
                } else {
                    p.complete = true;
                    p.answer = "无法确定要测试哪一条连接，请指定目标（格式 db:<id> 或 ssh:<id>）。\n\n"
                            + connectionBrief(ctx);
                }
                break;
            }
            case "db_tables": {
                p.title = "查看数据库库表";
                if (gathered.containsKey("sql")) {
                    done(p, "sql", gathered.get("sql"));
                    p.answer = p.answer + multiDbHint(ctx);
                    break;
                }
                String dsId = dbDsId(question, ctx);
                String db = dbOf(question, ctx, dsId);
                if (!dsId.isEmpty()) {
                    String sql = sqlForTables(ctx, dsId);
                    String label = dbLabel(ctx, dsId);
                    p.steps.add(tool("sql", "查询库表清单" + (label.isEmpty() ? "" : "（" + label + "）"),
                            "sql", sql, "dsId", dsId, "db", db));
                } else {
                    // 没有任何数据库数据源：直接说清楚 + 给出可执行下一步，绝不拿 SSH id 去试
                    p.complete = true;
                    p.answer = noDbAnswer(ctx, gathered.get("conn"), "数据库库表");
                }
                break;
            }
            case "db_query": {
                p.title = "执行数据库查询";
                if (gathered.containsKey("sql")) {
                    done(p, "sql", gathered.get("sql"));
                    p.answer = p.answer + multiDbHint(ctx);
                    break;
                }
                String dsId = dbDsId(question, ctx);
                if (dsId.isEmpty()) {
                    p.complete = true;
                    p.answer = noDbAnswer(ctx, gathered.get("conn"), "数据库查询");
                    break;
                }
                String db = dbOf(question, ctx, dsId);
                String label = dbLabel(ctx, dsId);
                String tail = label.isEmpty() ? "" : "（" + label + "）";
                String sql = extractSql(question);
                if (sql.isEmpty()) {
                    // 用户没写 SQL → 先拿真实表清单，再让模型写（"说人话查数据"的正常用法）
                    if (!gathered.containsKey("sql_tables")) {
                        p.steps.add(tool("sql", "读取表清单" + tail,
                                "sql", sqlForTables(ctx, dsId), "dsId", dsId, "db", db,
                                "gatherAs", "sql_tables"));
                    } else {
                        p.sqlGen = question;
                        p.dsId = dsId;
                        p.db = db;
                    }
                    break;
                }
                p.steps.add(tool("sql", "执行 SQL 查询" + tail, "sql", sql, "dsId", dsId, "db", db));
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
                if (cmd.isEmpty()) cmd = "uname -a";
                // SSH 的 id 只从真实 SSH 配置里取，绝不挪用数据库 id
                String server = serverOf(question);
                if (!hasId(ctx.get("ssh"), server)) server = firstIdOf(ctx.get("ssh"));
                if (!server.isEmpty()) {
                    p.steps.add(tool("ssh", "SSH 执行命令", "cmd", cmd, "server", server));
                } else {
                    p.complete = true;
                    p.answer = "没有可用的 SSH 连接，无法远程执行。请先在「连接」页添加 SSH 连接。\n\n"
                            + connectionBrief(ctx);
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

    private static boolean hasAny(String text, String[] keys) {
        for (String k : keys) if (text.contains(k)) return true;
        return false;
    }

    /** 问题里是否真的带了 SQL（有动词 + 参数，或代码围栏） */
    private static boolean hasSqlStatement(String q) {
        if (q == null || q.isEmpty()) return false;
        if (FENCE_SQL.matcher(q).find()) return true;
        return SQL_VERB.matcher(q).find();
    }

    /**
     * 从问题里提取可直接执行的 SQL；提取不到就返回空（交由模型生成，绝不把整句中文当 SQL）。
     */
    private static String extractSql(String text) {
        if (text == null) return "";
        String fenced = firstFence(text, FENCE_SQL);
        if (!fenced.isEmpty()) return fenced;
        String t = text.trim();
        // 整段就是一条 SQL
        if (SQL_START.matcher(t).find()) return t;
        // 句子里夹着 SQL：从动词处截断（"执行一下 select ..." → "select ..."）
        String best = "";
        for (String line : t.split("[\\r\\n]+")) {
            String one = fromVerb(line);
            if (!one.isEmpty() && one.length() > best.length()) best = one;
        }
        return best;
    }

    /** 从一行文本里从 SQL 动词处截取（找不到返回空） */
    private static String fromVerb(String line) {
        if (line == null) return "";
        Matcher m = SQL_VERB.matcher(line);
        if (!m.find()) return "";
        return line.substring(m.start()).trim();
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

    /** 从 conn 工具输出里提取全部 id，按段落生成 ssh:/db: 目标（ctx 不可用时的兜底） */
    private static List<String> allTargets(String connText) {
        List<String> out = new ArrayList<>();
        if (connText == null) return out;
        Matcher m = DS_ID.matcher(connText);
        while (m.find()) {
            int pos = m.start();
            String id = m.group(1);
            // 取最近的段落标题判断该 id 属于 SSH 还是数据库段
            int lastSsh = connText.lastIndexOf("SSH 连接", pos);
            int lastDb = connText.lastIndexOf("数据库连接", pos);
            boolean isDb = lastDb > lastSsh;
            out.add((isDb ? "db:" : "ssh:") + id);
        }
        return out;
    }

    /**
     * 数据源 id 的唯一可信来源：服务端连接配置（ctx.databases）。
     *
     * <p>问题里显式写了 dsId 时，也必须能在真实配置里找到才采用，避免把臆造 id 送给 sql 工具。
     * 找不到就返回空，由调用方给出「未配置数据库」的明确回答，而不是拿 SSH 的 id 去撞。</p>
     */
    private static String dbDsId(String question, Map<String, Object> ctx) {
        String asked = dsIdOf(question);
        if (hasId(ctx.get("databases"), asked)) return asked;
        return firstIdOf(ctx.get("databases"));
    }

    /** 真实连接清单（db 在前），用于「没有可用连接」时给用户看现状 */
    @SuppressWarnings("unchecked")
    private static String connectionBrief(Map<String, Object> ctx) {
        StringBuilder sb = new StringBuilder("当前已保存的连接：\n");
        Object dbs = ctx.get("databases");
        int dbCount = 0;
        if (dbs instanceof List) {
            sb.append("【数据库连接】\n");
            for (Object o : (List<?>) dbs) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) o;
                sb.append("- id=").append(str(m.get("id"))).append("  ").append(str(m.get("name")))
                        .append("  ").append(str(m.get("dbType"))).append("  ")
                        .append(str(m.get("host"))).append(":").append(str(m.get("port")))
                        .append("/").append(str(m.get("databaseName"))).append('\n');
                dbCount++;
            }
            if (dbCount == 0) sb.append("- 暂无\n");
        }
        Object ssh = ctx.get("ssh");
        int sshCount = 0;
        if (ssh instanceof List) {
            sb.append("【SSH 连接】\n");
            for (Object o : (List<?>) ssh) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) o;
                sb.append("- id=").append(str(m.get("id"))).append("  ").append(str(m.get("name")))
                        .append("  ").append(str(m.get("username"))).append("@")
                        .append(str(m.get("host"))).append(":").append(str(m.get("port"))).append('\n');
                sshCount++;
            }
            if (sshCount == 0) sb.append("- 暂无\n");
        }
        return sb.toString();
    }

    /** 没有数据库数据源时的明确回答：说明现状 + 可执行下一步（不再默默重试） */
    private static String noDbAnswer(Map<String, Object> ctx, String connText, String what) {
        StringBuilder sb = new StringBuilder();
        sb.append("无法执行「").append(what).append("」：当前没有已保存的数据库数据源。\n\n");
        sb.append(connectionBrief(ctx));
        if (connText != null && !connText.trim().isEmpty()) {
            sb.append("\n连接工具读到的真实清单：\n").append(connText.trim()).append('\n');
        }
        sb.append("\n下一步：到「连接」页添加 MySQL/PostgreSQL 等数据源（含 host、端口、库名、账号密码），")
                .append("保存后再问一次；SSH 连接不能用于数据库查询。");
        return sb.toString();
    }

    /** 问题里指明了"数据库"或"ssh"且该类别只有一条连接时，直接用它 */
    private static String soleTarget(String question, Map<String, Object> ctx) {
        String q = question == null ? "" : question.toLowerCase(Locale.ROOT);
        boolean askDb = has(q, "数据库", "db", "mysql", "postgres", "mysql", "库表");
        boolean askSsh = has(q, "ssh", "远程");
        Object dbs = ctx.get("databases");
        Object ssh = ctx.get("ssh");
        if (askDb || !askSsh) {
            int n = size(dbs);
            if (n == 1) return "db:" + firstIdOf(dbs);
            if (n > 1) return "";
        }
        if (askSsh) {
            int n = size(ssh);
            if (n == 1) return "ssh:" + firstIdOf(ssh);
            if (n > 1) return "";
        }
        // 两类各只有一条时优先数据库（"测试连接"多为库）
        if (size(dbs) == 1) return "db:" + firstIdOf(dbs);
        if (size(ssh) == 1) return "ssh:" + firstIdOf(ssh);
        return "";
    }

    private static int size(Object list) {
        return list instanceof List ? ((List<?>) list).size() : 0;
    }

    /** 取列表里的第一个 id（列表元素为 {id:...} 的 Map） */
    private static String firstIdOf(Object list) {
        if (!(list instanceof List)) return "";
        for (Object o : (List<?>) list) {
            if (!(o instanceof Map)) continue;
            String id = str(((Map<?, ?>) o).get("id"));
            if (!id.isEmpty()) return id;
        }
        return "";
    }

    private static boolean hasId(Object list, String id) {
        if (id == null || id.isEmpty()) return false;
        if (!(list instanceof List)) return false;
        for (Object o : (List<?>) list) {
            if (o instanceof Map && id.equals(str(((Map<?, ?>) o).get("id")))) return true;
        }
        return false;
    }

    /** ctx 里的真实连接 → conntest 目标（db: 全部数据库 + ssh: 全部 SSH） */
    private static List<String> targetsFromCtx(Map<String, Object> ctx) {
        List<String> out = new ArrayList<>();
        for (String id : idsOf(ctx.get("databases"))) out.add("db:" + id);
        for (String id : idsOf(ctx.get("ssh"))) out.add("ssh:" + id);
        return out;
    }

    private static List<String> idsOf(Object list) {
        List<String> out = new ArrayList<>();
        if (!(list instanceof List)) return out;
        for (Object o : (List<?>) list) {
            if (!(o instanceof Map)) continue;
            String id = str(((Map<?, ?>) o).get("id"));
            if (!id.isEmpty()) out.add(id);
        }
        return out;
    }

    /** 数据源显示名：name@databaseName（用于步骤标题，让用户看清查的是哪一个） */
    private static String dbLabel(Map<String, Object> ctx, String dsId) {
        Object dbs = ctx.get("databases");
        if (!(dbs instanceof List)) return "";
        for (Object o : (List<?>) dbs) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) o;
            if (!dsId.equals(str(m.get("id")))) continue;
            String name = str(m.get("name"));
            String db = str(m.get("databaseName"));
            if (!name.isEmpty() && !db.isEmpty()) return name + "@" + db;
            return name.isEmpty() ? db : name;
        }
        return "";
    }

    /** 配了多个数据源时明确告知本次只查了第一个，避免"是不是漏了" */
    private static String multiDbHint(Map<String, Object> ctx) {
        Object dbs = ctx.get("databases");
        if (!(dbs instanceof List) || ((List<?>) dbs).size() <= 1) return "";
        List<String> names = new ArrayList<>();
        for (Object o : (List<?>) dbs) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) o;
            String name = str(m.get("name"));
            String db = str(m.get("databaseName"));
            names.add((name + (db.isEmpty() ? "" : "@" + db)) + "=" + str(m.get("id")));
        }
        return "\n\n（当前共 " + names.size() + " 个数据库数据源，本次查的是第一个：" + names.get(0)
                + "。需要其它数据源，请在提问里写明它的 dsId。）";
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
