package com.omni.business.assistance.workbench.agent.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.workbench.agent.service.AgentPlanner;
import com.omni.business.assistance.workbench.agent.service.AgentRunner;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.spring.mvc.ResponseContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletResponse;
import com.omni.framework.util.JsonUtil;

import java.util.LinkedHashMap;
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

    private void write(HttpServletResponse response, Map<String, Object> evt, AtomicBoolean dropped) {
        if (dropped.get()) return;
        try {
            response.writeStream("data: " + mapper.writeValueAsString(evt) + "\n\n");
        } catch (Exception e) {
            dropped.set(true); // 客户端断开
        }
    }
}
