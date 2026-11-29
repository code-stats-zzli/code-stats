package com.omni.business.assistance.three3d.controller;

import com.omni.business.assistance.three3d.service.RenderResourceService;
import com.omni.business.assistance.three3d.service.ThreeDGraphService;
import com.omni.framework.spring.annotation.*;
import com.omni.framework.util.JsonUtil;
import com.omni.framework.util.ParamUtils;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;

import java.util.*;

@Controller
@RequestMapping("/3d/api")
public class ThreeDController {
    private static final Logger log = LoggerFactory.getLogger(ThreeDController.class);

    @Autowired
    private ThreeDGraphService threeDGraphService;

    @Autowired
    private RenderResourceService renderResourceService;

    // ==================== 真实依赖图（统一 3D 工作台数据入口） ====================
    @RequestMapping("/graph")
    @ResponseBody
    public String getGraph() {
        Map<String, String> params = ParamUtils.parseQueryParams();
        params.putIfAbsent("rootDir", System.getProperty("user.dir"));
        params.putIfAbsent("extensions", "java");
        params.putIfAbsent("excludeComments", "true");
        params.putIfAbsent("threadCount", String.valueOf(Runtime.getRuntime().availableProcessors()));
        Map<String, Object> data = threeDGraphService.getGraphData(params);
        int limit = parseInt(params.get("limit"), 240);
        return JsonUtil.toJson(limitGraph(data, limit));
    }

    @RequestMapping("/classes")
    @ResponseBody
    public String getClasses() {
        Map<String, String> params = ParamUtils.parseQueryParams();
        params.putIfAbsent("rootDir", System.getProperty("user.dir"));
        params.putIfAbsent("extensions", "java");
        params.putIfAbsent("excludeComments", "true");
        List<String> names = threeDGraphService.getClassNames(params);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("classes", names);
        return JsonUtil.toJson(result);
    }

    private static int parseInt(String value, int fallback) {
        try { return value == null ? fallback : Math.max(1, Integer.parseInt(value)); }
        catch (Exception e) { return fallback; }
    }

