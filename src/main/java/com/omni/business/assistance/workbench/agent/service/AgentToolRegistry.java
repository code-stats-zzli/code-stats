package com.omni.business.assistance.workbench.agent.service;

import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Agent 工具统一注册表（单一事实源）。
 *
 * <p>工具元数据只在这里定义一次，供五处消费：</p>
 * <ul>
 *   <li>system prompt 的【工具清单】段落（AgentContextService）</li>
 *   <li>计划步骤的类型白名单与 ETA / 默认标题（AgentPlanParser）</li>
 *   <li>分层路由第二跳的「模块家族 → 工具」映射（AgentRouteSchema）</li>
 *   <li>确定性校验层的参数契约：允许的键 / 必填键（AgentRouteValidator）</li>
 *   <li>前端展示（POST /workbench/api/agent/tools）</li>
 * </ul>
 *
 * <p>新增工具只需在这里加一条，五处自动同步，杜绝多处硬编码漂移。</p>
 */
@Service
public class AgentToolRegistry {

    /** 工具分组（展示用，与模块家族 id 解耦） */
    public static final String G_PROJECT = "项目";
    public static final String G_SYSTEM = "系统";
    public static final String G_CONN = "连接";
    public static final String G_DATA = "数据";
    public static final String G_REMOTE = "远程";
    public static final String G_BUILD = "构建";
    public static final String G_WRITE = "写入";

    /** 模块家族 id：分层路由第二跳的选择单位 */
    public static final String M_PROJECT = "cap.project";
    public static final String M_API = "cap.api";
    public static final String M_SYSTEM = "cap.system";
    public static final String M_CONN = "cap.conn";
    public static final String M_DATA = "cap.data";
    public static final String M_REMOTE = "cap.remote";
    public static final String M_BUILD = "cap.build";
    public static final String M_WRITE = "cap.write";

    /**
     * 单个工具定义。
     *
     * <p>{@code keys}/{@code required} 是参数契约：校验层据此做字段级拒绝
     * （unknown_field / missing_field），而不是笼统的"参数错误"。</p>
     */
    public static final class Tool {
        public final String type;
        public final String label;
        public final String desc;
        public final String fields;
        public final String group;
        public final String module;
        public final int etaMs;
        public final boolean readOnly;
        public final List<String> keys;
        public final List<String> required;

        Tool(String type, String label, String desc, String fields, String group, String module,
             int etaMs, boolean readOnly, String[] keys, String[] required) {
            this.type = type;
            this.label = label;
            this.desc = desc;
            this.fields = fields;
            this.group = group;
            this.module = module;
            this.etaMs = etaMs;
            this.readOnly = readOnly;
            this.keys = Collections.unmodifiableList(Arrays.asList(keys));
            this.required = Collections.unmodifiableList(Arrays.asList(required));
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", type);
            m.put("label", label);
            m.put("desc", desc);
            m.put("fields", fields);
            m.put("group", group);
            m.put("module", module);
            m.put("etaMs", etaMs);
            m.put("readOnly", readOnly);
            m.put("required", required);
            return m;
        }
    }

    /** 模块家族定义（能力类模块；API 类模块由 swag 运行时动态追加） */
    public static final class Module {
        public final String id;
        public final String label;
        public final String desc;

        Module(String id, String label, String desc) {
            this.id = id;
            this.label = label;
            this.desc = desc;
        }
    }

    private static final List<Tool> TOOLS;

