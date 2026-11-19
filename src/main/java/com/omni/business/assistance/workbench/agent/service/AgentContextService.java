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
    @Autowired private AgentToolRegistry toolRegistry;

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

        // 工具清单来自统一注册表（单一事实源）
        sb.append(toolRegistry.promptBlock());
        sb.append("\n");
        sb.append("【项目梳理建议】回答\"项目结构/代码在哪/有哪些功能/有哪些API\"类问题时，");
        sb.append("必须先输出 tree / api / search 工具步骤去读取真实数据，严禁凭空列举接口名或类名；");
        sb.append("ssh 用 conn 拿真实 id、sql 用 conn 拿真实 dsId、库表用 sql 执行 SHOW TABLES/DESC。\n");
        sb.append("【闭环要求】执行工具后系统会回灌真实结果；请根据结果继续规划，直到信息足够再直接输出最终答案（不输出 plan）。最终答案必须基于工具返回的真实数据，不得臆造。\n");
        sb.append("【连接与数据库】不知道有哪些连接时先调 conn 拿真实 id，再用 conntest 测试、sql 查询；不要臆造 id。\n\n");

        sb.append("【写入权限】").append(Boolean.TRUE.equals(ctx.get("allowWrite"))
                ? "已开启，可以写文件" : "只读模式，不得写文件；需要写文件时输出 write 步骤并在最终说明中提示用户开启自动权限").append("\n\n");

        sb.append("【工具选择规则 · 严禁混用】\n");
        sb.append("- 查看/梳理项目、列 API、读文件、搜代码 → tree / api / read / readmany / search（只读接口）；失败时系统会用服务器命令兜底\n");
        sb.append("- 查看服务器系统信息/状态/磁盘/进程 → sysinfo（首选）；网络/端口也可 exec\n");
        sb.append("- 执行服务器本地命令 → exec（cmd 字段）；远程机器命令 → ssh（server 必须是真实 SSH id）\n");
        sb.append("- 数据库查询/库表 → sql（dsId 必须是真实数据源 id）；测试某连接是否可用 → conntest（target=db:<id> 或 ssh:<id>）\n");
        sb.append("- 列出有哪些连接 → conn。不知道 id 时先调 conn 拿真实 id，再决定用 sql/ssh/conntest；严禁臆造 id\n");
        sb.append("- 绝对禁止：把数据库操作写成 ssh 命令、把连接测试写成数据库查询、用 exec 跑数据库客户端。每类操作只用对应工具\n\n");

        sb.append("【执行原则 · 接口优先】\n");
        sb.append("优先用上面的专用接口（速度快的本地只读工具），接口拿不到才考虑 exec/ssh 命令。");
        sb.append("系统会先执行接口，失败会用服务器命令兜底，两者都失败会把真实错误回灌给你，届时请换一种工具或参数重试，而不是重复同一步骤。\n\n");

        sb.append("【输出协议 · 必须严格遵守】\n");
        sb.append("每次回复先在心里判断方向，然后二选一输出，不要写多余解释：\n");
        sb.append("方向A —— 直接回答（闲聊、解释概念、通用知识、不需要读取真实项目/系统/数据的问答）：直接输出 Markdown 答案文本。\n");
        sb.append("方向B —— 需要真实能力（读写项目/查数据/跑命令/测连接/列接口）：只输出一个 ```plan 围栏，内含固定格式 JSON：\n");
        sb.append("```plan\n{\"title\":\"简短标题\",\"steps\":[{\"type\":\"工具名\",\"title\":\"步骤名\",\"字段\":\"值\"}]}\n```\n");
        sb.append("step.type 只能是工具清单里的类型；字段值不要臆造，ssh 的 server、sql 的 dsId、conntest 的 target 必须来自 conn 返回的真实 id。\n");
        sb.append("写文件时，在 plan 后另加代码块，首行写 // path: 相对路径，代码放在其中，write 步骤的 content 可省略。\n");
        sb.append("信息已足够（含工具回灌的真实结果）时，直接输出最终答案文本（方向A），不要再输出 plan。最终答案必须基于真实数据。\n");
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