    /** 前端不做无限量渲染：按度数保留前 limit 个节点，并同步过滤边。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> limitGraph(Map<String, Object> data, int limit) {
        Object nodesObj = data.get("nodes");
        Object linksObj = data.get("links");
        if (!(nodesObj instanceof List) || !(linksObj instanceof List)) return data;
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (Object o : (List<Object>) nodesObj) {
            if (o instanceof Map) nodes.add((Map<String, Object>) o);
        }
        if (nodes.size() <= limit) return data;

        Map<String, Integer> degree = new HashMap<>();
        for (Object o : (List<Object>) linksObj) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> link = (Map<String, Object>) o;
            String s = String.valueOf(link.get("source"));
            String t = String.valueOf(link.get("target"));
            degree.merge(s, 1, Integer::sum);
            degree.merge(t, 1, Integer::sum);
        }
        nodes.sort((a, b) -> {
            int da = degree.getOrDefault(String.valueOf(a.get("id")), 0);
            int db = degree.getOrDefault(String.valueOf(b.get("id")), 0);
            if (da != db) return Integer.compare(db, da);
            return String.valueOf(a.get("id")).compareTo(String.valueOf(b.get("id")));
        });
        List<Map<String, Object>> kept = new ArrayList<>(nodes.subList(0, limit));
        Set<String> ids = new HashSet<>();
        for (Map<String, Object> n : kept) ids.add(String.valueOf(n.get("id")));
        List<Map<String, Object>> links = new ArrayList<>();
        for (Object o : (List<Object>) linksObj) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> link = (Map<String, Object>) o;
            if (ids.contains(String.valueOf(link.get("source"))) && ids.contains(String.valueOf(link.get("target")))) {
                links.add(link);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>(data);
        result.put("nodes", kept);
        result.put("links", links);
        result.put("truncated", true);
        result.put("renderedNodes", kept.size());
        result.put("renderedEdges", links.size());
        return result;
    }

    // ==================== 统一渲染引擎配置 ====================
    @RequestMapping("/engine/config")
    @ResponseBody
    public String getEngineConfig() {
        Map<String, String> params = ParamUtils.parseQueryParams();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("config", renderResourceService.getEngineConfig(params.get("name")));
        return JsonUtil.toJson(result);
    }

    @RequestMapping("/engine/configs")
    @ResponseBody
    public String listEngineConfigs() {
        return JsonUtil.toJson(renderResourceService.listEngineConfigs());
    }

    @RequestMapping("/engine/config/save")
    @ResponseBody
    public String saveEngineConfig(@RequestBody Map<String, Object> body) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            result.put("success", true);
            result.put("saved", renderResourceService.saveEngineConfig(
                    String.valueOf(body.get("name")), body.get("config")));
        } catch (Exception e) {
            result.put("success", false);
            result.put("error", e.getMessage());
        }
        return JsonUtil.toJson(result);
    }

    // ==================== 场景存储 ====================
    @RequestMapping("/scenes")
    @ResponseBody
    public String listScenes() {
        return JsonUtil.toJson(renderResourceService.listScenes());
    }

    @RequestMapping("/scene/get")
    @ResponseBody
    public String getScene() {
        Map<String, String> params = ParamUtils.parseQueryParams();
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> scene = renderResourceService.getScene(params.get("id"));
        result.put("success", scene != null);
        result.put("scene", scene);
        return JsonUtil.toJson(result);
    }

    @RequestMapping("/scene/save")
    @ResponseBody
    public String saveScene(@RequestBody Map<String, Object> body) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            result.put("success", true);
            result.put("scene", renderResourceService.saveScene(
                    stringOf(body.get("id")), stringOf(body.get("name")),
                    stringOf(body.get("mode")), body.get("config")));
        } catch (Exception e) {
            result.put("success", false);
            result.put("error", e.getMessage());
        }
        return JsonUtil.toJson(result);
    }

    @RequestMapping("/scene/delete")
    @ResponseBody
    public String deleteScene(@RequestBody Map<String, Object> body) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", renderResourceService.deleteScene(stringOf(body.get("id"))));
        return JsonUtil.toJson(result);
    }

    private static String stringOf(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    // ==================== 柱状图接口 ====================
    @RequestMapping("/bar-data")
    @ResponseBody
    public String getBarData() {
        Map<String, String> params = ParamUtils.parseQueryParams();
        params.putIfAbsent("rootDir", System.getProperty("user.dir"));
        params.putIfAbsent("extensions", "java");
        params.putIfAbsent("excludeComments", "true");
        params.putIfAbsent("threadCount", String.valueOf(Runtime.getRuntime().availableProcessors()));
        Map<String, Object> barData = threeDGraphService.getBarData(params);
        return JsonUtil.toJson(barData);
    }

    // ==================== 模块信息接口 ====================
    @RequestMapping("/modules")
    @ResponseBody
    public String getModules() {
        List<Map<String, Object>> modules = new ArrayList<>();
        modules.add(createModule("轻量 Web 框架", "⚙️", "自研 IoC/MVC，嵌入式 Tomcat，连接池，MyBatis 风格映射"));
        modules.add(createModule("数据库管理", "🗄️", "JDBC 元数据服务，树形导航，表结构查看，数据预览"));
        modules.add(createModule("代码分析", "📊", "多线程行数统计，语言识别，注释排除，复杂度估算"));
        modules.add(createModule("目录管理", "📁", "虚拟文件系统，上传下载，在线编辑，安全路径校验"));
        modules.add(createModule("智能 Agent", "🤖", "集成 Ollama/DeepSeek，项目助手，知识库问答"));
        modules.add(createModule("API 调试", "🔌", "Swagger 风格文档，在线请求调试，自定义请求"));
        return JsonUtil.toJson(modules);
    }

    private Map<String, Object> createModule(String name, String icon, String desc) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("icon", icon);
        m.put("description", desc);
        return m;
    }

    // ==================== 项目调用链数据接口 ====================
    @RequestMapping("/call-chain")
    @ResponseBody
    public String getCallChain() {
        Map<String, String> params = ParamUtils.parseQueryParams();
        params.putIfAbsent("rootDir", System.getProperty("user.dir"));
        params.putIfAbsent("extensions", "java");
        params.putIfAbsent("excludeComments", "true");
        params.putIfAbsent("threadCount", String.valueOf(Runtime.getRuntime().availableProcessors()));
        try {
            Map<String, Object> data = threeDGraphService.getCallChainData(params);
            return JsonUtil.toJson(data);
        } catch (Exception e) {
            log.error("获取调用链数据失败", e);
            Map<String, Object> err = new HashMap<>();
            err.put("error", e.getMessage());
            return JsonUtil.toJson(err);
        }
    }

    // ==================== 新增：内置系统全链路数据接口 ====================
    @RequestMapping("/system-call-chain")
    @ResponseBody
    public String getSystemCallChain() {
        try {
            Map<String, Object> data = threeDGraphService.getSystemCallChainData();
            return JsonUtil.toJson(data);
        } catch (Exception e) {
            log.error("获取系统全链路数据失败", e);
            Map<String, Object> err = new HashMap<>();
            err.put("error", e.getMessage());
            return JsonUtil.toJson(err);
        }
    }

    // ==================== 新增：动态调用链追踪（模拟） ====================
    /**
     * 获取模拟的调用链追踪数据（用于流光动画）
     * GET /3d/api/trace
     * 返回示例：包含节点、边、路径顺序、总耗时
     */
    @RequestMapping("/trace")
    @ResponseBody
    public String getTrace() {
        // 模拟调用链（按顺序）
        List<String> tracePath = Arrays.asList(
                "Bootstrap",
                "SpringApplication",
                "Catalina",
                "Connector",
                "Request",
                "Response",
                "DispatcherServlet",
                "HandlerMapping",
                "ParamBinder",
                "AgentController",
                "AIChatService",
                "JdbcTemplate",
                "DataSourceUtils",
                "SimpleDataSource",
                "PooledConnection"
        );

        // 节点定义（名称、类型、颜色）
        List<Map<String, Object>> nodes = new ArrayList<>();
        Map<String, String> colorMap = new HashMap<>();
        colorMap.put("Bootstrap", "#9a9a9a");
        colorMap.put("SpringApplication", "#9a9a9a");
        colorMap.put("Catalina", "#9a9a9a");
        colorMap.put("Connector", "#9a9a9a");
        colorMap.put("Request", "#9a9a9a");
        colorMap.put("Response", "#9a9a9a");
        colorMap.put("DispatcherServlet", "#9a9a9a");
        colorMap.put("HandlerMapping", "#9a9a9a");
        colorMap.put("ParamBinder", "#9a9a9a");
        colorMap.put("AgentController", "#22c55e");
        colorMap.put("AIChatService", "#22c55e");
        colorMap.put("JdbcTemplate", "#f59e0b");
        colorMap.put("DataSourceUtils", "#f59e0b");
        colorMap.put("SimpleDataSource", "#f59e0b");
        colorMap.put("PooledConnection", "#f59e0b");

        // 计算节点位置（分层：前5个在y=4，中间5个在y=0，最后5个在y=-4，水平均匀分布）
        int total = tracePath.size();
        double spacingX = 3.0;
        for (int i = 0; i < total; i++) {
            String name = tracePath.get(i);
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", name);
            node.put("label", name);
            // 根据索引分配层级
            double y;
            if (i < 5) y = 4;
            else if (i < 10) y = 0;
            else y = -4;
            // 水平位置居中
            double x = (i - (total - 1) / 2.0) * spacingX;
            double z = 0;
            node.put("x", x);
            node.put("y", y);
            node.put("z", z);
            node.put("color", colorMap.getOrDefault(name, "#9a9a9a"));
            node.put("type", i < 5 ? "controller" : (i < 10 ? "service" : "mapper"));
            nodes.add(node);
        }

        // 边：按顺序连接相邻节点
        List<Map<String, String>> links = new ArrayList<>();
        for (int i = 0; i < total - 1; i++) {
            Map<String, String> link = new HashMap<>();
            link.put("source", tracePath.get(i));
            link.put("target", tracePath.get(i + 1));
            links.add(link);
        }

        // 随机生成总耗时（100-500ms），用于粒子速度模拟
        long durationMs = 100 + (long)(Math.random() * 400);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("nodes", nodes);
        result.put("links", links);
        result.put("tracePath", tracePath);
        result.put("durationMs", durationMs);
        return JsonUtil.toJson(result);
    }
}