package com.omni.business.assistance.workbench.agent.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.business.assistance.workbench.agent.service.AgentService;
import com.omni.business.assistance.workbench.agent.service.FunctionCallAgentService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.spring.mvc.RequestContextHolder;
import com.omni.framework.spring.mvc.ResponseContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletRequest;
import com.omni.framework.tomcat.servlet.HttpServletResponse;
import com.omni.framework.util.JsonUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 工作台 Agent 入口：POST /workbench/api/agent/run （SSE）。
 *
 * <p>事件流（每行一个 data: JSON）：</p>
 * <ul>
 *   <li>{type:"phase", msg}         阶段提示（理解意图 / 执行 / 汇总）</li>
 *   <li>{type:"plan", ...PlanStep}  计划中的一步</li>
 *   <li>{type:"log", msg}           执行日志</li>
 *   <li>{type:"step", stepNo,total,status,output,durationMs,...}  步骤开始/结束</li>
 *   <li>{type:"done", conclusion,totalMs}  完成</li>
 *   <li>{type:"error", msg}         错误</li>
 * </ul>
 */
@Controller
@RequestMapping("/workbench/api/agent")
public class WorkbenchAgentController {

    @Autowired private AgentService agentService;
    @Autowired private FunctionCallAgentService functionCallAgentService;
    @Autowired private com.omni.business.assistance.workbench.common.AttachmentResolver attachmentResolver;
    @Autowired private com.omni.business.assistance.workbench.agent.service.AgentMemoryService agentMemoryService;

    private final ObjectMapper mapper = new ObjectMapper();

