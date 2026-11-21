package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.agent.service.AIChatService;
import com.omni.business.assistance.workbench.agent.service.AgentPlanParser.Result;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Agent 闭环执行引擎（入口）。
 *
 * <p>四条路径，按"确定性优先、真实函数调用为主、模型兜底"排序：</p>
 * <ol>
 *   <li><b>路径 0 · 确定性快路</b>：信号唯一的能力问题（系统信息 / 连接 / 库表 / SSH / 命令 / 读写文件）
 *       由 {@link AgentIntentPlanner} 直接编排真实工具，毫秒级完成，不调用模型。
 *       API 类问题刻意排除在外——它必须先定范围再按模块查。</li>
 *   <li><b>路径 1 · 函数调用闭环（主路径）</b>：{@link AgentFunctionLoop} 把真实能力清单
 *       作为 JSON Schema 交给本地模型做 function_call，校验 → 执行 → observation 回灌 → 循环。</li>
 *   <li><b>路径 2 · 分层路由</b>：{@link AgentRouteLoop} 的顶层/模块/工具三跳，作为函数调用不可用时的兜底；
 *       闲聊类走精简 prompt 直接回答。</li>
 *   <li><b>路径 3 · 旧模型闭环</b>：以上都未处理时的兼容路径。</li>
 * </ol>
 *
 * <p>每一步执行后都会做结果验证并发 {@code verify} 事件；闭环进度发 {@code progress} 事件。</p>
 */
@Service
public class AgentLoopService {

    private static final Logger log = LoggerFactory.getLogger(AgentLoopService.class);
    /** 安全硬上限：正常靠完成判定提前结束，这里只防止失控 */
    private static final int MAX_ROUNDS = 20;
    private static final int MAX_HISTORY = 10;
    /** 思考心跳节流阈值：累积到该字符数才推送一次 */
    private static final int HEARTBEAT_CHARS = 80;

    @Autowired private AIChatService aiChatService;
    @Autowired private AgentContextService contextService;
    @Autowired private AgentPlanParser parser;
    @Autowired private AgentPlanner rulePlanner;
    @Autowired private AgentRunner runner;
    @Autowired private TokenBudgetService tokenBudget;
    @Autowired private AgentIntentPlanner intentPlanner;
    @Autowired private AgentRouteLoop routeLoop;
    @Autowired private AgentFunctionLoop functionLoop;

    private final ObjectMapper mapper = new ObjectMapper();

    /** 请求级模型参数：确定性编排里偶发需要模型（例如按表结构生成 SQL），不必塞一长串入参 */
    static final class ModelOpts {
        final String sessionId;
        final String backend;
        final String model;
        final String useBackend;
        final double temperature;
        final int window;

        ModelOpts(String sessionId, String backend, String model, String useBackend,
                  double temperature, int window) {
            this.sessionId = sessionId;
            this.backend = backend;
            this.model = model;
            this.useBackend = useBackend;
            this.temperature = temperature;
            this.window = window;
        }
    }

    public void run(JsonNode root, Consumer<Map<String, Object>> emit) {
        run(root, emit, () -> false);
    }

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
        // 轮次不再是固定的 2/4：默认给足空间，靠完成判定终止
        int defaultRounds = readInt("agent.loop.maxRounds", 12);
        int reqRounds = root.has("maxRounds") && root.path("maxRounds").isInt()
                ? root.path("maxRounds").asInt() : defaultRounds;
        int maxRounds = Math.max(1, Math.min(reqRounds, MAX_ROUNDS));
        String useBackend = (backend != null && !backend.isEmpty()) ? backend : resolveDefaultBackend();
        int window = tokenBudget.windowOf(useBackend);

        emit(emit, "status", "text", "正在读取项目、SSH、数据库与环境能力…");

        // 发一个初始上下文事件，输入框指示器立即可用
        Map<String, Object> initCtx = new LinkedHashMap<>();
        initCtx.put("type", "context");
        initCtx.put("window", window);
        initCtx.put("used", question.length() * 2);
        initCtx.put("ratio", window > 0 ? Math.round(question.length() * 200.0 / window) : 0);
        initCtx.put("backend", useBackend);
        emit.accept(initCtx);

