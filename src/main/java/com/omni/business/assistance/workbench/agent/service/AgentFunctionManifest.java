package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.api.service.SwagService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.swag.SwagHandler;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 函数调用清单（function calling schema 的单一事实源）。
 *
 * <p>把系统里真实存在的能力生成 OpenAI/Ollama 兼容的 tools 定义，供模型直接做
 * function_call。清单来源两处，全部是运行时真实能力，不手写"假 API"：</p>
 * <ol>
 *   <li>{@link AgentToolRegistry}：13 个内置能力工具（项目/系统/连接/数据库/SSH/构建/写入）；</li>
 *   <li>{@link SwagService}：swag 反射得到的真实 API 模块，作为 {@code api} 函数的 module 枚举。</li>
 * </ol>
 *
 * <p>关键点：每个函数带完整 JSON Schema（参数类型/必填/枚举），交给 Ollama 的
 * {@code tools} 参数做 guided decoding。1.5B 不需要记 JSON 格式，只需要做
 * "在局部候选里选一个函数并填参数"，这也是分层路由想解决的问题。</p>
 */
@Service
public class AgentFunctionManifest {

    /** 参数类型：未列出的统一按 string 处理（避免小模型填错数字类型） */
    private static final Map<String, String> TYPES = new LinkedHashMap<>();
    /** 参数说明：直接写进 JSON Schema，模型在局部上下文里就能看到 */
    private static final Map<String, String> HINTS = new LinkedHashMap<>();
    private static final int MAX_MODULE_ENUM = 24;

    static {
        TYPES.put("depth", "integer");
        TYPES.put("timeout", "integer");
        HINTS.put("path", "相对项目根目录的路径，例如 src/main/java");
        HINTS.put("paths", "多个相对路径，用英文逗号分隔");
        HINTS.put("depth", "目录层级 1-6");
        HINTS.put("keyword", "搜索关键字；api 函数里可填真实模块名");
        HINTS.put("ext", "扩展名过滤，例如 java,xml,yml");
        HINTS.put("cmd", "要执行的命令；ssh 函数里是远程命令");
        HINTS.put("sql", "只读 SQL：SELECT/SHOW/DESC/EXPLAIN，不要写增删改");
        HINTS.put("dsId", "数据源 id，只能使用 /agent/context 返回的真实 id");
        HINTS.put("db", "数据库名，可选");
        HINTS.put("server", "SSH 连接 id，只能使用 /agent/context 返回的真实 id");
        HINTS.put("target", "连接目标，格式 db:<id> 或 ssh:<id>");
        HINTS.put("aspect", "overview|disk|memory|java|network|process|env");
        HINTS.put("content", "要写入文件的完整内容");
        HINTS.put("module", "swag 扫描到的真实 API 模块名");
        HINTS.put("mode", "list=接口清单；modules=只列模块名");
        HINTS.put("cwd", "工作目录，通常不用填，服务端自动用项目根目录");
        HINTS.put("javaHome", "JDK 目录，通常不用填");
        HINTS.put("mavenDir", "Maven 目录，通常不用填");
    }

    @Autowired private AgentToolRegistry registry;
    @Autowired private SwagService swagService;
    @Autowired private AgentCapabilityService capability;
    @Autowired private AgentRunner runner;
    @Autowired private AgentRouteSchema schema;
    @Autowired private AgentApiCatalog apiCatalog;

    private final ObjectMapper mapper = new ObjectMapper();

    // ==================== 对模型：tools 定义 ====================

    /**
     * 全量 tools（OpenAI / Ollama 格式）。
     * 注意：调用方不一定要把全量都塞给模型——分层时请用 {@link #definitionsFor(String, String)}。
     */
    public List<Map<String, Object>> definitions(String root) {
        List<Map<String, Object>> out = new ArrayList<>();
        List<String> modules = realModules();
        for (AgentToolRegistry.Tool t : registry.all()) {
            out.add(definition(t, modules));
        }
        return out;
    }

