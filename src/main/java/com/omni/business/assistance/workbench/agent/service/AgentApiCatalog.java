package com.omni.business.assistance.workbench.agent.service;

import com.omni.business.assistance.api.service.SwagService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.swag.SwagHandler;
import com.omni.framework.swag.core.ApiDefinition;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Agent「能力方向列表」单一事实源：从 swag 扫描到的真实系统 API 自动生成。
 *
 * <p>不做任何手写假 API。每扫描到一个 {@code @RequestMapping} 就生成一个可调用函数：</p>
 * <ul>
 *   <li>函数名稳定（method + path 的 slug + 短哈希），跨重启不变；</li>
 *   <li>JSON Schema 由真实参数（query/path/body、必填、类型）生成；</li>
 *   <li>调用时由 {@link AgentSystemApiClient} 按真实 method/path 回调本系统 Controller，
 *       落到系统里那段真实业务方法上。</li>
 * </ul>
 *
 * <p>「方向列表」= 按模块分组的能力目录，供前端展示与小模型分层选择：
 * 先列模块 → 再列该模块的函数 → 模型在一个小候选集里选一个函数。</p>
 */
@Service
public class AgentApiCatalog {

    /** 一个函数定义 */
    public static final class Func {
        public final String name;
        public final String module;
        public final String method;
        public final String path;
        public final String summary;
        public final boolean requestBody;
        public final List<Param> params;

        Func(String name, String module, String method, String path, String summary,
             boolean requestBody, List<Param> params) {
            this.name = name;
            this.module = module;
            this.method = method;
            this.path = path;
            this.summary = summary;
            this.requestBody = requestBody;
            this.params = params;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("module", module);
            m.put("method", method);
            m.put("path", path);
            m.put("summary", summary);
            m.put("requestBody", requestBody);
            List<Map<String, Object>> ps = new ArrayList<>();
            for (Param p : params) ps.add(p.toMap());
            m.put("params", ps);
            return m;
        }
    }

    /** 函数参数 */
    public static final class Param {
        public final String name;
        public final String in;
        public final boolean required;
        public final String type;
        public final String description;

        Param(String name, String in, boolean required, String type, String description) {
            this.name = name;
            this.in = in;
            this.required = required;
            this.type = type;
            this.description = description;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("in", in);
            m.put("required", required);
            m.put("type", type);
            m.put("description", description);
            return m;
        }
    }

    @Autowired private SwagService swagService;
    @Autowired private AgentSystemApiClient client;

    /** 可注入测试模块（非空时优先使用，绕过 Spring swag 扫描） */
    private List<SwagHandler.ModuleApiResult> override;

    public void setModulesOverride(List<SwagHandler.ModuleApiResult> mods) {
        this.override = mods;
    }

    // ==================== 目录生成 ====================

    /** 全部函数（扁平） */
    public List<Func> all() {
        List<Func> out = new ArrayList<>();
        for (List<Func> fs : byModule().values()) out.addAll(fs);
        return out;
    }

    /** 按模块分组的方向列表（LinkedHashMap 保序） */
    public Map<String, List<Func>> byModule() {
        Map<String, List<Func>> out = new LinkedHashMap<>();
        for (SwagHandler.ModuleApiResult m : rawModules()) {
            String mod = m.getModuleName() == null ? "未分组" : m.getModuleName().trim();
            if (mod.isEmpty()) mod = "未分组";
            List<Func> funcs = out.computeIfAbsent(mod, k -> new ArrayList<>());
            List<ApiDefinition> apis = m.getApis();
            if (apis == null) continue;
            for (ApiDefinition api : apis) {
                Func f = toFunc(mod, api);
                if (f == null || client.isDenied(f.path)) continue;
                funcs.add(f);
            }
        }
        // 去掉空模块
        out.values().removeIf(List::isEmpty);
        return out;
    }