        // ===== 路径 0：确定性快路（毫秒级，不调模型；只处理信号唯一的单工具意图）=====
        // API 类问题例外：它必须"先定范围再按模块查"，交给分层路由下钻，不能一把梭列全部接口
        String fastIntent = fastPathEnabled() ? intentPlanner.detect(question) : null;
        if ("api".equals(fastIntent)) fastIntent = null;
        if (fastIntent != null) {
            emit(emit, "status", "text", "识别为能力查询，直接调用真实工具（无需等待模型）…");
            emitIntent(emit, "意图直出", "规则命中能力意图：" + fastIntent + "（确定性编排，毫秒级）", "rule");
            ModelOpts opts = new ModelOpts(sessionId, backend, model, useBackend, temperature, window);
            runDeterministic(fastIntent, question, ctx, opts, started, deadlineMs, cancelled, emit, maxRounds);
            return;
        }

        // ===== 路径 1：函数调用闭环（真实 Agent：模型只输出 function_call，系统校验/执行/回灌）=====
        if (functionLoop.handles(question)) {
            emit(emit, "status", "text", "进入函数调用闭环：模型将通过真实能力清单逐步选择函数…");
            if (functionLoop.run(root, emit, cancelled) == AgentFunctionLoop.HANDLED) return;
        }

        // ===== 路径 2：分层路由（顶层 chat/system → 模块家族 → 工具+参数 → 校验 → 执行）=====
        if (routeEnabled()) {
            int handled = routeLoop.run(root, emit, cancelled);
            if (handled == AgentRouteLoop.HANDLED) return;
        }