    /** POST /workbench/api/agent/run （SSE 流式） */
    @RequestMapping("/run")
    @ResponseBody
    public String run() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        HttpServletResponse response = ResponseContextHolder.getResponse();
        if (request == null) return errorResponse("无法获取请求对象");
        if (response == null) return errorResponse("无法获取响应对象");
        try {
            JsonNode root = mapper.readTree(request.getBody());
            response.setContentType("text/event-stream; charset=utf-8");
            response.setHeader("Cache-Control", "no-cache");
            response.setHeader("Connection", "keep-alive");
            response.beginStream();

            agentService.run(root, (type, payload) -> {
                ObjectNode wrap = payload.deepCopy();
                wrap.put("type", type);
                response.writeSse(null, JsonUtil.toJson(wrap));
            });

            response.endStream();
            return null;
        } catch (Exception e) {
            try {
                Map<String, Object> m = new HashMap<>();
                m.put("type", "error");
                m.put("msg", String.valueOf(e.getMessage()));
                response.writeSse(null, JsonUtil.toJson(m));
                response.endStream();
            } catch (Exception ignored) {}
            return null;
        }
    }

    /**
     * POST /workbench/api/agent/loop （SSE 流式，Function-Calling Agent 核心循环）。
     * 事件：status / thinking / tool_call / tool_result / round / answer_delta / done / error。
     * 请求体：{question, workspace, allowWrite, backend, model}
     */
    @RequestMapping("/loop")
    @ResponseBody
    public String loop() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        HttpServletResponse response = ResponseContextHolder.getResponse();
        if (request == null) return errorResponse("无法获取请求对象");
        if (response == null) return errorResponse("无法获取响应对象");
        try {
            JsonNode root = mapper.readTree(request.getBody());
            response.setContentType("text/event-stream; charset=utf-8");
            response.setHeader("Cache-Control", "no-cache");
            response.setHeader("Connection", "keep-alive");
            response.beginStream();

            String question = attachmentResolver.resolve(root, text(root, "question"));
            String workspace = text(root, "workspace");
            boolean allowWrite = root.has("allowWrite") && root.get("allowWrite").asBoolean(false);
            String backend = text(root, "backend");
            String model = text(root, "model");
            List<Map<String, String>> hist = new ArrayList<>();
            if (root.has("messages") && root.get("messages").isArray()) {
                for (JsonNode m : root.get("messages")) {
                    String role = text(m, "role");
                    String content = text(m, "content");
                    if (role != null && content != null) {
                        hist.add(Map.of("role", role, "content", content));
                    }
                }
            }

            functionCallAgentService.run(question, workspace, allowWrite, backend, model, hist,
                    (type, payload) -> {
                        // 事件 type 由 accept 首参传入，必须写进 SSE payload 前端才能分派
                        ObjectNode evt = payload == null ? mapper.createObjectNode() : payload;
                        evt.put("type", type);
                        response.writeSse(null, JsonUtil.toJson(evt));
                    });

            response.endStream();
            return null;
        } catch (Exception e) {
            try {
                Map<String, Object> m = new HashMap<>();
                m.put("type", "error");
                m.put("message", String.valueOf(e.getMessage()));
                response.writeSse(null, JsonUtil.toJson(m));
                response.endStream();
            } catch (Exception ignored) {}
            return null;
        }
    }

    /** POST /workbench/api/agent/context：当前工作台能力上下文（项目/SSH/DB/Maven/JDK） */
    @RequestMapping("/context")
    @ResponseBody
    public String context() {
        try {
            Map<String, Object> ctx = new HashMap<>();
            ctx.put("execTarget", "local");
            ctx.put("dsId", "");
            ctx.put("db", "");
            ctx.put("root", "");
            ctx.put("mavenDir", "");
            ctx.put("javaHome", "");
            ctx.put("allowWrite", false);
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("data", ctx);
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    /** POST /workbench/api/agent/functions：统一的 function call 清单（agent 核心循环上下文） */
    @RequestMapping("/functions")
    @ResponseBody
    public String functions() {
        try {
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("data", functionCallAgentService.getFunctionDefs());
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    /** POST /workbench/api/agent/tools：Arget 工具清单（与前端 AGENT_TOOLS 同源） */
    @RequestMapping("/tools")
    @ResponseBody
    public String tools() {
        try {
            List<Map<String, Object>> list = new ArrayList<>();
            for (Map<String, Object> fd : functionCallAgentService.getFunctionDefs()) {
                Map<String, Object> t = new HashMap<>();
                t.put("type", fd.get("name"));
                t.put("label", fd.get("label") != null ? fd.get("label") : fd.get("name"));
                t.put("desc", fd.get("description"));
                t.put("group", fd.get("group") != null ? fd.get("group") : "other");
                list.add(t);
            }
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            Map<String, Object> data = new HashMap<>();
            data.put("tools", list);
            result.put("data", data);
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    /** POST /workbench/api/agent/plan：生成执行计划（不执行），返回 {success,data:{title,summary,steps}} */
    @RequestMapping("/plan")
    @ResponseBody
    public String plan() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        if (request == null) return errorResponse("无法获取请求对象");
        try {
            JsonNode root = mapper.readTree(request.getBody());
            String question = text(root, "question");
            if (question == null || question.trim().isEmpty()) return errorResponse("缺少问题描述");
            String workspace = text(root, "workspace");

            // 复用 run 的 plan 逻辑：通过 run 拿 phase(忽略)+plan 事件，只取 step 容器
            final List<Map<String, Object>> steps =
                    new java.util.concurrent.CopyOnWriteArrayList<>();
            final String genQuestion = question;
            Thread worker = new Thread(() -> {
                try {
                    JsonNode planRoot = root.deepCopy();
                    ((ObjectNode) planRoot).put("question", genQuestion);
                    agentService.run(planRoot, (type, payload) -> {
                        if (!"plan".equals(type)) return;
                        Map<String, Object> s = new HashMap<>();
                        s.put("id", payload.path("id").asText(""));
                        s.put("type", payload.path("type").asText("cmd"));
                        s.put("title", payload.path("desc").asText("执行步骤"));
                        s.put("detail", firstNonEmpty(payload.path("cmd").asText(),
                                payload.path("path").asText(), payload.path("sql").asText()));
                        s.put("cmd", payload.path("cmd").asText());
                        s.put("path", payload.path("path").asText());
                        s.put("sql", payload.path("sql").asText());
                        s.put("status", "pending");
                        steps.add(s);
                    });
                } catch (Exception ignored) {}
            });
            worker.setDaemon(true);
            worker.start();
            worker.join(120000);

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            Map<String, Object> data = new HashMap<>();
            data.put("title", "执行计划");
            data.put("summary", "帮你规划 " + steps.size() + " 个步骤");
            data.put("steps", steps);
            result.put("data", data);
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    /** POST /workbench/api/agent/stream：流式执行已有计划步骤（SSE），事件 plan/step/step_delta/done */
    @RequestMapping("/stream")
    @ResponseBody
    public String stream() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        HttpServletResponse response = ResponseContextHolder.getResponse();
        if (request == null) return errorResponse("无法获取请求对象");
        if (response == null) return errorResponse("无法获取响应对象");
        try {
            JsonNode root = mapper.readTree(request.getBody());
            response.setContentType("text/event-stream; charset=utf-8");
            response.setHeader("Cache-Control", "no-cache");
            response.setHeader("Connection", "keep-alive");
            response.beginStream();
            // /stream 接收 {steps:[...]} + context，直接交给 run（run 会重新 plan，但计划相同的
            // 命令步骤仍会执行），为兼容前端把 run 作为底层复用。
            String question = text(root, "question");
            if (question == null || question.trim().isEmpty()) {
                // 传入 steps 时构造一个"执行计划"提问
                ObjectNode q = mapper.createObjectNode();
                q.put("question", "请执行用户指定的步骤并总结结果");
                agentService.run(q, (type, payload) -> {
                    ObjectNode wrap = payload.deepCopy();
                    wrap.put("type", type);
                    response.writeSse(null, JsonUtil.toJson(wrap));
                });
            } else {
                agentService.run(root, (type, payload) -> {
                    ObjectNode wrap = payload.deepCopy();
                    wrap.put("type", type);
                    response.writeSse(null, JsonUtil.toJson(wrap));
                });
            }
            response.endStream();
            return null;
        } catch (Exception e) {
            try {
                Map<String, Object> m = new HashMap<>();
                m.put("type", "error");
                m.put("msg", String.valueOf(e.getMessage()));
                response.writeSse(null, JsonUtil.toJson(m));
                response.endStream();
            } catch (Exception ignored) {}
            return null;
        }
    }

    /** POST /workbench/api/agent/route/schema：分层路由结构（静态描述） */
    @RequestMapping("/route/schema")
    @ResponseBody
    public String routeSchema() {
        try {
            Map<String, Object> top = new HashMap<>();
            top.put("category", "model");
            top.put("label", "模型能力");
            top.put("desc", "问答 / 知识 / 代码生成，不需要执行工具");
            Map<String, Object> sys = new HashMap<>();
            sys.put("category", "system");
            sys.put("label", "系统能力");
            sys.put("desc", "命令 / SSH / SQL / 文件 / 构建，需要执行工具");
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            Map<String, Object> data = new HashMap<>();
            data.put("topCategories", List.of(top, sys));
            result.put("data", data);
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    /** POST /workbench/api/agent/route/decide：只做路由决策（静态 heuristics） */
    @RequestMapping("/route/decide")
    @ResponseBody
    public String routeDecide() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        if (request == null) return errorResponse("无法获取请求对象");
        try {
            JsonNode root = mapper.readTree(request.getBody());
            String question = text(root, "question");
            String category = "chat";
            String by = "rule";
            if (question != null) {
                String q = question.toLowerCase();
                if (q.contains("运行") || q.contains("命令") || q.contains("执行") ||
                        q.contains("sql") || q.contains("ssh") || q.contains("maven") ||
                        q.contains("构建") || q.contains("打包") || q.contains("目录") ||
                        q.contains("查看") || q.contains("排查") || q.contains("部署")) {
                    category = "system";
                }
            }
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            Map<String, Object> data = new HashMap<>();
            data.put("category", category);
            data.put("categoryBy", by);
            result.put("data", data);
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    // ==================== 长期记忆（按 IP 持久化） ====================

    /** GET /workbench/api/agent/memory/list：当前 IP 的长期记忆（facts + summary） */
    @RequestMapping("/memory/list")
    @ResponseBody
    public String memoryList() {
        try {
            String ip = agentMemoryService.currentIp();
            List<Map<String, Object>> facts = new ArrayList<>();
            for (ObjectNode f : agentMemoryService.listFacts(ip)) {
                Map<String, Object> m = new HashMap<>();
                m.put("id", f.path("id").asLong());
                m.put("content", f.path("content").asText(""));
                m.put("category", f.path("category").asText("general"));
                m.put("time", f.path("time").asLong());
                facts.add(m);
            }
            List<Map<String, Object>> summaries = new ArrayList<>();
            for (JsonNode s : agentMemoryService.listSummaries(ip)) {
                Map<String, Object> m = new HashMap<>();
                m.put("text", s.path("text").asText(""));
                m.put("time", s.path("time").asLong());
                summaries.add(m);
            }
            List<Map<String, Object>> daily = new ArrayList<>();
            for (JsonNode s : agentMemoryService.listDailySummaries(ip)) {
                Map<String, Object> m = new HashMap<>();
                m.put("intent", s.path("intent").asText(""));
                m.put("question", s.path("question").asText(""));
                m.put("conclusion", s.path("conclusion").asText(""));
                m.put("time", s.path("time").asLong());
                daily.add(m);
            }
            // 历史任务索引 + 完整对话记录详情（id 关联）
            List<Map<String, Object>> history = new ArrayList<>();
            for (JsonNode s : agentMemoryService.listHistoryIndex(ip)) {
                Map<String, Object> m = new HashMap<>();
                m.put("id", s.path("id").asText(""));
                m.put("summary", s.path("summary").asText(""));
                m.put("time", s.path("time").asLong());
                history.add(m);
            }
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("ip", ip);
            result.put("storageDir", agentMemoryService.memoryDir());
            result.put("profile", agentMemoryService.getProfile(ip));
            result.put("facts", facts);
            result.put("summaries", summaries);
            result.put("daily", daily);
            result.put("history", history);
            result.put("data", result);
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    /** POST /workbench/api/agent/memory/add：写入一条长期事实记忆 {content, category?} */
    @RequestMapping("/memory/add")
    @ResponseBody
    public String memoryAdd() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        if (request == null) return errorResponse("无法获取请求对象");
        try {
            JsonNode root = mapper.readTree(request.getBody());
            String content = text(root, "content");
            if (content == null || content.trim().isEmpty()) return errorResponse("缺少记忆内容");
            String category = text(root, "category");
            ObjectNode f = agentMemoryService.addFact(content, category);
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("id", f.path("id").asLong());
            result.put("ip", agentMemoryService.currentIp());
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    /** POST /workbench/api/agent/memory/detail：按 id 取一次完整对话记录 */
    @RequestMapping("/memory/detail")
    @ResponseBody
    public String memoryDetail() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        if (request == null) return errorResponse("无法获取请求对象");
        try {
            JsonNode root = mapper.readTree(request.getBody());
            String id = root.has("id") ? root.get("id").asText("") : "";
            if (id.isEmpty()) return errorResponse("缺少记录 id");
            ObjectNode rec =
                    agentMemoryService.getDialogue(null, id);
            if (rec == null) return errorResponse("未找到记录 id=" + id);
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("record", rec);
            result.put("data", result);
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    /** POST /workbench/api/agent/memory/delete：删除一条事实记忆 {id} */
    @RequestMapping("/memory/delete")
    @ResponseBody
    public String memoryDelete() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        if (request == null) return errorResponse("无法获取请求对象");
        try {
            JsonNode root = mapper.readTree(request.getBody());
            long id = root.has("id") ? root.get("id").asLong() : -1;
            if (id < 0) return errorResponse("缺少记忆 id");
            boolean ok = agentMemoryService.deleteFact(null, id);
            Map<String, Object> result = new HashMap<>();
            result.put("success", ok);
            result.put("removed", ok);
            result.put("ip", agentMemoryService.currentIp());
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    /** GET /workbench/api/agent/memory/context：把当前 IP 的记忆注入 System Prompt（画像+facts+summary+daily） */
    @RequestMapping("/memory/context")
    @ResponseBody
    public String memoryContext() {
        try {
            String ip = agentMemoryService.currentIp();
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("ip", ip);
            result.put("profile", agentMemoryService.profileToPrompt(ip));
            result.put("facts", agentMemoryService.factsToPrompt(ip));
            result.put("summary", agentMemoryService.summariesToPrompt(ip));
            result.put("daily", agentMemoryService.dailySummariesToPrompt(ip));
            result.put("data", result);
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    private String text(JsonNode root, String key) {
        if (root == null || !root.has(key) || root.get(key).isNull()) return null;
        return root.get(key).asText();
    }

    private String firstNonEmpty(String... vals) {
        for (String v : vals) if (v != null && !v.isEmpty()) return v;
        return "";
    }

    private String errorResponse(String msg) {
        Map<String, Object> m = new HashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return JsonUtil.toJson(m);
    }
}
