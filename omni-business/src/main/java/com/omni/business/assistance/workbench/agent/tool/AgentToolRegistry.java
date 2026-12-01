package com.omni.business.assistance.workbench.agent.tool;

import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Component;
import com.omni.framework.spring.context.SpringContextHolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * Agent 工具注册中心。
 *
 * <p>职责：</p>
 * <ol>
 *   <li>启动后懒收集容器内所有 {@link AgentTool} 实现（自研 IoC 不支持
 *       {@code @Autowired List<AgentTool>} 泛型注入，故采用
 *       {@code getBeansOfType} 主动收集，模式同 ChatBackendRegistry）；</li>
 *   <li>提供统一工具清单（供 /functions、/tools 端点与 System Prompt 组装）；</li>
 *   <li>提供统一执行入口 {@link #execute(String, Map, ToolContext)}，
 *       未知工具 / 执行异常统一转 {@link AgentToolResult}。</li>
 * </ol>
 *
 * <p>新工具只需实现 {@link AgentTool} 并标注 {@code @Component}，无需改动任何代码即自动注册。</p>
 */
@Component
public class AgentToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(AgentToolRegistry.class);

    private volatile Map<String, AgentTool> tools;

    public AgentToolRegistry() {}

    /** 按工具编码取工具实例（不存在返回 null） */
    public AgentTool get(String name) {
        if (name == null) return null;
        return getTools().get(name);
    }

    /** 全部工具（name → AgentTool），懒加载 */
    public Map<String, AgentTool> getAll() {
        return getTools();
    }

    /** 统一工具清单（注册表 JSON 形态：name/label/group/description/parameters），供 /functions 与 /tools */
    public List<Map<String, Object>> defs() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (AgentTool t : getTools().values()) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("name", t.name());
            d.put("label", t.label());
            String group = t.group();
            if (group != null && !group.isEmpty()) d.put("group", group);
            String desc = t.description();
            if (desc != null && !desc.isEmpty()) d.put("description", desc);
            Map<String, Object> params = t.parameters();
            d.put("parameters", params == null
                    ? Map.of("type", "object", "properties", Map.of())
                    : params);
            list.add(d);
        }
        list.sort((a, b) -> String.valueOf(a.get("name")).compareTo(String.valueOf(b.get("name"))));
        return list;
    }

    /**
     * 统一执行入口：按 name 找到工具，解析参数并执行，捕获异常。
     *
     * @param name  工具编码
     * @param args  调用参数（LLM 输出转换后的 Java Map）
     * @param ctx   执行上下文
     * @return 统一结果（成功输出 / 失败错误）
     */
    public AgentToolResult execute(String name, Map<String, Object> args, ToolContext ctx) {
        AgentTool tool = get(name);
        if (tool == null) {
            return AgentToolResult.fail("未知工具: " + name + "（可用工具见清单）");
        }
        try {
            AgentToolResult r = tool.execute(ctx, args == null ? new LinkedHashMap<>() : args);
            if (r == null) r = AgentToolResult.ok("");
            return r;
        } catch (Exception e) {
            AgentToolResult r = new AgentToolResult();
            r.success = false;
            r.error = e.getMessage();
            return r;
        }
    }

    /** 懒加载收集所有 AgentTool 实现（幂等） */
    private Map<String, AgentTool> getTools() {
        if (tools != null) return tools;
        synchronized (this) {
            if (tools != null) return tools;
            Map<String, AgentTool> map = new LinkedHashMap<>();
            try {
                Map<String, AgentTool> beans = SpringContextHolder.getApplicationContext()
                        .getBeanFactory().getBeansOfType(AgentTool.class);
                for (AgentTool t : beans.values()) {
                    if (t.name() == null || t.name().trim().isEmpty()) continue;
                    if (map.containsKey(t.name())) {
                        log.warn("工具重名注册覆盖: {}（{} 覆盖 {}）", t.name(),
                                t.getClass().getSimpleName(),
                                map.get(t.name()).getClass().getSimpleName());
                    }
                    map.put(t.name(), t);
                }
                log.info("Agent 工具注册中心加载完成，共 {} 个工具", map.size());
            } catch (Exception e) {
                log.warn("收集 AgentTool 失败", e);
            }
            tools = Collections.unmodifiableMap(map);
            return tools;
        }
    }

    // ==================== 便捷工具方法 ====================

    /** 对象转 JSON 文本（带缩进；失败回退 toString） */
    public static String json(Object o) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper()
                    .writerWithDefaultPrettyPrinter().writeValueAsString(o);
        } catch (Exception e) {
            return String.valueOf(o);
        }
    }

    /** 从参数 Map 取字符串（值转字符串，null → null） */
    public static String str(Map<String, Object> args, String key) {
        Object v = args == null ? null : args.get(key);
        return v == null ? null : String.valueOf(v);
    }

    /** 从参数 Map 取字符串（值转字符串，null → 默认值） */
    public static String str(Map<String, Object> args, String key, String def) {
        String s = str(args, key);
        return s == null || s.trim().isEmpty() ? def : s;
    }

    /** path 解析：相对路径基于 root；absolute=true 时缺省返回 root */
    public static Path resolve(String root, String path, boolean absolute) {
        if (path == null || path.isEmpty()) {
            return absolute ? Paths.get(root) : null;
        }
        Path p = Paths.get(path);
        return p.isAbsolute() ? p.normalize() : Paths.get(root, path).normalize();
    }

    /** 截断字符串到 max 字符（超出加省略标记） */
    public static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "\n…（已截断）" : s;
    }

    /** 判断当前系统是否 Windows */
    public static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    /** 拼接参数 keys（供工具清单 prompt 显示参数列表） */
    public static String keysOf(Map<String, Object> parameters) {
        if (parameters == null) return "";
        Object props = parameters.get("properties");
        if (props instanceof Map) {
            java.util.Set<?> keys = ((Map<?, ?>) props).keySet();
            if (!keys.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (Object k : keys) {
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(k);
                }
                return ": " + sb;
            }
        }
        return "";
    }

    /** 读取文件内容（UTF-8） */
    public static String readFile(Path p) throws java.io.IOException {
        return new String(Files.readAllBytes(p), java.nio.charset.StandardCharsets.UTF_8);
    }

    /** 读取文件内容并截断 */
    public static String readFileTruncated(Path p, int max) throws java.io.IOException {
        return truncate(readFile(p), max);
    }
}
