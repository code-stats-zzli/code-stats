package com.omni.business.assistance.workbench.agent.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.workbench.agent.service.AgentApiCatalog;
import com.omni.business.assistance.workbench.agent.service.AgentFunctionLoop;
import com.omni.business.assistance.workbench.agent.service.AgentFunctionManifest;
import com.omni.business.assistance.workbench.agent.service.AgentContextService;
import com.omni.business.assistance.workbench.agent.service.AgentLoopService;
import com.omni.business.assistance.workbench.agent.service.AgentPlanner;
import com.omni.business.assistance.workbench.agent.service.AgentRouteLoop;
import com.omni.business.assistance.workbench.agent.service.AgentRouteSchema;
import com.omni.business.assistance.workbench.agent.service.AgentRunner;
import com.omni.business.assistance.workbench.agent.service.AgentToolRegistry;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.spring.mvc.ResponseContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletResponse;
import com.omni.framework.util.JsonUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Agent 能力入口：
 *   POST /workbench/api/agent/plan   —— 生成执行计划（不执行，供前端确认）
 *   POST /workbench/api/agent/stream —— 执行计划，SSE 推送每步状态与实时输出
 */
@Controller
@RequestMapping("/workbench/api")
public class AgentController {

    @Autowired private AgentPlanner planner;
    @Autowired private AgentRunner runner;
    @Autowired private AgentLoopService loopService;
    @Autowired private AgentContextService contextService;
    @Autowired private AgentToolRegistry toolRegistry;
    @Autowired private AgentRouteSchema schema;
    @Autowired private AgentRouteLoop routeLoop;
    @Autowired private AgentFunctionLoop functionLoop;
    @Autowired private AgentFunctionManifest functionManifest;
    @Autowired private AgentApiCatalog apiCatalog;
    @Autowired private WbStore store;

    private final ObjectMapper mapper = new ObjectMapper();

