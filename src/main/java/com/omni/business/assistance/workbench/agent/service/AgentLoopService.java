package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.agent.service.AIChatService;
import com.omni.business.assistance.workbench.agent.service.AgentContextService;
import com.omni.business.assistance.workbench.agent.service.AgentPlanParser;
import com.omni.business.assistance.workbench.agent.service.AgentPlanner;
import com.omni.business.assistance.workbench.agent.service.AgentRunner;
import com.omni.business.assistance.workbench.agent.service.AgentPlanParser.Result;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Agent 多轮循环（L2）：模型规划 → 工具执行 → 结果回灌 → 再规划，直到给出最终答案。
 *
 * <p>模型不可用时自动降级到 {@link AgentPlanner} 的规则规划（L3），保证离线也能执行
 * 代码块与常见运维命令。所有事件通过 SSE 推送，前端逐轮渲染。</p>
 */
@Service
public class AgentLoopService {

    private static final Logger log = LoggerFactory.getLogger(AgentLoopService.class);
    private static final int MAX_ROUNDS = 6;
    private static final int MAX_HISTORY = 10;
    /** 思考心跳节流阈值：累积到该字符数才推送一次，避免 SSE 事件刷屏 */
    private static final int HEARTBEAT_CHARS = 80;

    @Autowired private AIChatService aiChatService;
    @Autowired private AgentContextService contextService;
    @Autowired private AgentPlanParser parser;
    @Autowired private AgentPlanner rulePlanner;
    @Autowired private AgentRunner runner;
    @Autowired private TokenBudgetService tokenBudget;

    private final ObjectMapper mapper = new ObjectMapper();

    public void run(JsonNode root, Consumer<Map<String, Object>> emit) {
        run(root, emit, () -> false);
    }