    /** 方向列表对外结构（前端展示 + contract） */
    public List<Map<String, Object>> directionList() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, List<Func>> e : byModule().entrySet()) {
            Map<String, Object> mod = new LinkedHashMap<>();
            mod.put("module", e.getKey());
            mod.put("count", e.getValue().size());
            List<Map<String, Object>> fs = new ArrayList<>();
            for (Func f : e.getValue()) fs.add(f.toMap());
            mod.put("functions", fs);
            out.add(mod);
        }
        return out;
    }

    /** 单个模块的函数（供小模型分层：一次只看一个模块） */
    public List<Func> ofModule(String module) {
        if (module == null) return Collections.emptyList();
        List<Func> fs = byModule().get(module.trim());
        return fs == null ? Collections.emptyList() : fs;
    }

    /** 模块名清单 */
    public List<String> modules() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, List<Func>> e : byModule().entrySet()) out.add(e.getKey());
        return out;
    }

    // ==================== tools 定义（给模型做 function call） ====================

    /** 全量 tools（OpenAI/Ollama 格式），上限受配置约束 */
    public List<Map<String, Object>> definitions() {
        return definitionsOf(null);
    }

    /** 某个模块的 tools；module 为空则返回全量（受上限约束） */
    public List<Map<String, Object>> definitionsOf(String module) {
        List<Func> src = module == null || module.trim().isEmpty() ? all() : ofModule(module);
        int cap = 40;
        try {
            String v = com.omni.framework.spring.config.ConfigLoader.getProperty("agent.systemapi.maxFunctions", "40");
            cap = Math.max(4, Math.min(Integer.parseInt(v), 80));
        } catch (Exception ignore) {}
        List<Map<String, Object>> out = new ArrayList<>();
        for (Func f : src) {
            if (out.size() >= cap) break;
            out.add(definition(f));
        }
        return out;
    }

    private Map<String, Object> definition(Func f) {
        Map<String, Object> fn = new LinkedHashMap<>();
        fn.put("name", f.name);
        String desc = "[" + f.module + "] " + f.method + " " + f.path
                + (f.summary == null || f.summary.isEmpty() ? "" : " · " + f.summary)
                + "。调用的是本系统真实接口。";
        fn.put("description", clip(desc, 400));

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        Map<String, Object> props = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        for (Param p : f.params) {
            Map<String, Object> prop = new LinkedHashMap<>();
            prop.put("type", jsonType(p.type));
            String d = p.description == null ? "" : p.description;
            prop.put("description", "[" + p.in + "] " + d + ("path".equals(p.in) ? "（路径变量）" : ""));
            props.put(p.name, prop);
            if (p.required) required.add(p.name);
        }
        if (f.requestBody) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("type", "string");
            body.put("description", "请求体 JSON 字符串（POST/PUT 的 body）");
            props.put("body", body);
        }
        schema.put("properties", props);
        schema.put("additionalProperties", false);
        if (!required.isEmpty()) schema.put("required", required);
        fn.put("parameters", schema);

        Map<String, Object> def = new LinkedHashMap<>();
        def.put("type", "function");
        def.put("function", fn);
        return def;
    }

    // ==================== 名称 / 解析 / 调用 ====================

    public Set<String> names() {
        Set<String> out = new LinkedHashSet<>();
        for (Func f : all()) out.add(f.name);
        return out;
    }

    public boolean has(String name) {
        return name != null && find(name) != null;
    }

    public Func find(String name) {
        if (name == null) return null;
        for (Func f : all()) if (f.name.equals(name.trim())) return f;
        return null;
    }

    /** 校验参数：必填、未知字段；返回 null 表示通过，否则返回原因 */
    public String validate(String name, Map<String, Object> args) {
        Func f = find(name);
        if (f == null) return "函数 " + name + " 不在真实 API 清单中";
        Map<String, Object> a = args == null ? new LinkedHashMap<>() : args;
        for (Param p : f.params) {
            Object v = a.get(p.name);
            if (p.required && (v == null || String.valueOf(v).trim().isEmpty())) {
                return "缺少必填参数 " + p.name + "（" + p.in + "）";
            }
        }
        Set<String> allowed = new LinkedHashSet<>();
        for (Param p : f.params) allowed.add(p.name);
        if (f.requestBody) allowed.add("body");
        for (String k : a.keySet()) {
            if (!allowed.contains(k)) return "未知参数 " + k;
        }
        return null;
    }

    /** 调用真实系统接口：先校验，再统一走系统内部回调 */
    public Map<String, Object> invoke(String name, Map<String, Object> args) {
        Map<String, Object> out = new LinkedHashMap<>();
        String bad = validate(name, args);
        if (bad != null) {
            out.put("success", false);
            out.put("error", bad);
            return out;
        }
        Func f = find(name);
        AgentSystemApiClient.Result r = client.call(f.method, f.path, args);
        out.put("success", r.ok);
        out.put("function", f.name);
        out.put("module", f.module);
        out.put("method", f.method);
        out.put("path", f.path);
        out.put("status", r.status);
        out.put("output", clip(r.ok ? r.body : ("调用失败：" + r.error + " " + clip(r.body, 500)), 12000));
        if (!r.ok) out.put("error", r.error);
        return out;
    }

    /** 供 manifest.contract 使用 */
    public Map<String, Object> contract() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("count", all().size());
        m.put("modules", modules().size());
        m.put("directions", directionList());
        m.put("note", "全部函数来自 swag 扫描的真实 @RequestMapping；调用经系统内部接口回到真实 Controller 方法");
        return m;
    }

    // ==================== 内部 ====================

    private List<SwagHandler.ModuleApiResult> rawModules() {
        if (override != null) return new ArrayList<>(override);
        try {
            List<SwagHandler.ModuleApiResult> mods = swagService.getModuleApis();
            return mods == null ? Collections.emptyList() : mods;
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }

    private Func toFunc(String module, ApiDefinition api) {
        if (api == null || api.getPath() == null || api.getPath().trim().isEmpty()) return null;
        String method = api.getMethod() == null ? "GET" : api.getMethod().trim().toUpperCase();
        String path = api.getPath().trim();
        String name = funcName(method, path);
        List<Param> params = new ArrayList<>();
        if (api.getParameters() != null) {
            for (ApiDefinition.ApiParameter p : api.getParameters()) {
                if (p == null || p.getName() == null || p.getName().trim().isEmpty()) continue;
                params.add(new Param(p.getName().trim(),
                        p.getIn() == null ? "query" : p.getIn(),
                        p.isRequired(), p.getType(), p.getDescription()));
            }
        }
        String summary = api.getSummary() == null ? "" : api.getSummary();
        return new Func(name, module, method, path, summary, api.isRequestBody(), params);
    }

    /** 稳定函数名：api_<method>_<path slug>_<short hash> */
    public static String funcName(String method, String path) {
        String slug = path.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
        slug = slug.replaceAll("^_+|_+$", "");
        if (slug.length() > 40) slug = slug.substring(0, 40);
        if (slug.isEmpty()) slug = "root";
        return "api_" + method.toLowerCase(Locale.ROOT) + "_" + slug + "_" + hash(method + ":" + path);
    }

    private static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 3; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(Math.abs(s.hashCode())).substring(0, Math.min(6, Integer.toHexString(Math.abs(s.hashCode())).length()));
        }
    }

    private static String jsonType(String t) {
        if (t == null) return "string";
        String x = t.toLowerCase(Locale.ROOT);
        if (x.contains("int") || x.contains("long") || x.contains("short")) return "integer";
        if (x.contains("double") || x.contains("float") || x.contains("decimal")) return "number";
        if (x.contains("bool")) return "boolean";
        if (x.contains("list") || x.contains("array") || x.contains("map")) return "string";
        return "string";
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