    /** 规划：把需求拆成可执行步骤 */
    @RequestMapping("/agent/plan")
    @ResponseBody
    public String plan() {
        try {
            JsonNode root = store.parseBody();
            AgentPlanner.Plan plan = planner.plan(root);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("title", plan.title);
            data.put("summary", plan.summary);
            data.put("planner", plan.planner);
            data.put("steps", plan.steps);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("count", plan.steps.size());
            result.put("plan", data);
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    /** 执行：SSE 流式推送 */
    @RequestMapping("/agent/stream")
    public void stream() {
        HttpServletResponse response = ResponseContextHolder.getResponse();
        if (response == null) return;
        long start = System.currentTimeMillis();
        AtomicBoolean dropped = new AtomicBoolean(false);

        try {
            JsonNode root = store.parseBody();
            response.beginStream("text/event-stream; charset=utf-8");

            // 未显式给出步骤时，先按问题生成计划
            AgentPlanner.Plan plan = planner.plan(root);
            Map<String, Object> planEvt = new LinkedHashMap<>();
            planEvt.put("type", "plan");
            planEvt.put("title", plan.title);
            planEvt.put("summary", plan.summary);
            planEvt.put("planner", plan.planner);
            planEvt.put("steps", plan.steps);
            write(response, planEvt, dropped);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("steps", plan.steps);
            JsonNode runRoot = mapper.valueToTree(payload);

            String summary = runner.run(runRoot, evt -> write(response, evt, dropped));

            Map<String, Object> done = new LinkedHashMap<>();
            done.put("type", "done");
            done.put("text", summary);
            done.put("durationMs", System.currentTimeMillis() - start);
            write(response, done, dropped);
            try { response.endStream(); } catch (Exception ignore) {}
        } catch (Exception e) {
            try {
                if (!response.isCommitted()) response.beginStream("text/event-stream; charset=utf-8");
                Map<String, Object> err = new LinkedHashMap<>();
                err.put("type", "error");
                err.put("message", e.getMessage() == null ? "未知错误" : e.getMessage());
                write(response, err, dropped);
                response.endStream();
            } catch (Exception ignore) {}
        }
    }

    /**
     * 多轮 Agent 循环：模型获取真实能力上下文 → 规划 → 执行 → 结果回灌 → 再规划。
     * SSE 事件：status / round / step / step_delta / round_done / answer / done / error
     */
    @RequestMapping("/agent/loop")
    public void loop() {
        HttpServletResponse response = ResponseContextHolder.getResponse();
        if (response == null) return;
        AtomicBoolean dropped = new AtomicBoolean(false);
        try {
            JsonNode root = store.parseBody();
            response.beginStream("text/event-stream; charset=utf-8");
            // 把客户端断开状态传入循环：前端点"停止"后，本地推理会尽快中止、释放 CPU
            loopService.run(root, evt -> write(response, evt, dropped), dropped::get);
            try { response.endStream(); } catch (Exception ignore) {}
        } catch (Exception e) {
            try {
                if (!response.isCommitted()) response.beginStream("text/event-stream; charset=utf-8");
                Map<String, Object> err = new LinkedHashMap<>();
                err.put("type", "error");
                err.put("message", e.getMessage() == null ? "未知错误" : e.getMessage());
                write(response, err, dropped);
                response.endStream();
            } catch (Exception ignore) {}
        }
    }

    /**
     * 真正的函数调用 Agent 闭环：模型输出 function_call → 校验 → 执行真实 API → 回灌 → 循环。
     * SSE 事件额外包含 function（函数名+参数）、report（结构化终止报告）。
     */
    @RequestMapping("/agent/function-loop")
    public void functionLoop() {
        HttpServletResponse response = ResponseContextHolder.getResponse();
        if (response == null) return;
        AtomicBoolean dropped = new AtomicBoolean(false);
        try {
            JsonNode root = store.parseBody();
            response.beginStream("text/event-stream; charset=utf-8");
            functionLoop.run(root, evt -> write(response, evt, dropped), dropped::get);
            try { response.endStream(); } catch (Exception ignore) {}
        } catch (Exception e) {
            try {
                if (!response.isCommitted()) response.beginStream("text/event-stream; charset=utf-8");
                Map<String, Object> err = new LinkedHashMap<>();
                err.put("type", "error");
                err.put("message", e.getMessage() == null ? "未知错误" : e.getMessage());
                write(response, err, dropped);
                response.endStream();
            } catch (Exception ignore) {}
        }
    }

    /** 函数调用清单：内置能力 + swag 真实 API 模块，带 JSON Schema（供前端展示 / 模型消费） */
    @RequestMapping("/agent/functions")
    @ResponseBody
    public String functions() {
        try {
            Map<String, Object> ctx = contextService.build();
            String root = ctx.get("root") == null ? "" : String.valueOf(ctx.get("root"));
            return store.ok(functionManifest.contract(root));
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    /**
     * 能力方向列表：依据 swag 真实 API 自动生成，按模块分组，每个函数带真实 method/path/参数。
     * 这是 Agent 能调用的「系统方法清单」——调用时经系统内部接口回到真实 Controller。
     */
    @RequestMapping("/agent/catalog")
    @ResponseBody
    public String catalog() {
        try {
            return store.ok(apiCatalog.contract());
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    /** 生成某个模块的系统 API 函数 tools 定义（给模型做 function call 的子集） */
    @RequestMapping("/agent/catalog/tools")
    @ResponseBody
    public String catalogTools() {
        try {
            JsonNode root = store.parseBody();
            String module = root.path("module").asText("").trim();
            List<Map<String, Object>> defs = apiCatalog.definitionsOf(module);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("module", module);
            data.put("tools", defs);
            data.put("count", defs.size());
            return store.ok(data);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    /** 直接调用一个函数（不经过模型）：用于验证清单里的每个函数确实能跑通 */
    @RequestMapping("/agent/functions/invoke")
    @ResponseBody
    public String invokeFunction() {
        try {
            JsonNode root = store.parseBody();
            String name = root.path("name").asText("").trim();
            Map<String, Object> args = new LinkedHashMap<>();
            JsonNode a = root.path("arguments");
            if (a.isObject()) a.fields().forEachRemaining(e -> args.put(e.getKey(), e.getValue().asText()));
            Map<String, Object> ctx = contextService.build();
            String dir = root.path("cwd").asText("");
            if (dir.isEmpty()) dir = ctx.get("root") == null ? "" : String.valueOf(ctx.get("root"));
            return store.ok(functionManifest.invoke(name, args, dir));
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    /** 统一工具清单（供前端展示，与 system prompt 同源） */
    @RequestMapping("/agent/tools")
    @ResponseBody
    public String tools() {
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("tools", toolRegistry.toList());
            data.put("count", toolRegistry.all().size());
            data.put("modules", moduleList());
            return store.ok(data);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    /**
     * 分层路由结构：顶层类别（模型能力 / 系统能力）、chat 子类、模块家族（内置能力 + swag 真实模块）、
     * 每跳的 JSON 契约。前端据此渲染"系统是怎么理解问题的"，调 prompt 时也用它对齐结构。
     */
    @RequestMapping("/agent/route/schema")
    @ResponseBody
    public String routeSchema() {
        try {
            Map<String, Object> ctx = contextService.build();
            String root = ctx.get("root") == null ? "" : String.valueOf(ctx.get("root"));
            return store.ok(schema.contract(root));
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    /**
     * 只做路由决策、不执行工具：用于观察"这个问题会被分到哪个类别/哪个模块"，
     * 也方便在不产生副作用的前提下调整 prompt。
     */
    @RequestMapping("/agent/route/decide")
    @ResponseBody
    public String routeDecide() {
        try {
            JsonNode root = store.parseBody();
            String question = root.path("question").asText("").trim();
            if (question.isEmpty()) return store.error("缺少 question");
            String backend = root.path("backend").asText("");
            String model = root.path("model").asText("");
            Map<String, Object> data = routeLoop.decideOnly(question, backend, model);
            data.put("question", question);
            return store.ok(data);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    private List<Map<String, Object>> moduleList() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AgentToolRegistry.Module m : toolRegistry.modules()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", m.id);
            x.put("label", m.label);
            x.put("desc", m.desc);
            x.put("tools", toolRegistry.toolTypesOf(m.id));
            out.add(x);
        }
        return out;
    }

    /** 当前 Agent 能力上下文（供前端展示，不含密码） */
    @RequestMapping("/agent/context")
    @ResponseBody
    public String context() {
        try {
            return store.ok(contextService.build());
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    private synchronized void write(HttpServletResponse response, Map<String, Object> evt, AtomicBoolean dropped) {
        if (dropped.get()) return;
        try {
            response.writeStream("data: " + mapper.writeValueAsString(evt) + "\n\n");
        } catch (Exception e) {
            dropped.set(true); // 客户端断开
        }
    }
}
