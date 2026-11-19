package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.datasource.service.DataSourceConfigService;
import com.omni.common.datasource.model.DataSourceConfig;
import com.omni.business.assistance.sys.model.SshConnection;
import com.omni.business.assistance.sys.service.SshConnectionService;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.business.assistance.workbench.env.service.EnvScanService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Agent 能力上下文：把工作台真实存在的东西告诉模型。
 *
 * <p>数据来源全部在服务端：工作台配置（工作区/JDK/Maven/权限）、已保存的 SSH 连接、
 * 已启用的数据源、本机环境扫描。不信任前端传来的能力描述，避免模型拿到臆造的 id。</p>
 *
 * <p>环境扫描较重，缓存 5 分钟；SSH / 数据源每次都取最新状态。</p>
 */
@Service
public class AgentContextService {

    private static final long ENV_CACHE_MS = 5 * 60 * 1000L;

    @Autowired private WbStore store;
    @Autowired private SshConnectionService sshService;
    @Autowired private DataSourceConfigService dataSourceService;
    @Autowired private EnvScanService envScanService;

    private volatile Map<String, Object> envCache;
    private volatile long envCacheAt;

    /** 组装完整上下文（可注入到 SSE 事件里供前端展示） */
    public Map<String, Object> build() {
        JsonNode cfg = store.readJsonObject(WbStore.CONFIG_FILE);
        JsonNode ws = cfg.path("workspace");
        JsonNode ide = cfg.path("ide");

        String root = firstNonEmpty(
                ws.path("path").asText(""),
                ide.path("rootDir").asText(""),
                System.getProperty("user.dir", ""));
        root = root.replace('\\', '/');

        String mavenDir = ide.path("mavenDir").asText("").replace('\\', '/');
        String javaHome = ide.path("jdkDir").asText("").replace('\\', '/');
        String mainClass = ide.path("mainClass").asText("");
        String target = firstNonEmpty(cfg.path("agentTarget").asText(""), "auto");
        String permission = firstNonEmpty(cfg.path("permission").asText(""), "default");
        boolean allowWrite = "auto".equalsIgnoreCase(permission);

        Map<String, Object> ctx = new LinkedHashMap<>();
        ctx.put("root", root);
        ctx.put("workspaceName", ws.path("name").asText(""));
        ctx.put("workspaceSource", firstNonEmpty(ws.path("source").asText(""), "local"));
        ctx.put("mavenDir", mavenDir);
        ctx.put("javaHome", javaHome);
        ctx.put("mainClass", mainClass);
        ctx.put("execTarget", target);
        ctx.put("permission", permission);
        ctx.put("allowWrite", allowWrite);
        ctx.put("os", isWindows() ? "windows" : "unix");
        ctx.put("ssh", sshList());
        ctx.put("databases", databaseList());
        ctx.put("env", envBrief(root));
        return ctx;
    }

