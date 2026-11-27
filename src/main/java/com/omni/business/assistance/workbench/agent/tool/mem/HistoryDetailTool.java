package com.omni.business.assistance.workbench.agent.tool.mem;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.business.assistance.workbench.agent.service.AgentMemoryService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 历史详情：按 id 读取历史对话完整记录，配合长期记忆闭环 */
@Component
public class HistoryDetailTool implements AgentTool {

    @Autowired
    private AgentMemoryService agentMemoryService;

    @Override
    public String name() { return "history_detail"; }

    @Override
    public String label() { return "历史详情"; }

    @Override
    public String group() { return "mem"; }

    @Override
    public String description() {
        return "[记忆]按 id 读取历史对话完整记录（完整问题、回答、当时的所有消息）。根据【历史任务·已完成】摘要里的 [id]，读取对应那次对话的完整记录；当你需要引用某次历史任务的具体执行细节、结论原文、错误信息时使用";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("id", Map.of("type", "string", "description", "历史对话 id（来自历史摘要列表 [id] 标记）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("id"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String id = AgentToolRegistry.str(args, "id");
        if (id == null || id.isEmpty()) return AgentToolResult.fail("缺少 id 参数（来自历史摘要列表 [id] 标记）");
        if (agentMemoryService == null) return AgentToolResult.fail("记忆服务不可用");
        try {
            ObjectNode rec = agentMemoryService.getDialogue(null, id);
            if (rec == null) {
                return AgentToolResult.fail("未找到历史记录 id=" + id
                        + "（可用的 id 见【历史任务·已完成，仅供参考】摘要列表，或输出 ask 询问用户）");
            }
            String q = rec.path("question").asText("");
            String a = rec.path("answer").asText("");
            StringBuilder sb = new StringBuilder();
            sb.append("【历史对话详情 id=").append(id).append("】\n");
            if (!q.isEmpty()) sb.append("问题: ").append(q).append("\n");
            if (!a.isEmpty()) sb.append("回答: ").append(a).append("\n");
            com.fasterxml.jackson.databind.JsonNode ms = rec.get("messages");
            if (ms != null && ms.isArray()) {
                int cnt = 0;
                for (com.fasterxml.jackson.databind.JsonNode m : ms) {
                    if (cnt++ >= 30) { sb.append("…（后续消息省略）\n"); break; }
                    sb.append("[").append(m.path("role").asText("")).append("] ")
                            .append(AgentToolRegistry.truncate(m.path("content").asText(""), 500)).append("\n");
                }
            }
            return AgentToolResult.ok(AgentToolRegistry.truncate(sb.toString(), 200000));
        } catch (Exception e) {
            return AgentToolResult.fail("历史详情读取失败: " + e.getMessage());
        }
    }
}