    /**
     * 带取消检测的入口。{@code cancelled} 每读到一段模型输出就检测一次，
     * 前端断开（Controller 里的 dropped）时尽快中止本地推理，释放 CPU。
     */
    public void run(JsonNode root, Consumer<Map<String, Object>> emit, BooleanSupplier cancelled) {
        long started = System.currentTimeMillis();
        long deadlineMs = readLong("agent.loop.deadline.seconds", 180) * 1000L;
        Map<String, Object> ctx = contextService.build();
        String question = root.path("question").asText("");
        String sessionId = root.path("sessionId").asText("agent-" + System.currentTimeMillis());
        String backend = root.has("backend") && !root.path("backend").asText("").isEmpty()
                ? root.path("backend").asText() : null;
        String model = root.has("model") && !root.path("model").asText("").isEmpty()
                ? root.path("model").asText() : null;
        double temperature = root.has("temperature") ? root.path("temperature").asDouble(0.3) : 0.3;
        int defaultRounds = readInt("agent.loop.maxRounds", 2);
        int reqRounds = root.has("maxRounds") && root.path("maxRounds").isInt()
                ? root.path("maxRounds").asInt() : defaultRounds;
        int maxRounds = Math.max(1, Math.min(reqRounds, MAX_ROUNDS));
        String useBackend = (backend != null && !backend.isEmpty()) ? backend : resolveDefaultBackend();
        int window = tokenBudget.windowOf(useBackend);

        emit(emit, "status", "text", "正在读取项目、SSH、数据库与环境能力…");

        List<Map<String, String>> history = new ArrayList<>();
        Map<String, String> systemMsg = new LinkedHashMap<>();
        systemMsg.put("role", "system");
        systemMsg.put("content", contextService.systemPrompt(ctx));
        history.add(systemMsg);
        appendHistory(history, root);

        int rounds = 0;
        String finalText = "";
        String toolResults = "";
        boolean modelFailed = false;

        for (int round = 1; round <= maxRounds; round++) {
            // 全局时限：到点强制收尾，避免本地弱模型长时间挂起
            if (System.currentTimeMillis() - started > deadlineMs) {
                emit(emit, "status", "text", "已达到时间上限（" + (deadlineMs / 1000) +
                        "s），正在基于已有结果整理答案…");
                break;
            }
            // 前端已断开 → 立即停止，不再发起新一轮本地推理
            if (cancelled.getAsBoolean()) {
                emit(emit, "status", "text", "已收到停止指令。");
                break;
            }
            rounds = round;
            String prompt = round == 1
                    ? question
                    : "上一步工具执行结果：\n" + truncate(toolResults, 6000)
                    + "\n\n根据结果继续。若已完成，直接输出最终答案；若还需执行工具，只输出 ```plan 围栏。";

            // 上下文预算：规划前压缩历史，避免提示词越滚越长 → prefill 变慢 → 超时
            TokenBudgetService.CompactResult compact = tokenBudget.compact(history, useBackend);
            boolean wasCompacted = compact.changed;
            history = compact.messages;
            int usedTokens = compact.usedAfter;
            boolean nearLimit = usedTokens >= window * 0.85;

            Map<String, Object> ctxEvt = new LinkedHashMap<>();
            ctxEvt.put("type", "context");
            ctxEvt.put("window", window);
            ctxEvt.put("used", usedTokens);
            ctxEvt.put("ratio", window > 0 ? Math.round(usedTokens * 100.0 / window) : 0);
            ctxEvt.put("backend", useBackend);
            ctxEvt.put("compacted", wasCompacted);
            ctxEvt.put("nearLimit", nearLimit);
            emit.accept(ctxEvt);

            long thinkStart = System.currentTimeMillis();
            Map<String, Object> thinkStartEvt = new LinkedHashMap<>();
            thinkStartEvt.put("type", "thinking");
            thinkStartEvt.put("round", round);
            thinkStartEvt.put("text", nearLimit
                    ? "上下文接近上限，已自动压缩历史，模型规划中…"
                    : "模型正在理解问题并编排工具…");
            emit.accept(thinkStartEvt);

            String reply;
            try {
                Map<String, String> userMsg = new LinkedHashMap<>();
                userMsg.put("role", "user");
                userMsg.put("content", prompt);
                history.add(userMsg);

                // 思考心跳：推理模型的 thinking 片段节流后推送，前端实时显示"正在思考…"
                final StringBuilder hb = new StringBuilder();
                final int currentRound = round;
                Consumer<String> onHeartbeat = piece -> {
                    if (piece == null || piece.isEmpty()) return;
                    hb.append(piece);
                    if (hb.length() >= HEARTBEAT_CHARS) {
                        Map<String, Object> hbEvt = new LinkedHashMap<>();
                        hbEvt.put("type", "thinking_delta");
                        hbEvt.put("round", currentRound);
                        hbEvt.put("text", hb.toString());
                        emit.accept(hbEvt);
                        hb.setLength(0);
                    }
                };
                // 取消检测：前端停止 或 超过总时限 → 底层流式读取尽快中止
                BooleanSupplier stop = () -> cancelled.getAsBoolean()
                        || System.currentTimeMillis() - started > deadlineMs;

                // 正文实时推送：模型边写就把内容作为 answer_delta 推出，前端逐字显示，
                // 不再等到整段生成完才出结果（解决"流式却卡到最后才出"）。
                Consumer<String> onContent = chunk -> {
                    if (chunk == null || chunk.isEmpty()) return;
                    Map<String, Object> deltaEvt = new LinkedHashMap<>();
                    deltaEvt.put("type", "answer_delta");
                    deltaEvt.put("round", currentRound);
                    deltaEvt.put("text", chunk);
                    emit.accept(deltaEvt);
                };

                // 走流式收集通道（单轮预算可配），而非 chat() 的 60s 硬超时
                reply = aiChatService.chatCollect(sessionId, prompt, history,
                        useBackend, model, temperature, null, null, window, onHeartbeat, stop, onContent);

                // Flush 不足阈值的心跳尾巴
                if (hb.length() > 0) {
                    Map<String, Object> hbEvt = new LinkedHashMap<>();
                    hbEvt.put("type", "thinking_delta");
                    hbEvt.put("round", round);
                    hbEvt.put("text", hb.toString());
                    emit.accept(hbEvt);
                    hb.setLength(0);
                }
            } catch (Exception e) {
                log.warn("Agent 模型调用失败，转规则兜底: {}", e.getMessage());
                modelFailed = true;
                reply = null;
            }

            Map<String, Object> thinkDone = new LinkedHashMap<>();
            thinkDone.put("type", "thinking_done");
            thinkDone.put("round", round);
            thinkDone.put("durationMs", System.currentTimeMillis() - thinkStart);
            thinkDone.put("tokens", usedTokens);
            emit.accept(thinkDone);

            if (reply == null || reply.trim().isEmpty()) break;

            Result parsed = parser.parse(reply, ctx);
            // 历史里只回灌精简版助手消息（标题+步骤），完整代码块不再累积，防止上下文膨胀
            Map<String, String> assistantMsg = new LinkedHashMap<>();
            assistantMsg.put("role", "assistant");
            assistantMsg.put("content", briefAssistantReply(parsed, reply));
            history.add(assistantMsg);

            if (!parsed.hasPlan || parsed.steps.isEmpty()) {
                finalText = parsed.answer.isEmpty() ? reply : parsed.answer;
                break;
            }

            List<Map<String, Object>> steps = renumber(parsed.steps, round);
            int estimated = 8000;
            for (Map<String, Object> st : steps) estimated += AgentPlanParser.estimateMs(str(st.get("type")));

            Map<String, Object> roundEvt = new LinkedHashMap<>();
            roundEvt.put("type", "round");
            roundEvt.put("index", round);
            roundEvt.put("total", maxRounds);
            roundEvt.put("title", parsed.title);
            roundEvt.put("steps", steps);
            roundEvt.put("estimatedMs", estimated);
            emit.accept(roundEvt);

            long t0 = System.currentTimeMillis();
            final StringBuilder outputs = new StringBuilder();
            int failed = 0;
            Map<String, Object> runRoot = new LinkedHashMap<>();
            runRoot.put("steps", steps);
            try {
                String summary = runner.run(mapper.valueToTree(runRoot), evt -> {
                    if ("step".equals(evt.get("type")) && "done".equals(evt.get("status"))) {
                        Object o = evt.get("output");
                        if (o != null) outputs.append("[").append(evt.get("title")).append("] ")
                                .append(truncate(String.valueOf(o), 2500)).append("\n\n");
                    }
                    emit.accept(evt);
                });
                toolResults = outputs.length() > 0 ? outputs.toString() : summary;
            } catch (Exception e) {
                failed++;
                toolResults = "执行异常：" + e.getMessage();
                emit(emit, "error", "message", toolResults);
            }

            Map<String, Object> doneEvt = new LinkedHashMap<>();
            doneEvt.put("type", "round_done");
            doneEvt.put("index", round);
            doneEvt.put("durationMs", System.currentTimeMillis() - t0);
            doneEvt.put("estimatedMs", estimated);
            doneEvt.put("failed", failed);
            emit.accept(doneEvt);

            if (round == maxRounds) {
                emit(emit, "status", "text", "已达到最大轮次，正在整理结果…");
            }
        }

        // 模型不可用 → 规则兜底，仍然走同一套执行器
        if (modelFailed && rounds == 1) {
            AgentPlanner.Plan fallback = rulePlanner.plan(root);
            if (!fallback.steps.isEmpty()) {
                List<Map<String, Object>> steps = renumber(fallback.steps, 1);
                Map<String, Object> roundEvt = new LinkedHashMap<>();
                roundEvt.put("type", "round");
                roundEvt.put("index", 1);
                roundEvt.put("total", 1);
                roundEvt.put("title", "规则兜底 · " + fallback.title);
                roundEvt.put("steps", steps);
                roundEvt.put("estimatedMs", 8000);
                emit.accept(roundEvt);
                Map<String, Object> runRoot = new LinkedHashMap<>();
                runRoot.put("steps", steps);
                finalText = runner.run(mapper.valueToTree(runRoot), emit);
                rounds = 1;
            }
        }

        if (finalText.isEmpty()) finalText = toolResults.isEmpty()
                ? "已完成 " + rounds + " 轮执行，未产生额外结论。"
                : toolResults;

        Map<String, Object> answerEvt = new LinkedHashMap<>();
        answerEvt.put("type", "answer");
        answerEvt.put("text", finalText);
        emit.accept(answerEvt);

        Map<String, Object> done = new LinkedHashMap<>();
        done.put("type", "done");
        done.put("text", finalText);
        done.put("rounds", rounds);
        done.put("durationMs", System.currentTimeMillis() - started);
        emit.accept(done);
    }