    static {
        List<Tool> t = new ArrayList<>();
        // 项目
        t.add(new Tool("tree", "项目目录树", "列出项目文件结构，梳理项目",
                "path(可选,相对项目根), depth(可选 1-6)", G_PROJECT, M_PROJECT, 3000, true,
                new String[]{"path", "depth", "cwd"}, new String[]{}));
        t.add(new Tool("search", "代码搜索", "在项目内搜索代码/配置",
                "keyword(必填), path(可选), ext(可选,如 java,xml,yml)", G_PROJECT, M_PROJECT, 6000, true,
                new String[]{"keyword", "path", "ext", "cwd"}, new String[]{"keyword"}));
        t.add(new Tool("read", "读取文件", "读单个项目文件（最多 200 行）",
                "path(相对项目根)", G_PROJECT, M_PROJECT, 2000, true,
                new String[]{"path", "cwd"}, new String[]{"path"}));
        t.add(new Tool("readmany", "多文件读取", "一次读多个项目文件（带行号）",
                "paths(逗号分隔的相对路径)", G_PROJECT, M_PROJECT, 4000, true,
                new String[]{"paths", "cwd"}, new String[]{"paths"}));
        // 项目接口（swag 真实清单）
        t.add(new Tool("api", "项目 API 清单", "列出项目已有 API 接口（swag 运行时真实清单）",
                "keyword(可选,模块名或关键字过滤), module(可选,真实模块名), mode(可选 list|modules)", G_PROJECT, M_API, 8000, true,
                new String[]{"keyword", "module", "mode", "cwd"}, new String[]{}));
        // 系统
        t.add(new Tool("exec", "服务器命令", "在项目根目录执行本地服务器命令",
                "cmd(必填), cwd(可选), timeout(可选)", G_SYSTEM, M_SYSTEM, 10000, false,
                new String[]{"cmd", "cwd", "timeout", "javaHome"}, new String[]{"cmd"}));
        t.add(new Tool("sysinfo", "系统信息", "查看服务器系统与状态",
                "aspect=overview|disk|memory|java|network|process|env", G_SYSTEM, M_SYSTEM, 6000, true,
                new String[]{"aspect", "cwd"}, new String[]{}));
        // 连接
        t.add(new Tool("conn", "列出连接", "列出全部已配置的数据库/SSH 连接及真实 id",
                "无", G_CONN, M_CONN, 4000, true,
                new String[]{}, new String[]{}));
        t.add(new Tool("conntest", "测试连接", "测试某个连接是否可用",
                "target=db:<id> 或 ssh:<id>", G_CONN, M_CONN, 15000, true,
                new String[]{"target"}, new String[]{"target"}));
        // 数据
        t.add(new Tool("sql", "数据库 SQL", "在指定数据源执行 SQL 查询/查看库表",
                "sql(必填), dsId(必填), db(可选)", G_DATA, M_DATA, 5000, false,
                new String[]{"sql", "dsId", "db"}, new String[]{"sql", "dsId"}));
        // 远程
        t.add(new Tool("ssh", "SSH 远程命令", "连接 SSH 服务器并执行命令",
                "cmd(必填), server(必填,SSH id)", G_REMOTE, M_REMOTE, 15000, false,
                new String[]{"cmd", "server", "target"}, new String[]{"cmd", "server"}));
        // 构建
        t.add(new Tool("maven", "Maven 构建", "编译/打包/安装",
                "cmd(如 clean package -DskipTests), cwd, mavenDir, javaHome", G_BUILD, M_BUILD, 90000, false,
                new String[]{"cmd", "cwd", "mavenDir", "javaHome", "timeout"}, new String[]{}));
        // 写入
        t.add(new Tool("write", "代码落盘", "按目录结构写入代码文件",
                "path(相对项目根), content", G_WRITE, M_WRITE, 3000, false,
                new String[]{"path", "content", "cwd"}, new String[]{"path", "content"}));
        TOOLS = Collections.unmodifiableList(t);
    }

    private static final List<Module> MODULES = Collections.unmodifiableList(Arrays.asList(
            new Module(M_PROJECT, "项目代码", "看项目结构、找代码、读文件"),
            new Module(M_API, "项目接口", "列出项目对外 API（swag 真实清单）"),
            new Module(M_SYSTEM, "服务器系统", "系统状态、磁盘内存进程、本地命令"),
            new Module(M_CONN, "连接管理", "数据库与 SSH 连接清单、连通性测试"),
            new Module(M_DATA, "数据库", "查库表、执行 SQL 查询"),
            new Module(M_REMOTE, "SSH 远程", "在远程服务器上执行命令"),
            new Module(M_BUILD, "构建", "Maven 编译/打包"),
            new Module(M_WRITE, "写入", "把代码写入项目文件")
    ));

