package com.omni.business.assistance.workbench.agent.service;

import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Agent 工具统一注册表（单一事实源）。
 *
 * <p>13 个工具的元数据只在这里定义一次，供三处消费：</p>
 * <ul>
 *   <li>system prompt 的【工具清单】段落（AgentContextService）</li>
 *   <li>计划步骤的类型白名单与 ETA / 默认标题（AgentPlanParser）</li>
 *   <li>前端展示（POST /workbench/api/agent/tools）</li>
 * </ul>
 *
 * <p>新增工具只需在这里加一条，三处自动同步，杜绝多处硬编码漂移。</p>
 */
@Service
public class AgentToolRegistry {

    /** 工具分组 */
    public static final String G_PROJECT = "项目";
    public static final String G_SYSTEM = "系统";
    public static final String G_CONN = "连接";
    public static final String G_DATA = "数据";
    public static final String G_REMOTE = "远程";
    public static final String G_BUILD = "构建";
    public static final String G_WRITE = "写入";

    /** 单个工具定义 */
    public static final class Tool {
        public final String type;
        public final String label;
        public final String desc;
        public final String fields;
        public final String group;
        public final int etaMs;
        public final boolean readOnly;

        Tool(String type, String label, String desc, String fields, String group, int etaMs, boolean readOnly) {
            this.type = type;
            this.label = label;
            this.desc = desc;
            this.fields = fields;
            this.group = group;
            this.etaMs = etaMs;
            this.readOnly = readOnly;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", type);
            m.put("label", label);
            m.put("desc", desc);
            m.put("fields", fields);
            m.put("group", group);
            m.put("etaMs", etaMs);
            m.put("readOnly", readOnly);
            return m;
        }
    }

    private static final List<Tool> TOOLS;

    static {
        List<Tool> t = new ArrayList<>();
        // 项目
        t.add(new Tool("tree", "项目目录树", "列出项目文件结构，梳理项目", "path(可选,相对项目根), depth(可选 1-6)", G_PROJECT, 3000, true));
        t.add(new Tool("search", "代码搜索", "在项目内搜索代码/配置", "keyword(必填), path(可选), ext(可选,如 java,xml,yml)", G_PROJECT, 6000, true));
        t.add(new Tool("read", "读取文件", "读单个项目文件（最多 200 行）", "path(相对项目根)", G_PROJECT, 2000, true));
        t.add(new Tool("readmany", "多文件读取", "一次读多个项目文件（带行号）", "paths(逗号分隔的相对路径)", G_PROJECT, 4000, true));
        t.add(new Tool("api", "项目 API 清单", "列出项目已有 API 接口（swag 运行时真实清单）", "keyword(可选,过滤)", G_PROJECT, 8000, true));
        // 系统
        t.add(new Tool("exec", "服务器命令", "在项目根目录执行本地服务器命令", "cmd(必填), cwd(可选), timeout(可选)", G_SYSTEM, 10000, false));
        t.add(new Tool("sysinfo", "系统信息", "查看服务器系统与状态", "aspect=overview|disk|memory|java|network|process|env", G_SYSTEM, 6000, true));
        // 连接
        t.add(new Tool("conn", "列出连接", "列出全部已配置的数据库/SSH 连接及真实 id", "无", G_CONN, 4000, true));
        t.add(new Tool("conntest", "测试连接", "测试某个连接是否可用", "target=db:<id> 或 ssh:<id>", G_CONN, 15000, true));
        // 数据
        t.add(new Tool("sql", "数据库 SQL", "在指定数据源执行 SQL 查询/查看库表", "sql(必填), dsId(必填), db(可选)", G_DATA, 5000, false));
        // 远程
        t.add(new Tool("ssh", "SSH 远程命令", "连接 SSH 服务器并执行命令", "cmd(必填), server(必填,SSH id)", G_REMOTE, 15000, false));
        // 构建
        t.add(new Tool("maven", "Maven 构建", "编译/打包/安装", "cmd(如 clean package -DskipTests), cwd, mavenDir, javaHome", G_BUILD, 90000, false));
        // 写入
        t.add(new Tool("write", "代码落盘", "按目录结构写入代码文件", "path(相对项目根), content", G_WRITE, 3000, false));
        TOOLS = Collections.unmodifiableList(t);
    }

    private static final Map<String, Tool> BY_TYPE;
    static {
        Map<String, Tool> m = new LinkedHashMap<>();
        for (Tool x : TOOLS) m.put(x.type, x);
        BY_TYPE = Collections.unmodifiableMap(m);
    }

    /** 全部工具（有序） */
    public List<Tool> all() { return TOOLS; }

    /** 类型白名单 */
    public static java.util.Set<String> types() { return BY_TYPE.keySet(); }

    /** 是否合法工具类型 */
    public static boolean isAllowed(String type) { return type != null && BY_TYPE.containsKey(type); }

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

    /** 前端展示用：工具列表 JSON 数组 */
    public List<Map<String, Object>> toList() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Tool x : TOOLS) out.add(x.toMap());
        return out;
    }
}