    // ==================== 工具 ====================

    private String resolveDefaultBackend() {
        try {
            return com.omni.framework.spring.config.ConfigLoader.getProperty(
                    "ai.backend.default", AIChatService.BACKEND_OLLAMA);
        } catch (Exception e) {
            return AIChatService.BACKEND_OLLAMA;
        }
    }

    private static int readInt(String key, int def) {
        try {
            String v = com.omni.framework.spring.config.ConfigLoader.getProperty(key, "");
            if (v != null && !v.trim().isEmpty()) return Integer.parseInt(v.trim());
        } catch (Exception ignore) {}
        return def;
    }

    private static long readLong(String key, long def) {
        try {
            String v = com.omni.framework.spring.config.ConfigLoader.getProperty(key, "");
            if (v != null && !v.trim().isEmpty()) return Long.parseLong(v.trim());
        } catch (Exception ignore) {}
        return def;
    }

    /** 把模型回复压缩成简短历史：有 plan 时保留标题+步骤类型，否则截断答案 */
    private String briefAssistantReply(Result parsed, String raw) {
        if (parsed.hasPlan && !parsed.steps.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            sb.append("已编排 ").append(parsed.steps.size()).append(" 步：");
            for (int i = 0; i < parsed.steps.size(); i++) {
                if (i > 0) sb.append(" → ");
                Map<String, Object> s = parsed.steps.get(i);
                sb.append(str(s.get("type"))).append("(").append(str(s.get("title"))).append(")");
            }
            return truncate(sb.toString(), 600);
        }
        return truncate(raw, 800);
    }