    /**
     * 生成 system 提示词。协议尽量简单，方便 1.5B 级小模型稳定输出。
     */
    public String systemPrompt(Map<String, Object> ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是 OmniCode 工作台的智能开发助手。你运行在用户自己的服务器上，可以使用下面的真实能力。\n\n");

        sb.append("【当前项目】\n");
        sb.append("- 项目根目录: ").append(s(ctx.get("root"))).append("\n");
        sb.append("- 操作系统: ").append(s(ctx.get("os"))).append("\n");
        if (!s(ctx.get("mainClass")).isEmpty()) sb.append("- 主类: ").append(s(ctx.get("mainClass"))).append("\n");
        Map<String, Object> env = map(ctx.get("env"));
        Object project = env.get("project");
        if (project instanceof Map) {
            Map<?, ?> p = (Map<?, ?>) project;
            if (p.get("hasPom") != null) sb.append("- Maven 项目: ").append(p.get("hasPom")).append("\n");
            if (p.get("name") != null) sb.append("- 项目名: ").append(p.get("name")).append("\n");
        }
        sb.append("- JDK: ").append(s(ctx.get("javaHome"))).append("\n");
        sb.append("- Maven: ").append(s(ctx.get("mavenDir"))).append("\n\n");

        sb.append("【可用 SSH 连接】（ssh 步骤的 server 只能填这里的 id）\n");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> ssh = (List<Map<String, Object>>) ctx.get("ssh");
        if (ssh.isEmpty()) {
            sb.append("- 暂无已保存的 SSH 连接\n");
        } else {
            for (Map<String, Object> c : ssh) {
                sb.append("- id=").append(s(c.get("id")))
                        .append("  ").append(s(c.get("name")))
                        .append("  ").append(s(c.get("username"))).append("@").append(s(c.get("host")))
                        .append(":").append(s(c.get("port")))
                        .append("  [").append(s(c.get("osType"))).append("]\n");
            }
        }
        sb.append("\n");

        sb.append("【可用数据库】（sql 步骤的 dsId 只能填这里的 id）\n");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> dbs = (List<Map<String, Object>>) ctx.get("databases");
        if (dbs.isEmpty()) {
            sb.append("- 暂无已启用的数据源\n");
        } else {
            for (Map<String, Object> c : dbs) {
                sb.append("- id=").append(s(c.get("id")))
                        .append("  ").append(s(c.get("name")))
                        .append("  ").append(s(c.get("dbType")))
                        .append("  ").append(s(c.get("host"))).append(":").append(s(c.get("port")))
                        .append("/").append(s(c.get("databaseName"))).append("\n");
            }
        }
        sb.append("\n");

        sb.append("【工具清单】\n");
        sb.append("- exec: 在项目根目录执行服务器命令。字段: cmd, cwd(可选), timeout(可选)。可用来查看系统信息/状态/进程/网络，例如 systeminfo、df -h、top -n 1、netstat -ano\n");
        sb.append("- tree: 查看项目目录树。字段: path(可选，相对项目根), depth(可选 1-6)。用于梳理项目结构\n");
        sb.append("- search: 在项目内搜索代码/配置。字段: keyword(必填), path(可选), ext(可选，如 java,xml,yml)\n");
        sb.append("- read: 读取单个项目文件（最多 200 行）。字段: path(相对项目根)\n");
        sb.append("- readmany: 一次读取多个项目文件（带行号）。字段: paths(逗号分隔的相对路径)\n");
        sb.append("- sysinfo: 查看服务器系统信息与状态。字段: aspect = overview|disk|memory|java|network|process|env\n");
        sb.append("- conn: 列出全部已配置的数据库连接与 SSH 连接（含真实 id，不含密码）。无字段\n");
        sb.append("- conntest: 测试某个连接是否可用。字段: target = db:<id> 或 ssh:<id>\n");
        sb.append("- api: 查看项目已有 API 功能清单。字段: keyword(可选，用于过滤)\n");
        sb.append("- ssh: 在指定 SSH 服务器执行命令。字段: cmd, server(必填，SSH id)\n");
        sb.append("- sql: 在指定数据源执行 SQL。字段: sql, dsId(必填), db(可选)\n");
        sb.append("- maven: Maven 构建。字段: cmd(例如 \"clean package -DskipTests\"), cwd, mavenDir, javaHome\n");
        sb.append("- write: 按目录结构写入代码文件。字段: path(相对项目根目录), content\n");
        sb.append("\n");
        sb.append("【项目梳理建议】回答\"项目结构/代码在哪/有哪些功能\"类问题时，先用 tree 看目录，再用 search 定位，再用 readmany 读关键文件，最后总结；需要命令获取的信息用 exec。\n");
        sb.append("【连接与数据库】不知道有哪些连接时先调 conn 拿真实 id，再用 conntest 测试、sql 查询；不要臆造 id。\n\n");

        sb.append("【写入权限】").append(Boolean.TRUE.equals(ctx.get("allowWrite"))
                ? "已开启，可以写文件" : "只读模式，不得写文件；需要写文件时输出 write 步骤并在最终说明中提示用户开启自动权限").append("\n\n");

        sb.append("【输出协议 · 必须严格遵守】\n");
        sb.append("每次回复只能二选一，不要输出多余解释：\n");
        sb.append("A) 需要执行工具时，只输出一个 ```plan 围栏，里面是 JSON：\n");
        sb.append("```plan\n{\"title\":\"简短标题\",\"steps\":[{\"type\":\"exec\",\"title\":\"步骤名\",\"cmd\":\"命令\"}]}\n```\n");
        sb.append("B) 不需要执行工具时，直接输出最终答案文本（可用 Markdown）。\n");
        sb.append("step.type 只能是 exec/tree/search/read/readmany/sysinfo/conn/conntest/api/ssh/sql/maven/write；字段值不要臆造，ssh 的 server 与 sql 的 dsId、conntest 的 target 必须来自上面的真实 id。\n");
        sb.append("写文件时，在 plan 后另加代码块，首行写 // path: 相对路径，模型输出的代码放在其中，write 步骤的 content 可省略。\n");
        return sb.toString();
    }

    // ==================== 内部 ====================

    private List<Map<String, Object>> sshList() {
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            for (SshConnection c : sshService.list()) {
                if (c == null || c.getId() == null) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getId());
                m.put("name", nullToEmpty(c.getName()));
                m.put("host", nullToEmpty(c.getHost()));
                m.put("port", c.getPort());
                m.put("username", nullToEmpty(c.getUsername()));
                m.put("osType", nullToEmpty(c.getOsType()));
                list.add(m);
            }
        } catch (Exception ignored) {}
        return list;
    }

    private List<Map<String, Object>> databaseList() {
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            for (DataSourceConfig c : dataSourceService.listAll()) {
                if (c == null || c.getId() == null) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getId());
                m.put("name", nullToEmpty(c.getName()));
                m.put("dbType", nullToEmpty(c.getDbType()));
                m.put("host", nullToEmpty(c.getHost()));
                m.put("port", c.getPort());
                m.put("databaseName", nullToEmpty(c.getDatabaseName()));
                list.add(m);
            }
        } catch (Exception ignored) {}
        return list;
    }

    private Map<String, Object> envBrief(String root) {
        long now = System.currentTimeMillis();
        Map<String, Object> cached = envCache;
        if (cached == null || now - envCacheAt > ENV_CACHE_MS) {
            try {
                cached = envScanService.scan(root);
                envCache = cached;
                envCacheAt = now;
            } catch (Exception e) {
                cached = new LinkedHashMap<>();
                if (envCache != null) cached = envCache;
            }
        }
        Map<String, Object> brief = new LinkedHashMap<>();
        brief.put("project", map(cached.get("project")));
        List<Map<String, Object>> jdks = new ArrayList<>();
        for (Object o : listOf(cached.get("jdks"))) {
            Map<String, Object> j = map(o);
            jdks.add(j);
            if (jdks.size() >= 8) break;
        }
        List<Map<String, Object>> mavens = new ArrayList<>();
        for (Object o : listOf(cached.get("mavens"))) {
            mavens.add(map(o));
            if (mavens.size() >= 8) break;
        }
        brief.put("jdks", jdks);
        brief.put("mavens", mavens);
        return brief;
    }

    private static List<?> listOf(Object o) {
        return o instanceof List ? (List<?>) o : new ArrayList<>();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<>();
    }

    private static String s(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }
}