        // ===== 路径 3：模型闭环（以上都未处理时的兼容路径）=====
        runWithModel(root, question, sessionId, backend, model, temperature, useBackend, window,
                ctx, started, deadlineMs, cancelled, emit, maxRounds);
    }

    private static boolean routeEnabled() {
        try {
            String v = com.omni.framework.spring.config.ConfigLoader.getProperty("agent.route.enabled", "true");
            return v == null || !"false".equalsIgnoreCase(v.trim());
        } catch (Exception e) {
            return true;
        }
    }

    private static boolean fastPathEnabled() {
        try {
            String v = com.omni.framework.spring.config.ConfigLoader.getProperty("agent.route.fastpath", "true");
            return v == null || !"false".equalsIgnoreCase(v.trim());
        } catch (Exception e) {
            return true;
        }
    }

    // ==================== 路径 1：确定性闭环 ====================

    private void runDeterministic(String intent, String question, Map<String, Object> ctx, ModelOpts opts,
                                  long started, long deadlineMs, BooleanSupplier cancelled,
                                  Consumer<Map<String, Object>> emit, int maxRounds) {
        Map<String, String> gathered = new LinkedHashMap<>();
        int rounds = 0;
        String finalText = "";
        long toolTotal = 0;
        // 反"稀里糊涂重复"守卫：确定性编排的参数是固定的，同一组步骤重复执行不可能得到不同结果
        String lastSig = "";
        boolean lastFailed = false;
        String lastFailText = "";
        int repeats = 0;
        int sqlGenCount = 0;

        for (int round = 1; round <= maxRounds; round++) {
            if (System.currentTimeMillis() - started > deadlineMs) {
                emit(emit, "status", "text", "已达到时间上限，正在整理已获取的真实数据…");
                break;
            }
            if (cancelled.getAsBoolean()) {
                emit(emit, "status", "text", "已收到停止指令。");
                break;
            }
            rounds = round;

            AgentIntentPlanner.IntentPlan plan = intentPlanner.next(intent, question, ctx, gathered);
            emitProgress(emit, round, intent, plan.title, plan.complete ? "完成" : "执行步骤", gathered.size());

            if (plan.complete) {
                finalText = plan.answer;
                break;
            }
            // 需要模型写 SQL：用真实表清单当上下文，生成 → 只读校验 → 作为下一步执行
            if (!plan.sqlGen.isEmpty()) {
                String tables = gathered.containsKey("sql_tables") ? gathered.get("sql_tables") : "";
                sqlGenCount++;
                if (sqlGenCount > 2) {
                    emitProgress(emit, round, intent, plan.title, "已停止（生成的 SQL 无法执行）", gathered.size());
                    finalText = "已连续 " + (sqlGenCount - 1) + " 次生成的 SQL 都无法执行，停止重试。\n\n"
                            + "【最后一次失败】\n" + (lastFailText.trim().isEmpty() ? "（无输出）" : lastFailText.trim())
                            + "\n\n【真实表清单】\n" + truncate(tables, 1200)
                            + "\n\n请直接给出 SQL（例如：select * from 表名 limit 20），或换个问法。";
                    break;
                }
                emitIntent(emit, "L2 模型生成", "根据真实表清单让模型写 SQL（第 " + sqlGenCount + " 次）", "model");
                String sql = modelGenerateSql(plan.sqlGen, tables, lastFailText, opts, cancelled, emit);
                if (sql.isEmpty() || !isReadOnlySql(sql)) {
                    emitProgress(emit, round, intent, plan.title, "无法生成安全的只读 SQL", gathered.size());
                    finalText = "没能把这个需求转换成安全的只读 SQL。\n\n【真实表清单】\n" + truncate(tables, 1200)
                            + "\n\n请直接给出 SQL（例如：select * from 表名 limit 20），或换个问法。";
                    break;
                }
                Map<String, Object> gen = new LinkedHashMap<>();
                String finalSql = ensureLimit(sql);
                gen.put("type", "sql");
                gen.put("title", "执行模型生成的 SQL");
                gen.put("detail", finalSql);
                gen.put("sql", finalSql);
                gen.put("dsId", plan.dsId);
                if (plan.db != null && !plan.db.isEmpty()) gen.put("db", plan.db);
                gen.put("status", "pending");
                plan.steps.add(gen);
                emit(emit, "status", "text", "已按表结构生成 SQL：" + oneLine(finalSql));
            }
            if (plan.steps.isEmpty()) {
                finalText = "未能编排有效步骤，请换一种问法或先在「连接」页完成配置。";
                break;
            }

            // 与上一轮完全相同的步骤、且上一轮失败 → 不再重试（永久性错误一次就够，其余允许重试一次）
            String sig = planSignature(plan);
            boolean same = !lastSig.isEmpty() && sig.equals(lastSig);
            if (same && lastFailed) {
                repeats++;
                if (permanentFailure(lastFailText) || repeats >= 2) {
                    emitProgress(emit, round, intent, plan.title, "已停止重复", gathered.size());
                    finalText = stuckAnswer(lastFailText);
                    break;
                }
                emit(emit, "status", "text", "上一步失败，重试一次（同样的参数只再试一次）…");
            } else if (!same) {
                repeats = 0;
            }
            lastSig = sig;

            int estimated = 0;
            for (Map<String, Object> s : plan.steps) estimated += AgentToolRegistry.etaMs(str(s.get("type")));

            List<Map<String, Object>> steps = renumber(plan.steps, round);
            Map<String, Object> roundEvt = new LinkedHashMap<>();
            roundEvt.put("type", "round");
            roundEvt.put("index", round);
            roundEvt.put("total", maxRounds);
            roundEvt.put("title", plan.title);
            roundEvt.put("steps", steps);
            roundEvt.put("estimatedMs", estimated);
            roundEvt.put("source", "intent");
            emit.accept(roundEvt);

            long t0 = System.currentTimeMillis();
            Map<String, String> typeById = new LinkedHashMap<>();
            Map<String, String> gatherKeyById = new LinkedHashMap<>();
            for (Map<String, Object> s : steps) {
                String id = str(s.get("id"));
                typeById.put(id, str(s.get("type")));
                // 步骤可声明 gatherAs：例如"读取表清单"记到 sql_tables，避免和真正的查询结果混在 sql 里
                Object g = s.get("gatherAs");
                gatherKeyById.put(id, g == null || String.valueOf(g).isEmpty() ? str(s.get("type")) : String.valueOf(g));
            }

            final StringBuilder outputs = new StringBuilder();
            final StringBuilder failBuf = new StringBuilder();
            final int[] failed = {0};
            final int currentRound = round;
            Map<String, Object> runRoot = new LinkedHashMap<>();
            runRoot.put("steps", steps);
            try {
                runner.run(mapper.valueToTree(runRoot), evt -> {
                    if ("step".equals(evt.get("type")) && "done".equals(evt.get("status"))) {
                        String id = str(evt.get("id"));
                        String out = evt.get("output") == null ? "" : String.valueOf(evt.get("output"));
                        String type = typeById.get(id);
                        String gk = gatherKeyById.getOrDefault(id, type);
                        boolean ok = verifyOutput(type, out);
                        emitVerify(emit, id, str(evt.get("title")), ok, out, currentRound);
                        // conntest 的"失败/密码失效"本身就是有效结论，必须累积保留，不能被覆盖或过滤
                        if (ok) {
                            gathered.merge(gk, out, (a, b) -> a + "\n" + b);
                        } else {
                            failed[0]++;
                            failBuf.append("[").append(evt.get("title")).append("] ").append(truncate(out, 400)).append('\n');
                            if ("conntest".equals(type)) gathered.merge(gk, out, (a, b) -> a + "\n" + b);
                        }
                        outputs.append("[").append(evt.get("title")).append("] ")
                                .append(ok ? "" : "[测试未通过] ")
                                .append(truncate(out, 3000)).append("\n\n");
                    } else if ("step".equals(evt.get("type")) && "error".equals(evt.get("status"))) {
                        failed[0]++;
                        String out = evt.get("output") == null ? "" : String.valueOf(evt.get("output"));
                        emitVerify(emit, str(evt.get("id")), str(evt.get("title")), false, out, currentRound);
                        failBuf.append("[").append(evt.get("title")).append("] ").append(truncate(out, 400)).append('\n');
                        outputs.append("[失败] ").append(truncate(out, 1000)).append("\n");
                    }
                    emit.accept(evt);
                });
            } catch (Exception e) {
                failed[0]++;
                outputs.append("执行异常：").append(e.getMessage()).append("\n");
                failBuf.append("执行异常：").append(e.getMessage()).append('\n');
                emit(emit, "error", "message", "执行异常：" + e.getMessage());
            }
            long dur = System.currentTimeMillis() - t0;
            toolTotal += dur;

            lastFailed = failed[0] > 0;
            lastFailText = failBuf.toString();

            Map<String, Object> doneEvt = new LinkedHashMap<>();
            doneEvt.put("type", "round_done");
            doneEvt.put("index", round);
            doneEvt.put("durationMs", dur);
            doneEvt.put("estimatedMs", estimated);
            doneEvt.put("failed", failed[0]);
            emit.accept(doneEvt);

            // 关键：每一步执行后立刻重新判定完成条件，满足即产出答案（闭环收敛）
            AgentIntentPlanner.IntentPlan check = intentPlanner.next(intent, question, ctx, gathered);
            if (check.complete) {
                finalText = check.answer;
                emitProgress(emit, round, intent, plan.title, "已完成", gathered.size());
                break;
            }
            // 本轮全部失败且属于参数/配置类永久错误 → 立即给出原因，不再重试（避免 12 轮空转）
            if (lastFailed && failed[0] >= steps.size() && permanentFailure(lastFailText)) {
                emitProgress(emit, round, intent, plan.title, "已终止（无法重试）", gathered.size());
                finalText = stuckAnswer(lastFailText);
                break;
            }
        }

        if (finalText.isEmpty()) {
            finalText = gathered.isEmpty()
                    ? "工具未返回有效数据，请检查项目目录与连接配置。"
                    : intentPlanner.groundedAnswer(intent, question, gathered);
        }
        emitAnswer(emit, finalText);
        emitDone(emit, finalText, rounds, started);
    }

    // ==================== 路径 2：模型闭环 ====================

    private void runWithModel(JsonNode root, String question, String sessionId, String backend,
                              String model, double temperature, String useBackend, int window,
                              Map<String, Object> ctx, long started, long deadlineMs,
                              BooleanSupplier cancelled, Consumer<Map<String, Object>> emit,
                              int maxRounds) {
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
        boolean executedTools = false;
        // 失败回灌：记录未成功步骤的"工具+原因"，下一轮提示模型换办法
        List<String> lastFailures = new ArrayList<>();
        // 失败换办法重试：工具失败但模型直接给文本时，最多强制重试一次，避免死循环
        List<String> retryHints = new ArrayList<>();
        int retryLeft = 1;

        for (int round = 1; round <= maxRounds; round++) {
            if (System.currentTimeMillis() - started > deadlineMs) {
                emit(emit, "status", "text", "已达到时间上限（" + (deadlineMs / 1000) +
                        "s），正在基于已有结果整理答案…");
                break;
            }
            if (cancelled.getAsBoolean()) {
                emit(emit, "status", "text", "已收到停止指令。");
                break;
            }
            rounds = round;
            // 失败回灌：把上一轮每一步的成败与真实输出告诉模型，促使它换工具/换参数
            StringBuilder fb = new StringBuilder();
            if (!lastFailures.isEmpty()) {
                fb.append("\n【上一轮有 ").append(lastFailures.size()).append(" 步未成功，请勿原样重试，改用其他工具或参数】\n");
                for (String f : lastFailures) fb.append("- ").append(f).append("\n");
            }
            String prompt = round == 1
                    ? question
                    : "上一步工具执行结果（含真实输出与验证结论）：\n" + truncate(toolResults, 6000)
                    + fb.toString()
                    + "\n\n根据结果继续。信息已足够时直接输出最终答案（不要 plan）；还需工具时只输出 ```plan 围栏。"
                    + "严禁编造接口名/类名/表名，只能使用上面结果里出现的真实名称。"
                    + "失败的步骤要换一种工具（接口失败可改用 exec/ssh 命令，反之亦然）或修正参数，不要重复失败的操作。\n";
            lastFailures.clear();

            TokenBudgetService.CompactResult compact = tokenBudget.compact(history, useBackend);
            boolean wasCompacted = compact.changed;
            history = compact.messages;
            int usedTokens = compact.usedAfter;
            boolean nearLimit = usedTokens >= window * 0.85;

            emitProgress(emit, round, "model", "模型规划中", nearLimit ? "上下文已压缩" : "思考", usedTokens);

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
                BooleanSupplier stop = () -> cancelled.getAsBoolean()
                        || System.currentTimeMillis() - started > deadlineMs;

                Consumer<String> onContent = chunk -> {
                    if (chunk == null || chunk.isEmpty()) return;
                    Map<String, Object> deltaEvt = new LinkedHashMap<>();
                    deltaEvt.put("type", "answer_delta");
                    deltaEvt.put("round", currentRound);
                    deltaEvt.put("text", chunk);
                    emit.accept(deltaEvt);
                };

                reply = aiChatService.chatCollect(sessionId, prompt, history,
                        useBackend, model, temperature, null, null, window, onHeartbeat, stop, onContent);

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
            Map<String, String> assistantMsg = new LinkedHashMap<>();
            assistantMsg.put("role", "assistant");
            assistantMsg.put("content", briefAssistantReply(parsed, reply));
            history.add(assistantMsg);

            if (!parsed.hasPlan || parsed.steps.isEmpty()) {
                String candidate = parsed.answer.isEmpty() ? reply : parsed.answer;
                // 失败换办法：上一轮工具失败，模型却直接放弃给文本答案 → 强制它再试一次（仅一次）
                if (!retryHints.isEmpty() && retryLeft > 0 && round < maxRounds
                        && System.currentTimeMillis() - started < deadlineMs
                        && !cancelled.getAsBoolean()) {
                    retryLeft--;
                    StringBuilder retry = new StringBuilder("你上一轮直接给了答案，但有步骤失败，请换办法重试而不是放弃：\n");
                    for (String f : retryHints) retry.append("- ").append(f).append("\n");
                    retry.append("可换用其他工具（接口失败改 exec/ssh 命令，命令失败改专用接口）或修正参数。");
                    lastFailures.addAll(retryHints);   // 下一轮 prompt 会带上
                    retryHints.clear();
                    history.add(userMsg(retry.toString()));
                    emit(emit, "status", "text", "上一步未成功，正在换一种方式重试…");
                    emitProgress(emit, round, "model", "换办法重试", "重试中", usedTokens);
                    continue;
                }
                retryHints.clear();
                finalText = candidate;
                emitProgress(emit, round, "model", "给出答案", "完成", usedTokens);
                break;
            }

            List<Map<String, Object>> steps = renumber(parsed.steps, round);
            int estimated = 8000;
            for (Map<String, Object> st : steps) estimated += AgentToolRegistry.etaMs(str(st.get("type")));

            Map<String, Object> roundEvt = new LinkedHashMap<>();
            roundEvt.put("type", "round");
            roundEvt.put("index", round);
            roundEvt.put("total", maxRounds);
            roundEvt.put("title", parsed.title);
            roundEvt.put("steps", steps);
            roundEvt.put("estimatedMs", estimated);
            roundEvt.put("source", "model");
            emit.accept(roundEvt);

            long t0 = System.currentTimeMillis();
            final StringBuilder outputs = new StringBuilder();
            final int[] failed = {0};
            final boolean[] okHolder = {false};
            final int currentRound2 = round;
            Map<String, String> typeById = new LinkedHashMap<>();
            for (Map<String, Object> s : steps) typeById.put(str(s.get("id")), str(s.get("type")));
            Map<String, Object> runRoot = new LinkedHashMap<>();
            runRoot.put("steps", steps);
            try {
                String summary = runner.run(mapper.valueToTree(runRoot), evt -> {
                    if ("step".equals(evt.get("type")) && "done".equals(evt.get("status"))) {
                        String id = str(evt.get("id"));
                        String out = evt.get("output") == null ? "" : String.valueOf(evt.get("output"));
                        boolean ok = verifyOutput(typeById.get(id), out);
                        emitVerify(emit, id, str(evt.get("title")), ok, out, currentRound2);
                        if (ok) { okHolder[0] = true; } else failed[0]++;
                        outputs.append("[").append(evt.get("title")).append("] ")
                                .append(ok ? "" : "[验证未通过] ")
                                .append(truncate(out, 2500)).append("\n\n");
                        if (!ok) {
                            String typ = typeById.get(id);
                            lastFailures.add(str(evt.get("title")) + "（" + typ + "）：" + truncate(out, 120));
                        }
                    } else if ("step".equals(evt.get("type")) && "error".equals(evt.get("status"))) {
                        failed[0]++;
                        String out = evt.get("output") == null ? "" : String.valueOf(evt.get("output"));
                        emitVerify(emit, str(evt.get("id")), str(evt.get("title")), false, out, currentRound2);
                        outputs.append("[失败] ").append(truncate(out, 1000)).append("\n");
                        lastFailures.add(str(evt.get("title")) + "（" + typeById.get(str(evt.get("id"))) + "）：" + truncate(out, 120));
                    } else if ("fallback".equals(evt.get("type"))) {
                        // 降级事件也回灌，让模型知道接口失败了
                        outputs.append("[接口降级] ").append(str(evt.get("from")))
                                .append(" → ").append(str(evt.get("to")))
                                .append("：").append(truncate(str(evt.get("reason")), 160)).append("\n");
                    }
                    emit.accept(evt);
                });
                if (okHolder[0]) executedTools = true;
                toolResults = outputs.length() > 0 ? outputs.toString() : summary;
            } catch (Exception e) {
                failed[0]++;
                toolResults = "执行异常：" + e.getMessage();
                emit(emit, "error", "message", toolResults);
            }

            // 记住本轮失败，供"模型放弃给文本答案"时强制换办法重试
            if (!lastFailures.isEmpty()) retryHints = new ArrayList<>(lastFailures);

            Map<String, Object> doneEvt = new LinkedHashMap<>();
            doneEvt.put("type", "round_done");
            doneEvt.put("index", round);
            doneEvt.put("durationMs", System.currentTimeMillis() - t0);
            doneEvt.put("estimatedMs", estimated);
            doneEvt.put("failed", failed[0]);
            emit.accept(doneEvt);
        }

        // 模型不可用 → 规则兜底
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

        if (finalText.isEmpty()) {
            finalText = executedTools && !toolResults.isEmpty()
                    ? "已按计划完成工具执行并验证：\n\n" + truncate(toolResults, 6000)
                    : "已完成 " + rounds + " 轮编排，未产生额外结论。";
        }
        emitAnswer(emit, finalText);
        emitDone(emit, finalText, rounds, started);
    }

    // ==================== 验证 / 事件 ====================

    /** 验证一步输出是否可信（非空、非错误、非"未找到"）。路由闭环复用同一判定标准 */
    static boolean verifyOutput(String type, String out) {
        if ("skip".equals(type)) return false;
        if (out == null || out.trim().isEmpty()) return false;
        String t = out.trim();
        String[] badPrefix = {"未找到", "未发现", "未配置", "缺少", "失败", "错误", "异常", "执行超时",
                "扫描 API 失败", "路径包含", "无法识别", "不支持的", "未选择", "调用 AI 服务失败"};
        for (String bad : badPrefix) if (t.startsWith(bad)) return false;
        // 形如「数据源不存在：xxx」的结果以前会被当成成功，导致失败被吞掉
        String head = t.length() > 200 ? t.substring(0, 200) : t;
        String[] badContains = {"数据源不存在", "连接不存在", "数据库不存在", "表不存在", "Unknown database",
                "does not exist", "not found", "No such file", "Access denied", "Connection refused",
                "UnknownHostException", "Authentication failed", "密码已失效", "认证失败", "拒绝访问"};
        for (String bad : badContains) {
            if (head.toLowerCase(Locale.ROOT).contains(bad.toLowerCase(Locale.ROOT))) return false;
        }
        return true;
    }

    /** 步骤签名：类型 + 决定行为的参数。用于识别"同一步骤反复执行"。 */
    private static String planSignature(AgentIntentPlanner.IntentPlan plan) {
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> s : plan.steps) {
            sb.append(str(s.get("type")));
            for (String k : new String[]{"dsId", "db", "server", "target", "path", "paths", "keyword",
                    "sql", "cmd", "aspect", "depth"}) {
                Object v = s.get(k);
                if (v != null && !String.valueOf(v).isEmpty()) sb.append('|').append(k).append('=').append(v);
            }
            sb.append(';');
        }
        return sb.toString();
    }

    /** 参数/配置类错误：重试同样的输入不可能成功 */
    private static boolean permanentFailure(String text) {
        if (text == null || text.trim().isEmpty()) return true;
        String t = text.toLowerCase(Locale.ROOT);
        String[] marks = {"数据源不存在", "连接不存在", "数据库不存在", "不存在", "无效", "无法识别",
                "缺少参数", "缺少必填", "未找到", "认证失败", "密码已失效", "拒绝访问",
                "does not exist", "not found", "unknown database", "no such", "connection refused",
                "access denied", "authentication failed", "unknownhost"};
        for (String m : marks) if (t.contains(m)) return true;
        return false;
    }

    /**
     * 用真实表清单当上下文，让模型把自然语言需求翻成一条 SQL。
     * 只做这一步：不让它选工具、不让它解释，最大概率拿到可执行的语句。
     */
    private String modelGenerateSql(String question, String tables, String lastError, ModelOpts opts,
                                    BooleanSupplier cancelled, Consumer<Map<String, Object>> emit) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("你是 SQL 生成器，只输出一条可直接执行的 SQL。\n");
        prompt.append("数据库：MySQL\n");
        prompt.append("真实表清单（只能使用这里出现过的表名）：\n")
                .append(tables == null || tables.trim().isEmpty() ? "（未能读取，请只写不依赖表名的查询）" : truncate(tables, 2500))
                .append("\n\n用户需求：").append(question).append("\n\n");
        if (lastError != null && !lastError.trim().isEmpty()) {
            prompt.append("上一次执行的 SQL 报错，请修正：\n").append(truncate(lastError, 600)).append("\n");
        }
        prompt.append("要求：\n")
                .append("- 只输出 SQL 本身：不要解释、不要 markdown 围栏、不要分号\n")
                .append("- 只能是只读语句：SELECT / SHOW / DESC / EXPLAIN\n")
                .append("- 不要编造表名或字段名\n")
                .append("- 未指定条数时加 LIMIT 100\n");

        String reply;
        try {
            reply = aiChatService.chatCollect(opts.sessionId, prompt.toString(), new ArrayList<>(),
                    opts.useBackend, opts.model, 0.0, null, null, opts.window,
                    null, () -> cancelled.getAsBoolean(), null);
        } catch (Exception e) {
            log.warn("生成 SQL 失败: {}", e.getMessage());
            return "";
        }
        String sql = parseSqlReply(reply);
        if (!sql.isEmpty()) {
            emit(emit, "status", "text", "模型给出 SQL：" + oneLine(sql));
        }
        return sql;
    }

    /** 从模型回复里取出 SQL：去围栏、取第一条语句、拒绝非只读 */
    static String parseSqlReply(String reply) {
        if (reply == null || reply.trim().isEmpty()) return "";
        String text = reply.trim();
        // 优先取 ```sql 围栏
        java.util.regex.Matcher f = java.util.regex.Pattern
                .compile("```(?:sql|mysql)?[ \\t]*\\r?\\n([\\s\\S]*?)```", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(text);
        if (f.find()) text = f.group(1).trim();
        // 逐行找第一条以 SQL 动词开头的语句
        String best = "";
        for (String line : text.split("[\\r\\n]+")) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            String low = l.toLowerCase(Locale.ROOT);
            if (low.startsWith("select ") || low.startsWith("select\n") || low.startsWith("show ")
                    || low.startsWith("desc ") || low.startsWith("describe ") || low.startsWith("explain ")
                    || low.startsWith("with ")) {
                best = l;
                break;
            }
        }
        if (best.isEmpty()) return "";
        best = best.replaceAll(";+\\s*$", "").trim();
        // 只允许单条语句
        if (best.contains(";")) best = best.substring(0, best.indexOf(';')).trim();
        return best;
    }

    /** 只读校验 + 自动补 LIMIT，防止模型写出破坏性语句 */
    static boolean isReadOnlySql(String sql) {
        if (sql == null) return false;
        String s = sql.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return false;
        if (!(s.startsWith("select") || s.startsWith("show") || s.startsWith("desc")
                || s.startsWith("describe") || s.startsWith("explain") || s.startsWith("with"))) return false;
        // 用词边界匹配，任意位置出现写操作都拒绝（含子查询、括号内、for update）
        String[] forbidWords = {"insert", "update", "delete", "drop", "alter", "truncate",
                "create", "grant", "revoke", "replace"};
        for (String w : forbidWords) {
            if (java.util.regex.Pattern.compile("(?i)\\b" + w + "\\b").matcher(s).find()) return false;
        }
        String[] forbidPhrase = {"into outfile", "into dumpfile", "load_file", "sleep(", "benchmark("};
        for (String f : forbidPhrase) if (s.contains(f)) return false;
        return true;
    }

    /** 未带 LIMIT 的 SELECT 自动补上，避免一次拉爆大表 */
    static String ensureLimit(String sql) {
        if (sql == null) return "";
        String s = sql.trim().replaceAll(";+\\s*$", "").trim();
        String low = s.toLowerCase(Locale.ROOT);
        if (!low.startsWith("select")) return s;
        if (low.contains(" limit ")) return s;
        return s + " LIMIT 100";
    }

    private static String oneLine(String s) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 160 ? t.substring(0, 160) + "…" : t;
    }

    /** 卡住时的收尾：说清卡在哪、为什么、该怎么改，而不是莫名结束 */
    private static String stuckAnswer(String failText) {
        return "已停止执行：该步骤失败，且属于参数/配置类错误，用相同参数重试也不会成功。\n\n"
                + "【失败原因】\n" + (failText == null || failText.trim().isEmpty() ? "（无输出）" : failText.trim()) + "\n\n"
                + "【建议】到「连接」页核对该数据源的 id、主机、端口、库名与账号密码；"
                + "SSH 连接只能用于远程命令，不能用于数据库查询。修正后再问一次。";
    }

    private void emitVerify(Consumer<Map<String, Object>> emit, String id, String title,
                            boolean ok, String out, int round) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("type", "verify");
        v.put("id", id);
        v.put("title", title);
        v.put("round", round);
        v.put("ok", ok);
        if (!ok) v.put("note", out == null || out.trim().isEmpty() ? "无输出" : truncate(out, 160));
        emit.accept(v);
    }

    private void emitProgress(Consumer<Map<String, Object>> emit, int round, String intent,
                              String phase, String state, int gathered) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", "progress");
        p.put("round", round);
        p.put("intent", intent);
        p.put("phase", phase);
        p.put("state", state);
        p.put("gathered", gathered);
        emit.accept(p);
    }

    /** 意图事件：让"为什么这么干"在界面上可见（规则直出 / 模型判定都走这里） */
    private void emitIntent(Consumer<Map<String, Object>> emit, String phase, String text, String by) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "intent");
        e.put("phase", phase);
        e.put("text", text);
        e.put("state", "done");
        e.put("layer", 1);
        e.put("by", by);
        emit.accept(e);
    }

    private void emitAnswer(Consumer<Map<String, Object>> emit, String text) {
        Map<String, Object> answerEvt = new LinkedHashMap<>();
        answerEvt.put("type", "answer");
        answerEvt.put("text", text);
        emit.accept(answerEvt);
    }

    private void emitDone(Consumer<Map<String, Object>> emit, String text, int rounds, long started) {
        boolean stopped = text != null
                && (text.startsWith("已停止执行") || text.startsWith("无法执行") || text.startsWith("未能编排"));
        emitDone(emit, text, rounds, started, stopped ? "failed" : "done");
    }

    private void emitDone(Consumer<Map<String, Object>> emit, String text, int rounds, long started, String result) {
        Map<String, Object> done = new LinkedHashMap<>();
        done.put("type", "done");
        done.put("text", text);
        done.put("result", result);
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

    private static Map<String, String> userMsg(String content) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("role", "user");
        m.put("content", content);
        return m;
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