    /** 某个模块家族的函数子集（小模型每轮只看这一小块） */
    public List<Map<String, Object>> definitionsFor(String familyId, String root) {
        List<String> modules = realModules();
        List<Map<String, Object>> out = new ArrayList<>();
        if (familyId == null || familyId.isEmpty()) return definitions(root);

        // 数据/远程模块允许先列连接拿真实 id（只读前置工具）
        if (AgentToolRegistry.M_DATA.equals(familyId) || AgentToolRegistry.M_REMOTE.equals(familyId)) {
            AgentToolRegistry.Tool conn = registry.find("conn");
            if (conn != null) out.add(definition(conn, modules));
        }
        if (familyId.startsWith("api:")) {
            AgentToolRegistry.Tool api = registry.find("api");
            if (api != null) out.add(definition(api, java.util.Collections.singletonList(familyId.substring(4))));
            return out;
        }
        for (AgentToolRegistry.Tool t : registry.toolsOf(familyId)) {
            out.add(definition(t, modules));
        }
        return out;
    }

    /** 函数名 → 定义（校验"模型是否用了清单外的函数"） */
    public Set<String> names(String root) {
        Set<String> out = new LinkedHashSet<>();
        for (Map<String, Object> d : definitions(root)) {
            Object fn = d.get("function");
            if (fn instanceof Map) out.add(String.valueOf(((Map<?, ?>) fn).get("name")));
        }
        return out;
    }

    public boolean hasFunction(String name, String root) {
        return name != null && names(root).contains(name.trim());
    }

    private Map<String, Object> definition(AgentToolRegistry.Tool tool, List<String> realModules) {
        Map<String, Object> fn = new LinkedHashMap<>();
        fn.put("name", tool.type);
        String desc = tool.label + "：" + tool.desc + "。参数：" + tool.fields;
        if ("api".equals(tool.type) && !realModules.isEmpty()) {
            desc += "。真实模块：" + String.join("、", realModules.subList(0, Math.min(8, realModules.size())));
        }
        fn.put("description", clip(desc, 600));

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        Map<String, Object> props = new LinkedHashMap<>();
        for (String k : tool.keys) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("type", TYPES.getOrDefault(k, "string"));
            String hint = HINTS.get(k);
            if (hint != null && !hint.isEmpty()) p.put("description", hint);
            if ("aspect".equals(k)) {
                p.put("enum", Arrays.asList("overview", "disk", "memory", "java", "network", "process", "env"));
            }
            if ("mode".equals(k)) p.put("enum", Arrays.asList("list", "modules"));
            if ("api".equals(tool.type) && "module".equals(k) && !realModules.isEmpty()) {
                p.put("enum", realModules.subList(0, Math.min(realModules.size(), MAX_MODULE_ENUM)));
            }
            props.put(k, p);
        }
        schema.put("properties", props);
        if (!tool.required.isEmpty()) schema.put("required", tool.required);
        schema.put("additionalProperties", false);
        fn.put("parameters", schema);