    private static final Map<String, Tool> BY_TYPE;

    static {
        Map<String, Tool> m = new LinkedHashMap<>();
        for (Tool x : TOOLS) m.put(x.type, x);
        BY_TYPE = Collections.unmodifiableMap(m);
    }

    /** 全部工具（有序） */
    public List<Tool> all() {
        return TOOLS;
    }

    /** 能力类模块家族 */
    public List<Module> modules() {
        return MODULES;
    }

    /** 按模块家族取工具 */
    public List<Tool> toolsOf(String module) {
        List<Tool> out = new ArrayList<>();
        if (module == null) return out;
        for (Tool x : TOOLS) if (module.equals(x.module)) out.add(x);
        return out;
    }

    /** 工具所属模块 */
    public String moduleOf(String type) {
        Tool x = type == null ? null : BY_TYPE.get(type);
        return x == null ? "" : x.module;
    }

    /** 单个工具 */
    public Tool find(String type) {
        return type == null ? null : BY_TYPE.get(type);
    }

    /** 类型白名单 */
    public static Set<String> types() {
        return BY_TYPE.keySet();
    }

    /** 是否合法工具类型 */
    public static boolean isAllowed(String type) {
        return type != null && BY_TYPE.containsKey(type);
    }

    /** ETA */
    public static int etaMs(String type) {
        Tool x = type == null ? null : BY_TYPE.get(type);
        return x == null ? 5000 : x.etaMs;
    }

    /** 默认标题 */
    public static String label(String type) {
        Tool x = type == null ? null : BY_TYPE.get(type);
        return x == null ? "执行步骤" : x.label;
    }

    /** 生成 system prompt 的【工具清单】段落 —— 单一事实源注入模型 */
    public String promptBlock() {
        StringBuilder sb = new StringBuilder();
        sb.append("【工具清单 · 只能使用以下工具，不要臆造工具名】\n");
        String group = null;
        for (Tool x : TOOLS) {
            if (!x.group.equals(group)) {
                group = x.group;
                sb.append("· ").append(group).append("\n");
            }
            sb.append("  - ").append(x.type).append(": ").append(x.desc)
                    .append("。字段: ").append(x.fields).append("\n");
        }
        sb.append("调用方式：输出一个 ```plan 围栏，内含 {\"title\":\"...\",\"steps\":[{\"type\":\"工具名\",...}]}。\n");
        return sb.toString();
    }

    /**
     * 生成「某个模块家族」的工具段（分层路由第二跳用：只给选中模块的完整 schema，
     * 不再把全部工具塞给模型，降低小模型在长候选列表里"滑走"的概率）。
     */
    public String modulePromptBlock(String module) {
        StringBuilder sb = new StringBuilder();
        List<Tool> tools = toolsOf(module);
        for (Tool x : tools) {
            sb.append("- ").append(x.type).append(": ").append(x.desc).append("\n");
            sb.append("    参数: ").append(x.fields.isEmpty() ? "无" : x.fields);
            if (!x.required.isEmpty()) sb.append("  必填: ").append(String.join(",", x.required));
            sb.append("\n");
        }
        return sb.toString();
    }

    /** 前端展示用：工具列表 JSON 数组 */
    public List<Map<String, Object>> toList() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Tool x : TOOLS) out.add(x.toMap());
        return out;
    }

    /** 某模块的工具名集合（校验层判断"是否越模块"用） */
    public Set<String> toolTypesOf(String module) {
        Set<String> s = new LinkedHashSet<>();
        for (Tool x : toolsOf(module)) s.add(x.type);
        return s;
    }
}