    private void appendHistory(List<Map<String, String>> history, JsonNode root) {
        JsonNode messages = root.path("messages");
        if (!messages.isArray()) return;
        int start = Math.max(0, messages.size() - MAX_HISTORY);
        for (int i = start; i < messages.size(); i++) {
            JsonNode m = messages.get(i);
            String role = m.path("role").asText("");
            if (!"user".equals(role) && !"assistant".equals(role)) continue;
            if (i == messages.size() - 1 && "user".equals(role)) continue;
            Map<String, String> msg = new LinkedHashMap<>();
            msg.put("role", role);
            msg.put("content", truncate(m.path("content").asText(""), 2000));
            history.add(msg);
        }
    }

    private List<Map<String, Object>> renumber(List<Map<String, Object>> source, int round) {
        List<Map<String, Object>> out = new ArrayList<>();
        int i = 0;
        for (Map<String, Object> s : source) {
            i++;
            Map<String, Object> copy = new LinkedHashMap<>(s);
            copy.put("id", "r" + round + "s" + i);
            copy.put("index", i);
            copy.put("round", round);
            out.add(copy);
        }
        return out;
    }

    private static void emit(Consumer<Map<String, Object>> emit, String type, String key, String value) {
        Map<String, Object> evt = new LinkedHashMap<>();
        evt.put("type", type);
        evt.put(key, value);
        emit.accept(evt);
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "\n...(已截断)" : s;
    }
}