        Map<String, Object> def = new LinkedHashMap<>();
        def.put("type", "function");
        def.put("function", fn);
        return def;
    }

    // ==================== 对外接口：结构说明 ====================

    /** GET /agent/functions 的返回体 */
    public Map<String, Object> contract(String root) {
        Map<String, Object> m = new LinkedHashMap<>();
        List<Map<String, Object>> defs = definitions(root);
        m.put("tools", defs);
        m.put("count", defs.size());
        m.put("modules", moduleContracts(root));
        m.put("sources", sourceContracts());
        // 依 swag 真实 API 自动生成的「能力方向列表」：按模块分组，每项含真实 method/path/参数
        m.put("apiCatalog", apiCatalog.contract());

        Map<String, Object> protocol = new LinkedHashMap<>();
        protocol.put("request", "POST /workbench/api/agent/function-loop，SSE 流式事件");
        protocol.put("callFormat", "模型输出 tool_calls[].function.{name,arguments}；arguments 是 JSON 对象");
        protocol.put("resultFormat", "role=tool 消息回灌：{role:\"tool\", tool_name:\"函数\", content:\"真实结果\"}");
        protocol.put("validation", "schema / 越模块 / 连续重复 / 业务规则（真实 id、只读 SQL、高危命令）");
        protocol.put("stop", "模型不再调用函数并给出答案；或达到轮次/守卫/预算上限");
        m.put("protocol", protocol);
        return m;
    }

    private List<Map<String, Object>> moduleContracts(String root) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AgentRouteSchema.Family f : schema.families(root)) out.add(f.toMap());
        return out;
    }

    private Map<String, Object> sourceContracts() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("capability", registry.all().size());
        m.put("swagModules", realModules().size());
        m.put("systemApiFunctions", apiCatalog.all().size());
        m.put("note", "swag 真实 API 自动生成可调用函数（api_*），调用经系统内部接口回到真实 Controller 方法；api 工具亦可列出模块清单");
        return m;
    }

    /** swag 运行时真实模块名（失败时返回空，不影响其它函数） */
    public List<String> realModules() {
        List<String> out = new ArrayList<>();
        try {
            List<SwagHandler.ModuleApiResult> mods = swagService.getModuleApis();
            if (mods == null) return out;
            for (SwagHandler.ModuleApiResult m : mods) {
                String n = m.getModuleName() == null ? "" : m.getModuleName().trim();
                if (!n.isEmpty() && m.getApis() != null && !m.getApis().isEmpty() && !out.contains(n)) out.add(n);
            }
        } catch (Throwable ignore) {
            // swag 没启动：函数清单仍可用，只是 module 枚举为空
        }
        return out;
    }

    // ==================== 对系统：直接调用（调试 / 前端验证） ====================

    /**
     * 直接执行一个函数（不经过模型），用于前端"试调用"和端到端验证。
     * 仍然走 AgentRunner 的同一条执行链，因此接口优先/命令兜底/安全校验完全一致。
     */
    public Map<String, Object> invoke(String name, Map<String, Object> args, String root) {
        Map<String, Object> out = new LinkedHashMap<>();
        // 系统真实 API 函数（swag 自动生成）：直接经系统内部接口回调真实 Controller 方法
        if (apiCatalog.has(name)) {
            return apiCatalog.invoke(name, args);
        }
        if (!hasFunction(name, root)) {
            out.put("success", false);
            out.put("error", "函数 " + name + " 不在真实能力清单中");
            return out;
        }
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("id", "invoke1");
        step.put("type", name);
        step.put("title", "直接调用 " + name);
        if (args != null) {
            for (Map.Entry<String, Object> e : args.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    step.put(e.getKey(), String.valueOf(e.getValue()));
                }
            }
        }
        if (root != null && !root.isEmpty()) step.put("cwd", root);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("steps", java.util.Collections.singletonList(step));
        final StringBuilder log = new StringBuilder();
        try {
            String summary = runner.run(mapper.valueToTree(payload), evt -> {
                if ("step".equals(evt.get("type")) && "done".equals(evt.get("status"))) {
                    Object o = evt.get("output");
                    if (o != null) log.append(o);
                } else if ("step".equals(evt.get("type")) && "error".equals(evt.get("status"))) {
                    log.append("[失败] ").append(evt.get("output"));
                }
            });
            String result = log.length() > 0 ? log.toString() : summary;
            out.put("success", true);
            out.put("function", name);
            out.put("arguments", args == null ? new LinkedHashMap<>() : args);
            out.put("output", clip(result, 12000));
        } catch (Exception e) {
            out.put("success", false);
            out.put("error", e.getMessage());
        }
        return out;
    }

    // ==================== 工具 ====================

    /** 判断工具输出是否是可用的真实数据（与闭环共用同一判定标准） */
    public boolean usable(String type, String output) {
        if (output == null || output.trim().isEmpty()) return false;
        String t = output.trim().toLowerCase(Locale.ROOT);
        String[] bad = {"未找到", "未发现", "未配置", "缺少", "失败", "错误", "异常", "数据源不存在",
                "连接不存在", "unknown database", "does not exist", "not found", "access denied"};
        for (String b : bad) if (t.contains(b)) return false;
        return true;
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
