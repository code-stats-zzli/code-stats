package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.agent.service.AIChatService;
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
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 分层路由闭环（Layer 1 + Layer 3）：顶层分类 → 模块家族 → 工具+参数 → 校验 → 执行 → 验证 → 分流。
 *
 * <p><b>设计要点</b>：小模型（1.5B 级）的瓶颈不在"选"，而在"找"。所以每一轮只让它做一个判断，
 * 并且只看到局部上下文：</p>
 * <ol>
 *   <li><b>第一跳</b>（{@code agent.route.hop1=auto} 时由规则先行，歧义才问模型）：
 *       只给"模型能力 / 系统能力"两类 → 认知负荷最低，且能立刻把闲聊类问题从工具链里摘出去</li>
 *   <li><b>第二跳</b>：只给模块家族的短名列表（内置能力模块 + swag 真实模块）→ 输出 ModuleRoute</li>
 *   <li><b>第三跳</b>：只把选中家族的完整 schema + 最近 3 条观测 + 真实 id 白名单给它 → 输出 ToolSelection</li>
 * </ol>
 *
 * <p><b>为什么必须分层</b>：把两跳合并会把家族选择的错误率传导到工具选择上，
 * 而且小模型在长候选列表中容易"滑走"。分层之后，家族内选对具体工具的概率才谈得上稳定。</p>
 *
 * <p><b>分流（Layer 3）</b>：验证通过且置信度 ≥ 0.75 本地执行；0.45~0.75 执行但标记软验证
 * （下一步失败优先升级而不是重试）；&lt; 0.45 不执行，交给升级模型/窄化重问。
 * 业务规则硬违规直接终止路径，不升级不重试。</p>
 *
 * <p><b>终止与报告</b>：完成/部分完成/受阻三种状态，{@code blocked_at} 明确到"第几步、什么原因、
 * 最后一次有效观测"，把失败变成可定位的工程信号，而不是一句"Agent 没做出来"。</p>
 */
@Service
public class AgentRouteLoop {

    private static final Logger log = LoggerFactory.getLogger(AgentRouteLoop.class);

    /** 返回值：已处理（无论成功失败都会发 done） */
    public static final int HANDLED = 1;
    /** 返回值：不处理（交给上层） */
    public static final int NOT_HANDLED = 0;

    /** 注入模型的最大上下文：分层路由每跳都要"少上下文"，这里再兜一层 */
    private static final int ROUTE_WINDOW_CAP = 4096;
    private static final int OBS_KEEP = 6;
    private static final int OBS_ITEM_CHARS = 900;

    private static final Pattern TOOL_FIELD = Pattern.compile("\"tool\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern MODULE_FIELD = Pattern.compile("\"module\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern SUB_FIELD = Pattern.compile("\"sub\"\\s*:\\s*\"([^\"]+)\"");

    @Autowired private AIChatService aiChatService;
    @Autowired private AgentContextService contextService;
    @Autowired private AgentRouteSchema schema;
    @Autowired private AgentRouteValidator validator;
    @Autowired private AgentRunner runner;
    @Autowired private TokenBudgetService tokenBudget;
    @Autowired private AgentToolRegistry registry;

    private final ObjectMapper mapper = new ObjectMapper();

    // ==================== 入口 ====================

    public int run(JsonNode root, Consumer<Map<String, Object>> emit, BooleanSupplier cancelled) {
        long started = System.currentTimeMillis();
        long deadlineMs = cfgLong("agent.loop.deadline.seconds", 180) * 1000L;

        Map<String, Object> ctx = contextService.build();
        String question = root.path("question").asText("").trim();
        String sessionId = root.path("sessionId").asText("route-" + System.currentTimeMillis());
        String backend = root.path("backend").asText("");
        String model = root.path("model").asText("");
        if (backend.isEmpty()) backend = defaultBackend();
        double temperature = root.has("temperature") ? root.path("temperature").asDouble(0.2) : 0.2;
        int window = Math.min(tokenBudget.windowOf(backend), ROUTE_WINDOW_CAP);
        String rootDir = str(ctx.get("root"));

        if (question.isEmpty()) {
            emitAnswer(emit, "请输入你要做的事，例如「列出项目 API」「查一下库表」「检查连接是否可用」。");
            emitDone(emit, 1, started, "completed", "completed");
            return HANDLED;
        }

        // ---------- Layer 1 · 第一跳：顶层类别 ----------
        emitIntent(emit, "L1 顶层路由", "判断问题属于「模型能力」还是「系统能力」", "running", 1, 1, "rule");
        Decision top = hop1(question, sessionId, backend, model, temperature, window,
                ctx, emit, cancelled, started, deadlineMs);
        emitIntent(emit, "L1 顶层路由",
                "判定：" + (AgentRouteSchema.CAT_CHAT.equals(top.category) ? "模型能力" : "系统能力")
                        + "（来源 " + ("rule".equals(top.by) ? "规则" : "模型")
                        + "，置信度 " + fmt(top.confidence) + "）"
                        + (top.rationale.isEmpty() ? "" : " · " + top.rationale),
                "done", 1, 1, top.by);
        emitRoute(emit, top, "", "");

        if (AgentRouteSchema.CAT_CHAT.equals(top.category)) {
            runChat(question, root, sessionId, backend, model, temperature, window, ctx, emit, cancelled, started, deadlineMs);
            return HANDLED;
        }
        if (cancelled.getAsBoolean() || System.currentTimeMillis() - started > deadlineMs) {
            emitAnswer(emit, "已停止。");
            emitDone(emit, 1, started, "aborted", "blocked");
            return HANDLED;
        }

        // ---------- Layer 1 · 第二跳：模块家族 ----------
        List<AgentRouteSchema.Family> families = schema.families(rootDir);
        long swagCount = families.stream().filter(f -> "api".equals(f.kind)).count();
        emitIntent(emit, "L1 模块路由",
                "可选模块 " + families.size() + " 个（能力 " + (families.size() - swagCount)
                        + " · swag 接口模块 " + swagCount + "）", "running", 2, 1, "model");

        AgentRouteSchema.ModulePick pick = hop2(question, families, sessionId, backend, model,
                temperature, window, ctx, emit, cancelled, started, deadlineMs);
        AgentRouteSchema.Family family = schema.byId(families, pick.id);
        if (family == null) {
            // 家族都选不出来：明确说明，而不是莫名其妙结束
            String why = "未能从 " + families.size() + " 个真实模块中确定查询范围（模型输出：" + brief(pick.id, 60) + "）";
            emitIntent(emit, "L1 模块路由", why, "done", 2, 1, pick.by);
            emitAnswer(emit, "【无法确定范围】\n\n" + why +
                    "\n\n请把问题说得更具体一点，例如指明「项目代码 / 项目接口 / 服务器系统 / 连接 / 数据库 / SSH / 构建」中的哪一类。");
            emitDone(emit, 1, started, "failed", "blocked");
            return HANDLED;
        }
        emitIntent(emit, "L1 模块路由",
                "选定模块：" + family.label + "（" + family.id + "，来源 " + ("rule".equals(pick.by) ? "规则" : "模型")
                        + "，置信度 " + fmt(pick.confidence) + "）",
                "done", 2, 1, pick.by);
        emitRoute(emit, top, family.id, family.label);

        // ---------- Layer 1/2/3 · 工具级闭环 ----------
        return toolLoop(question, family, ctx, rootDir, sessionId, backend, model, temperature,
                window, emit, cancelled, started, deadlineMs);
    }

    // ==================== 第一跳 ====================

    private Decision hop1(String question, String sessionId, String backend, String model,
                          double temperature, int window, Map<String, Object> ctx,
                          Consumer<Map<String, Object>> emit, BooleanSupplier cancelled,
                          long started, long deadlineMs) {
        Decision d = new Decision();
        String mode = cfg("agent.route.hop1", "auto");
        String heur = heuristicCategory(question);
        if (!"model".equalsIgnoreCase(mode) && heur != null) {
            d.category = heur;
            d.by = "rule";
            d.confidence = 0.9;
            d.rationale = "关键词命中明确";
            return d;
        }
        String reply = askModel(schema.hop1Prompt(question), "只输出 JSON。", sessionId + "-hop1",
                backend, model, temperature, window, "思考类别中…", emit, cancelled, started, deadlineMs);
        String cat = schema.parseCategory(reply);
        if (cat.isEmpty()) cat = heur == null ? AgentRouteSchema.CAT_SYSTEM : heur;
        d.category = cat;
        d.by = "model";
        d.confidence = AgentRouteSchema.parseConfidence(AgentRouteSchema.extractJson(reply));
        d.rationale = firstLine(reply, "").replaceAll("^\\{.*", "").trim();
        return d;
    }

    /** 关键词兜底：只在信号明确时返回，两个方向都命中或都没命中返回 null（交给模型） */
    private String heuristicCategory(String q) {
        String s = q.toLowerCase(Locale.ROOT);
        boolean sys = has(s, "项目", "代码", "文件", "目录", "结构", "接口", "api", "endpoint",
                "数据库", "库表", "数据表", "表结构", "sql", "连接", "ssh", "远程", "服务器", "主机",
                "系统信息", "磁盘", "内存", "进程", "端口", "日志", "编译", "构建", "打包", "maven",
                "部署", "配置", "依赖", "类名", "方法", "报错", "异常", "堆栈", "性能");
        boolean chat = has(s, "你好", "您好", "谢谢", "你是谁", "你叫什么", "你能做什么", "你会什么",
                "解释一下", "是什么意思", "什么是", "讲讲", "聊聊", "翻译", "润色", "写一段", "写个文案");
        if (sys && !chat) return AgentRouteSchema.CAT_SYSTEM;
        if (chat && !sys) return AgentRouteSchema.CAT_CHAT;
        if (!sys && !chat && q.length() <= 30) return AgentRouteSchema.CAT_CHAT;
        return null;
    }

    // ==================== 第二跳 ====================

    private AgentRouteSchema.ModulePick hop2(String question, List<AgentRouteSchema.Family> families,
                                             String sessionId, String backend, String model,
                                             double temperature, int window, Map<String, Object> ctx,
                                             Consumer<Map<String, Object>> emit, BooleanSupplier cancelled,
                                             long started, long deadlineMs) {
        String reply = askModel(schema.hop2Prompt(question, families), "只输出 JSON。", sessionId + "-hop2",
                backend, model, temperature, window, "思考模块中…", emit, cancelled, started, deadlineMs);
        AgentRouteSchema.ModulePick pick = schema.matchFamily(reply, families);
        if (pick.valid) return pick;

        // 模型没给出合法家族 → 用关键词在模块名/描述里找一次（仍只接受真实家族）
        AgentRouteSchema.ModulePick kw = keywordFamily(question, families);
        if (kw.valid) return kw;

        // 再给模型一次机会：把候选收敛到前 6 个短名，明确要求只回 id
        List<AgentRouteSchema.Family> small = families.size() > 6 ? families.subList(0, 6) : families;
        String retry = askModel("只能从下面这些 id 里选一个，直接输出 {\"module\":\"id\"}：\n"
                        + idsOf(small) + "\n问题：" + question,
                "只输出 JSON。", sessionId + "-hop2b", backend, model, temperature, window,
                "重新确认模块中…", emit, cancelled, started, deadlineMs);
        return schema.matchFamily(retry, families);
    }

    private AgentRouteSchema.ModulePick keywordFamily(String question, List<AgentRouteSchema.Family> families) {
        AgentRouteSchema.ModulePick p = new AgentRouteSchema.ModulePick();
        String q = question.toLowerCase(Locale.ROOT);
        AgentRouteSchema.Family best = null;
        int bestScore = 0;
        for (AgentRouteSchema.Family f : families) {
            int score = 0;
            String label = f.label.toLowerCase(Locale.ROOT);
            if (!label.isEmpty() && q.contains(label)) score += 5;
            for (String w : f.desc.toLowerCase(Locale.ROOT).split("[、，,/\\s]+")) {
                if (w.length() >= 2 && q.contains(w)) score += 1;
            }
            if (f.id.startsWith("api:") && (q.contains("接口") || q.contains("api"))) score += 2;
            if (score > bestScore) { bestScore = score; best = f; }
        }
        if (best != null && bestScore >= 2) {
            p.id = best.id;
            p.label = best.label;
            p.valid = true;
            p.by = "rule";
            p.confidence = Math.min(0.9, 0.5 + bestScore * 0.05);
        }
        return p;
    }

    // ==================== 工具级闭环（Layer 2 + Layer 3）====================

    private int toolLoop(String question, AgentRouteSchema.Family family, Map<String, Object> ctx,
                         String rootDir, String sessionId, String backend, String model,
                         double temperature, int window, Consumer<Map<String, Object>> emit,
                         BooleanSupplier cancelled, long started, long deadlineMs) {
        int maxTurns = cfgInt("agent.route.maxTurns", 10);
        AgentLoopGuard guard = new AgentLoopGuard(maxTurns,
                cfgInt("agent.route.exactRepeat", 3),
                cfgDouble("agent.route.simThreshold", 0.92),
                cfgInt("agent.route.simConsecutive", 3),
                cfgInt("agent.route.oscillationCycles", 3));
        double executeConf = cfgDouble("agent.route.confidence.execute", 0.75);
        double softConf = cfgDouble("agent.route.confidence.soft", 0.45);
        int maxEscalations = cfgInt("agent.route.maxEscalations", 3);

        List<String> observations = new ArrayList<>();
        List<String> fullOutputs = new ArrayList<>();
        List<String> fingerprints = new ArrayList<>();
        List<String> completed = new ArrayList<>();
        String lastRejection = "";
        boolean softVerified = false;
        int escalations = 0;
        int rejects = 0;
        int turns = 0;
        String status = "completed";
        String blockedStep = "";
        String blockedReason = "";
        String lastValidObservation = "";
        String finalAnswer = "";

        for (int turn = 1; turn <= maxTurns; turn++) {
            turns = turn;
            if (cancelled.getAsBoolean()) {
                status = "blocked";
                blockedStep = "第 " + turn + " 步";
                blockedReason = "用户停止";
                break;
            }
            if (System.currentTimeMillis() - started > deadlineMs) {
                status = "blocked";
                blockedStep = "第 " + turn + " 步";
                blockedReason = "达到时间上限（" + (deadlineMs / 1000) + "s）";
                break;
            }
            String tripped = guard.tripped();
            if (tripped != null) {
                status = "blocked";
                blockedStep = "第 " + turn + " 步";
                blockedReason = "循环守卫触发：" + tripped;
                emitGuard(emit, tripped, turn);
                break;
            }

            // ---- 第三跳：只在该家族内选工具 + 填参数 ----
            emitIntent(emit, "L1 工具路由", "在「" + family.label + "」内选择工具与参数", "running", 3, turn, "model");
            Draft draft = decide(question, family, observations, lastRejection, false,
                    sessionId, backend, model, temperature, window, ctx, emit, cancelled, started, deadlineMs);
            if (cancelled.getAsBoolean()) { status = "blocked"; blockedReason = "用户停止"; break; }

            if (draft.finish) {
                emitIntent(emit, "L1 工具路由", "模型判断信息已足够，结束执行", "done", 3, turn, "model");
                if (!draft.note.isEmpty()) finalAnswer = draft.note;
                break;
            }
            emitIntent(emit, "L1 工具路由",
                    "选择：" + draft.tool + shortArgs(draft.args) + "（置信度 " + fmt(draft.confidence) + "）",
                    "done", 3, turn, "model");

            // ---- Layer 2：确定性校验 ----
            AgentRouteValidator.Result v = validator.validate(family.id, draft.tool, draft.args, ctx, fingerprints);
            if (!v.ok) {
                rejects++;
                emitValidate(emit, turn, false, v.rejectionText(), v.hard);
                emitIntent(emit, "L2 校验", "拒绝：" + v.rejectionText() + (v.hard ? "（硬违规，终止）" : "（回灌给模型修正）"),
                        "done", 4, turn, "rule");
                lastRejection = v.rejectionText();
                guard.record("reject:" + draft.tool, draft.tool, "拒绝 " + draft.tool + " " + v.code);
                if (v.hard) {
                    status = "blocked";
                    blockedStep = "第 " + turn + " 步";
                    blockedReason = "业务规则硬违规 → " + v.rejectionText();
                    break;
                }
                if (rejects >= 2 || guard.tripped() != null) {
                    // 连续两次被同一个原因挡住 → 升级，而不是继续问同一个模型
                    if (escalations + 1 > maxEscalations) {
                        status = "blocked";
                        blockedStep = "第 " + turn + " 步";
                        blockedReason = "连续 " + escalations + " 次升级仍无法推进：" + lastRejection;
                        break;
                    }
                    escalations++;
                    String esc = escalate(question, family, observations, lastRejection,
                            sessionId, backend, model, temperature, window, ctx, emit, cancelled, started, deadlineMs);
                    Draft ed = parseDraft(esc);
                    if (ed.finish) { if (!ed.note.isEmpty()) finalAnswer = ed.note; break; }
                    AgentRouteValidator.Result ev = validator.validate(family.id, ed.tool, ed.args, ctx, fingerprints);
                    if (!ev.ok) {
                        status = "blocked";
                        blockedStep = "第 " + turn + " 步";
                        blockedReason = "升级后仍被拒绝：" + ev.rejectionText();
                        break;
                    }
                    draft = ed;
                    v = ev;
                    rejects = 0;
                } else {
                    continue;
                }
            } else {
                emitValidate(emit, turn, true, "schema/模块归属/重复/业务规则 全部通过", false);
            }

            // ---- Layer 3：步级分流 ----
            double conf = draft.confidence;
            if (conf < softConf) {
                emitIntent(emit, "L3 分流", "置信度 " + fmt(conf) + " 低于 " + fmt(softConf) + "，不本地执行，升级单步决策",
                        "done", 5, turn, "rule");
                escalations++;
                if (escalations > maxEscalations) {
                    status = "blocked";
                    blockedStep = "第 " + turn + " 步";
                    blockedReason = "升级次数超过上限（" + maxEscalations + "）";
                    break;
                }
                String esc = escalate(question, family, observations, lastRejection,
                        sessionId, backend, model, temperature, window, ctx, emit, cancelled, started, deadlineMs);
                Draft ed = parseDraft(esc);
                if (ed.finish) { if (!ed.note.isEmpty()) finalAnswer = ed.note; break; }
                AgentRouteValidator.Result ev = validator.validate(family.id, ed.tool, ed.args, ctx, fingerprints);
                emitValidate(emit, turn, ev.ok, ev.ok ? "升级后的动作通过校验" : ev.rejectionText(), ev.hard);
                if (!ev.ok) {
                    status = "blocked";
                    blockedStep = "第 " + turn + " 步";
                    blockedReason = "升级后的动作被拒绝：" + ev.rejectionText();
                    break;
                }
                draft = ed;
                v = ev;
            } else if (conf < executeConf) {
                softVerified = true;
                emitIntent(emit, "L3 分流", "置信度 " + fmt(conf) + " 处于软验证区间，本地执行但下一步失败优先升级",
                        "done", 5, turn, "rule");
            } else {
                emitIntent(emit, "L3 分流", "置信度 " + fmt(conf) + " ≥ " + fmt(executeConf) + "，本地执行",
                        "done", 5, turn, "rule");
            }

            // ---- 执行 ----
            String id = "r" + turn + "s1";
            Map<String, Object> step = buildStep(id, v, turn, rootDir);
            Map<String, Object> roundEvt = new LinkedHashMap<>();
            roundEvt.put("type", "round");
            roundEvt.put("index", turn);
            roundEvt.put("total", maxTurns);
            roundEvt.put("title", "第 " + turn + " 步 · " + family.label);
            List<Map<String, Object>> steps = new ArrayList<>();
            steps.add(step);
            roundEvt.put("steps", steps);
            roundEvt.put("estimatedMs", AgentToolRegistry.etaMs(v.tool));
            roundEvt.put("source", "route");
            emit.accept(roundEvt);

            long t0 = System.currentTimeMillis();
            final String[] out = {""};
            final boolean[] failed = {false};
            Map<String, Object> runRoot = new LinkedHashMap<>();
            runRoot.put("steps", steps);
            try {
                runner.run(mapper.valueToTree(runRoot), evt -> {
                    if ("step".equals(evt.get("type"))) {
                        String st = str(evt.get("status"));
                        if ("done".equals(st)) out[0] = str(evt.get("output"));
                        if ("error".equals(st)) {
                            failed[0] = true;
                            out[0] = str(evt.get("output"));
                        }
                    }
                    emit.accept(evt);
                });
            } catch (Exception e) {
                failed[0] = true;
                out[0] = "执行异常：" + e.getMessage();
                emit(emit, "error", "message", out[0]);
            }
            long dur = System.currentTimeMillis() - t0;

            boolean ok = !failed[0] && AgentLoopService.verifyOutput(toolOf(step), out[0]);
            String note = ok ? "" : brief(out[0].isEmpty() ? "无输出" : out[0], 200);
            emitVerify(emit, id, str(step.get("title")), turn, ok, note);

            Map<String, Object> roundDone = new LinkedHashMap<>();
            roundDone.put("type", "round_done");
            roundDone.put("index", turn);
            roundDone.put("durationMs", dur);
            roundDone.put("estimatedMs", roundEvt.get("estimatedMs"));
            roundDone.put("failed", ok ? 0 : 1);
            emit.accept(roundDone);

            String obs = "- [" + turn + "] " + toolOf(step) + shortArgs(v.args) + " → "
                    + brief(out[0], OBS_ITEM_CHARS);
            observations.add(obs);
            if (observations.size() > OBS_KEEP) observations.remove(0);
            fullOutputs.add("- [" + turn + "] " + toolOf(step) + shortArgs(v.args) + "\n" + brief(out[0], 6000));
            fingerprints.add(v.fingerprint);
            guard.record(v.fingerprint, toolOf(step), obs);

            if (ok) {
                completed.add(toolOf(step) + shortArgs(v.args));
                lastValidObservation = brief(out[0], 400);
                lastRejection = "";
                softVerified = false;
                rejects = 0;
            } else {
                lastRejection = "执行未通过验证：" + note;
                if (softVerified) {
                    emitIntent(emit, "L3 分流", "软验证步骤失败 → 下一步优先升级，不重复重试", "done", 5, turn, "rule");
                    escalations++;
                }
            }

            // 收敛判定：一次性查询拿到有效数据就整理答案；只读类模块最多两步（防长链空转）。
            // 注意：conn 在数据/远程模块里只是"拿真实 id"的前置动作，不能据此收敛。
            boolean converge = ok && !prereqOnly(family, toolOf(step))
                    && (oneShot(family, toolOf(step)) || completed.size() >= 2);
            if (converge) {
                emitIntent(emit, "L1 工具路由", "已拿到有效真实数据，进入整理", "done", 3, turn, "rule");
                break;
            }
            if (turn == maxTurns) {
                status = "partial";
                blockedStep = "第 " + turn + " 步";
                blockedReason = "达到最大轮次（" + maxTurns + "），仍有未完成部分";
            }
        }

        String trippedFinal = guard.tripped();
        if (trippedFinal != null && "completed".equals(status)) {
            status = "blocked";
            blockedReason = "循环守卫触发：" + trippedFinal;
        }
        return finish(question, family, observations, fullOutputs, completed, escalations, turns, status,
                blockedStep, blockedReason, lastValidObservation, lastRejection, finalAnswer,
                sessionId, backend, model, temperature, window, ctx, emit, cancelled, started, deadlineMs);
    }

    // ==================== 决策（第三跳 / 升级）====================

    private Draft decide(String question, AgentRouteSchema.Family family, List<String> observations,
                         String rejection, boolean escalate, String sessionId, String backend,
                         String model, double temperature, int window, Map<String, Object> ctx,
                         Consumer<Map<String, Object>> emit, BooleanSupplier cancelled,
                         long started, long deadlineMs) {
        String prompt = schema.hop3Prompt(question, family, observations, rejection, escalate, ctx);
        String reply = askModel(prompt, "只输出一个 JSON 对象。", sessionId + "-hop3",
                backend, model, temperature, window, "思考工具与参数中…", emit, cancelled, started, deadlineMs);
        return parseDraft(reply);
    }

    /**
     * 步级升级：只接"当前一步"，不接整个任务。
     *
     * <p>升级上下文只包含：当前候选 + 导致升级的具体信号 + 最近 2–3 条观测。
     * 步级 handoff 的 token 效率优势正来自这种窄上下文。</p>
     */
    private String escalate(String question, AgentRouteSchema.Family family, List<String> observations,
                            String signal, String sessionId, String backend, String model,
                            double temperature, int window, Map<String, Object> ctx,
                            Consumer<Map<String, Object>> emit, BooleanSupplier cancelled,
                            long started, long deadlineMs) {
        String escModel = cfg("agent.route.escalation.model", "");
        String useModel = escModel.isEmpty() ? model : escModel;
        String to = escModel.isEmpty() ? "窄化重问（同模型，只给一个模块的候选）" : escModel;
        emitEscalate(emit, family.id, to, signal);

        String prompt = schema.hop3Prompt(question, family, observations, signal, true, ctx)
                + "\n【升级原因】" + signal + "\n必须给出一个可执行的动作，参数完整。";
        return askModel(prompt, "只输出一个 JSON 对象。", sessionId + "-esc",
                backend, useModel, temperature, window, "升级决策中…", emit, cancelled, started, deadlineMs);
    }

    /** 解析 ToolSelection 草稿（容错：去围栏、配平括号、字段缺失不抛异常） */
    private Draft parseDraft(String raw) {
        Draft d = new Draft();
        d.raw = raw == null ? "" : raw;
        if (raw == null || raw.trim().isEmpty()) return d;
        String json = AgentRouteSchema.extractJson(raw);
        String tool = "";
        Matcher tm = TOOL_FIELD.matcher(json.isEmpty() ? raw : json);
        if (tm.find()) tool = tm.group(1).trim();
        if (tool.isEmpty()) {
            // 退化：模型直接回了一个工具名
            String t = raw.trim().split("[\\s{]", 2)[0].toLowerCase(Locale.ROOT);
            if (AgentToolRegistry.isAllowed(t)) tool = t;
        }
        d.tool = tool;
        d.confidence = json.isEmpty() ? 0.5 : AgentRouteSchema.parseConfidence(json);

        if ("finish".equalsIgnoreCase(tool) || "done".equalsIgnoreCase(tool) || "answer".equalsIgnoreCase(tool)) {
            d.finish = true;
            d.tool = "finish";
            d.note = fieldText(json, "answer");
            if (d.note.isEmpty()) d.note = fieldText(json, "result");
            return d;
        }
        if (!json.isEmpty()) {
            try {
                JsonNode node = mapper.readTree(json);
                JsonNode args = node.path("arguments");
                if (args.isObject()) {
                    java.util.Iterator<Map.Entry<String, JsonNode>> it = args.fields();
                    while (it.hasNext()) {
                        Map.Entry<String, JsonNode> e = it.next();
                        JsonNode v = e.getValue();
                        if (v.isTextual()) d.args.put(e.getKey(), v.asText());
                        else if (v.isNumber()) d.args.put(e.getKey(), v.asText());
                        else if (v.isBoolean()) d.args.put(e.getKey(), v.asBoolean());
                    }
                }
            } catch (Exception ignore) {
                // 解析失败 → 走 schema 校验的 missing_field 分支，把具体原因回灌给模型
            }
        }
        return d;
    }

    // ==================== 收敛与报告 ====================

    private int finish(String question, AgentRouteSchema.Family family, List<String> observations,
                       List<String> fullOutputs, List<String> completed, int escalations, int turns, String status,
                       String blockedStep, String blockedReason, String lastValidObservation,
                       String lastRejection, String draftAnswer, String sessionId, String backend,
                       String model, double temperature, int window, Map<String, Object> ctx,
                       Consumer<Map<String, Object>> emit, BooleanSupplier cancelled,
                       long started, long deadlineMs) {
        String answer = draftAnswer;
        if (answer == null || answer.trim().isEmpty()) {
            if (observations.isEmpty()) {
                answer = "【未获得有效数据】\n\n模块：" + family.label + "（" + family.id + "）\n"
                        + "原因：" + (blockedReason.isEmpty() ? "工具没有返回可验证的结果" : blockedReason)
                        + (lastRejection.isEmpty() ? "" : "\n最后反馈：" + lastRejection)
                        + "\n\n建议：确认工作区目录/连接配置，或把问题说得更具体后重试。";
                if ("completed".equals(status)) status = "blocked";
            } else {
                List<String> source = fullOutputs.isEmpty() ? observations : fullOutputs;
                answer = synthesize(question, family, source, sessionId, backend, model,
                        temperature, window, ctx, emit, cancelled, started, deadlineMs);
            }
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("type", "report");
        report.put("status", status);
        report.put("category", AgentRouteSchema.CAT_SYSTEM);
        report.put("family", family.id);
        report.put("familyLabel", family.label);
        report.put("completed_steps", completed);
        report.put("final_result", brief(answer, 600));
        report.put("escalations_used", escalations);
        report.put("total_turns", turns);
        Map<String, Object> blocked = new LinkedHashMap<>();
        blocked.put("step", blockedStep);
        blocked.put("reason", blockedReason);
        blocked.put("last_rejection", lastRejection);
        blocked.put("last_valid_observation", lastValidObservation);
        report.put("blocked_at", blocked);
        emit.accept(report);

        String result = "completed".equals(status) ? "done" : ("partial".equals(status) ? "partial" : "failed");
        emitAnswer(emit, answer);
        emitDone(emit, turns, started, result, status);
        return HANDLED;
    }

    /** 把真实观测整理成回答（只给观测，不给完整对话，控制上下文） */
    private String synthesize(String question, AgentRouteSchema.Family family, List<String> observations,
                              String sessionId, String backend, String model, double temperature,
                              int window, Map<String, Object> ctx, Consumer<Map<String, Object>> emit,
                              BooleanSupplier cancelled, long started, long deadlineMs) {
        StringBuilder sb = new StringBuilder();
        sb.append("用户问题：").append(question).append("\n\n");
        sb.append("下面是工具读取的【真实观测】，这是唯一可信来源：\n");
        for (String o : observations) sb.append(o).append("\n");
        sb.append("\n要求：\n1) 直接回答用户问题，用简洁 Markdown；\n");
        sb.append("2) 只能使用上面观测里出现的真实名称/路径/数值，严禁编造；\n");
        sb.append("3) 观测里没有的内容明确说\"未获取到\"，不要猜；\n");
        sb.append("4) 不要复述这段指令，不要输出 JSON。");
        String reply = askModelStream(sb.toString(), "你是严谨的开发助手，只依据给定观测作答。",
                sessionId + "-answer", backend, model, temperature, window, emit, cancelled, started, deadlineMs);
        if (reply != null && !reply.trim().isEmpty()) return reply.trim();
        StringBuilder fallback = new StringBuilder("根据真实观测（" + family.label + "）：\n\n");
        for (String o : observations) fallback.append(o).append("\n");
        return fallback.toString();
    }

    // ==================== chat 路径（精简 prompt，无工具清单）====================

    private void runChat(String question, JsonNode root, String sessionId, String backend, String model,
                         double temperature, int window, Map<String, Object> ctx,
                         Consumer<Map<String, Object>> emit, BooleanSupplier cancelled,
                         long started, long deadlineMs) {
        emit(emit, "status", "text", "识别为模型能力（闲聊/解释/推理/写作），不调用工具，直接回答…");
        StringBuilder sys = new StringBuilder();
        sys.append("你是 OmniCode 工作台的开发助手，回答简洁、准确、可执行。");
        String wsName = str(ctx.get("workspaceName"));
        if (!wsName.isEmpty()) sys.append("当前工作区：").append(wsName).append("。");
        sys.append("用 Markdown 输出，不要提及内部路由与工具。");

        List<Map<String, String>> msgs = new ArrayList<>();
        msgs.add(msg("system", sys.toString()));
        JsonNode history = root.path("messages");
        if (history.isArray()) {
            int from = Math.max(0, history.size() - 6);
            for (int i = from; i < history.size(); i++) {
                JsonNode m = history.get(i);
                String role = m.path("role").asText("");
                if (!"user".equals(role) && !"assistant".equals(role)) continue;
                if (i == history.size() - 1 && "user".equals(role)) continue;
                msgs.add(msg(role, brief(m.path("content").asText(""), 1500)));
            }
        }
        msgs.add(msg("user", question));

        final StringBuilder acc = new StringBuilder();
        Consumer<String> onContent = chunk -> {
            if (chunk == null || chunk.isEmpty()) return;
            acc.append(chunk);
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("type", "answer_delta");
            e.put("round", 1);
            e.put("text", chunk);
            emit.accept(e);
        };
        BooleanSupplier stop = () -> cancelled.getAsBoolean() || System.currentTimeMillis() - started > deadlineMs;
        String reply;
        try {
            reply = aiChatService.chatCollect(sessionId, question, msgs, backend, model, temperature,
                    null, null, window, null, stop, onContent);
        } catch (Exception e) {
            reply = null;
            emit(emit, "error", "message", "模型调用失败：" + e.getMessage());
        }
        String text = (reply == null || reply.trim().isEmpty()) ? acc.toString().trim() : reply.trim();
        if (text.isEmpty()) text = "模型没有返回内容，请重试或换一个模型后端。";
        emitAnswer(emit, text);
        emitDone(emit, 1, started, "completed", "completed");
    }

    // ==================== 只做决策（供 /agent/route/decide 调试）====================

    /**
     * 只跑前两跳，不执行任何工具：用于前端展示"系统会怎么理解这个问题"，
     * 也方便调 prompt 时观察模型的家族选择。
     */
    public Map<String, Object> decideOnly(String question, String backend, String model) {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> ctx = contextService.build();
        String useBackend = (backend == null || backend.isEmpty()) ? defaultBackend() : backend;
        int window = Math.min(tokenBudget.windowOf(useBackend), ROUTE_WINDOW_CAP);
        String sid = "decide-" + System.currentTimeMillis();
        Consumer<Map<String, Object>> sink = e -> { };

        Decision top = hop1(question, sid, useBackend, model, 0.2, window, ctx, sink, () -> false,
                System.currentTimeMillis(), 60_000);
        out.put("category", top.category);
        out.put("categoryBy", top.by);
        out.put("categoryConfidence", top.confidence);
        out.put("rationale", top.rationale);

        if (AgentRouteSchema.CAT_CHAT.equals(top.category)) {
            String kinds = askModel(schema.chatKindPrompt(question), "只输出 JSON。", sid + "-sub",
                    useBackend, model, 0.2, window, "思考子类中…", sink, () -> false,
                    System.currentTimeMillis(), 60_000);
            Matcher m = SUB_FIELD.matcher(AgentRouteSchema.extractJson(kinds));
            out.put("sub", m.find() ? m.group(1) : "chitchat");
            out.put("family", "");
            return out;
        }

        List<AgentRouteSchema.Family> families = schema.families(str(ctx.get("root")));
        AgentRouteSchema.ModulePick pick = hop2(question, families, sid, useBackend, model, 0.2, window,
                ctx, sink, () -> false, System.currentTimeMillis(), 120_000);
        AgentRouteSchema.Family f = schema.byId(families, pick.id);
        out.put("family", pick.id);
        out.put("familyLabel", f == null ? "" : f.label);
        out.put("familyBy", pick.by);
        out.put("familyConfidence", pick.confidence);
        out.put("familyCount", families.size());
        return out;
    }

    // ==================== 模型调用 ====================

    private String askModel(String prompt, String tail, String sid, String backend, String model,
                            double temperature, int window, String thinkingHint,
                            Consumer<Map<String, Object>> emit, BooleanSupplier cancelled,
                            long started, long deadlineMs) {
        List<Map<String, String>> msgs = new ArrayList<>();
        msgs.add(msg("system", "你只输出一个 JSON 对象，不要解释，不要 Markdown 围栏。" + tail));
        msgs.add(msg("user", prompt));
        emitThinking(emit, thinkingHint);
        BooleanSupplier stop = () -> cancelled.getAsBoolean() || System.currentTimeMillis() - started > deadlineMs;
        Runnable stopHeartbeat = startHeartbeat(emit, "模型正在决策，请稍候…");
        try {
            return aiChatService.chatCollect(sid, prompt, msgs, backend, model, temperature,
                    null, null, window, null, stop, null);
        } catch (Exception e) {
            log.warn("路由模型调用失败: {}", e.getMessage());
            emit(emit, "status", "text", "模型决策失败：" + e.getMessage());
            return "";
        } finally {
            stopHeartbeat.run();
        }
    }

    /** 模型同步等待期间每 3 秒发一条 progress，避免界面看起来卡死 */
    private Runnable startHeartbeat(Consumer<Map<String, Object>> emit, String phase) {
        AtomicBoolean done = new AtomicBoolean(false);
        ScheduledExecutorService pool = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "route-model-heartbeat");
            t.setDaemon(true);
            return t;
        });
        ScheduledFuture<?> task = pool.scheduleAtFixedRate(() -> {
            if (done.get()) return;
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("type", "progress");
            e.put("phase", phase);
            e.put("state", "thinking");
            emit.accept(e);
        }, 3, 3, TimeUnit.SECONDS);
        return () -> {
            done.set(true);
            task.cancel(false);
            pool.shutdownNow();
        };
    }

    private String askModelStream(String prompt, String system, String sid, String backend, String model,
                                  double temperature, int window, Consumer<Map<String, Object>> emit,
                                  BooleanSupplier cancelled, long started, long deadlineMs) {
        List<Map<String, String>> msgs = new ArrayList<>();
        msgs.add(msg("system", system));
        msgs.add(msg("user", prompt));
        final StringBuilder acc = new StringBuilder();
        Consumer<String> onContent = chunk -> {
            if (chunk == null || chunk.isEmpty()) return;
            acc.append(chunk);
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("type", "answer_delta");
            e.put("text", chunk);
            emit.accept(e);
        };
        BooleanSupplier stop = () -> cancelled.getAsBoolean() || System.currentTimeMillis() - started > deadlineMs;
        Runnable stopHeartbeat = startHeartbeat(emit, "模型正在整理答案，请稍候…");
        try {
            String reply = aiChatService.chatCollect(sid, prompt, msgs, backend, model, temperature,
                    null, null, window, null, stop, onContent);
            return (reply == null || reply.trim().isEmpty()) ? acc.toString() : reply;
        } catch (Exception e) {
            log.warn("整理答案失败: {}", e.getMessage());
            return acc.toString();
        } finally {
            stopHeartbeat.run();
        }
    }

    // ==================== 步骤构造与工具 ====================

    private Map<String, Object> buildStep(String id, AgentRouteValidator.Result v, int turn, String rootDir) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("id", id);
        // 工具在项目根目录下执行：tree/search/read/exec/api 都依赖它，显式带上避免回落到进程工作目录
        if (rootDir != null && !rootDir.isEmpty()) step.put("cwd", rootDir);
        step.put("type", v.tool);
        step.put("index", 1);
        step.put("round", turn);
        step.put("title", AgentToolRegistry.label(v.tool));
        step.put("detail", firstArgValue(v.args));
        step.put("status", "pending");
        for (Map.Entry<String, Object> e : v.args.entrySet()) step.put(e.getKey(), e.getValue());
        return step;
    }

    /** 一次性查询类工具：拿到有效数据就收敛，不必再问模型下一步 */
    private boolean oneShot(AgentRouteSchema.Family family, String tool) {
        if ("api".equals(family.kind)) return true;
        switch (tool) {
            case "api":
            case "conn":
            case "conntest":
            case "sysinfo":
            case "tree":
            case "search":
            case "read":
            case "readmany":
            case "sql":
            case "exec":
            case "ssh":
                return true;
            default:
                return false;
        }
    }

    /**
     * 前置动作：只为了拿真实 id 才调用的 conn。
     * 这类步骤成功不代表任务完成，不能触发收敛，否则"查库表"会停在连接清单上。
     */
    private boolean prereqOnly(AgentRouteSchema.Family family, String tool) {
        return "conn".equals(tool) && !AgentToolRegistry.M_CONN.equals(family.id);
    }

    private static String toolOf(Map<String, Object> step) {
        return str(step.get("type"));
    }

    private static String firstArgValue(Map<String, Object> args) {
        for (Map.Entry<String, Object> e : args.entrySet()) {
            String v = str(e.getValue());
            if (!v.isEmpty()) return brief(v, 160);
        }
        return "";
    }

    private static String shortArgs(Map<String, Object> args) {
        if (args == null || args.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("(");
        int i = 0;
        for (Map.Entry<String, Object> e : args.entrySet()) {
            if (i++ > 0) sb.append(", ");
            sb.append(e.getKey()).append("=").append(brief(str(e.getValue()), 60));
            if (i >= 3) break;
        }
        sb.append(")");
        return sb.toString();
    }

    private static String idsOf(List<AgentRouteSchema.Family> families) {
        StringBuilder sb = new StringBuilder();
        for (AgentRouteSchema.Family f : families) {
            sb.append("- ").append(f.id).append("  ").append(f.label).append("\n");
        }
        return sb.toString();
    }

    private static String fieldText(String json, String field) {
        if (json == null || json.isEmpty()) return "";
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : "";
    }

    private static String firstLine(String s, String def) {
        if (s == null || s.trim().isEmpty()) return def;
        int nl = s.indexOf('\n');
        String t = nl > 0 ? s.substring(0, nl) : s;
        return brief(t.trim(), 120);
    }

    private static String fmt(double d) {
        return String.format(Locale.ROOT, "%.2f", d);
    }

    private static boolean has(String text, String... keys) {
        for (String k : keys) if (text.contains(k)) return true;
        return false;
    }

    // ==================== 事件 ====================

    private void emitIntent(Consumer<Map<String, Object>> emit, String phase, String text,
                            String state, int layer, int turn, String by) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "intent");
        e.put("phase", phase);
        e.put("text", text);
        e.put("state", state);
        e.put("step", turn);
        e.put("layer", layer);
        e.put("by", by);
        emit.accept(e);
    }

    private void emitRoute(Consumer<Map<String, Object>> emit, Decision d, String familyId, String familyLabel) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "route");
        e.put("category", d.category);
        e.put("categoryBy", d.by);
        e.put("categoryConfidence", d.confidence);
        e.put("family", familyId);
        e.put("familyLabel", familyLabel);
        emit.accept(e);
    }

    private void emitValidate(Consumer<Map<String, Object>> emit, int turn, boolean ok, String note, boolean hard) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "validate");
        e.put("turn", turn);
        e.put("ok", ok);
        e.put("note", note);
        e.put("hard", hard);
        emit.accept(e);
    }

    private void emitEscalate(Consumer<Map<String, Object>> emit, String familyId, String to, String reason) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "escalate");
        e.put("family", familyId);
        e.put("to", to);
        e.put("reason", brief(reason, 200));
        emit.accept(e);
    }

    private void emitGuard(Consumer<Map<String, Object>> emit, String reason, int turn) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "guard");
        e.put("engine", reason);
        e.put("turn", turn);
        emit.accept(e);
    }

    private void emitThinking(Consumer<Map<String, Object>> emit, String hint) {
        if (hint == null || hint.isEmpty()) return;
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "thinking");
        e.put("text", hint);
        emit.accept(e);
    }

    private void emitVerify(Consumer<Map<String, Object>> emit, String id, String title,
                            int turn, boolean ok, String note) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("type", "verify");
        v.put("id", id);
        v.put("title", title);
        v.put("round", turn);
        v.put("ok", ok);
        if (!ok) v.put("note", note);
        emit.accept(v);
    }

    private void emitAnswer(Consumer<Map<String, Object>> emit, String text) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "answer");
        e.put("text", text == null ? "" : text);
        emit.accept(e);
    }

    private void emitDone(Consumer<Map<String, Object>> emit, int turns, long started,
                          String result, String status) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "done");
        e.put("rounds", turns);
        e.put("result", result);
        e.put("status", status);
        e.put("durationMs", System.currentTimeMillis() - started);
        emit.accept(e);
    }

    private static void emit(Consumer<Map<String, Object>> emit, String type, String key, String value) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", type);
        e.put(key, value);
        emit.accept(e);
    }

    private static Map<String, String> msg(String role, String content) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("content", content == null ? "" : content);
        return m;
    }

    // ==================== 配置 ====================

    static String cfg(String key, String def) {
        try {
            String v = com.omni.framework.spring.config.ConfigLoader.getProperty(key, "");
            return (v == null || v.trim().isEmpty()) ? def : v.trim();
        } catch (Exception e) {
            return def;
        }
    }

    static int cfgInt(String key, int def) {
        try {
            String v = com.omni.framework.spring.config.ConfigLoader.getProperty(key, "");
            if (v != null && !v.trim().isEmpty()) return Integer.parseInt(v.trim());
        } catch (Exception ignore) {}
        return def;
    }

    static double cfgDouble(String key, double def) {
        try {
            String v = com.omni.framework.spring.config.ConfigLoader.getProperty(key, "");
            if (v != null && !v.trim().isEmpty()) return Double.parseDouble(v.trim());
        } catch (Exception ignore) {}
        return def;
    }

    private static long cfgLong(String key, long def) {
        try {
            String v = com.omni.framework.spring.config.ConfigLoader.getProperty(key, "");
            if (v != null && !v.trim().isEmpty()) return Long.parseLong(v.trim());
        } catch (Exception ignore) {}
        return def;
    }

    private String defaultBackend() {
        try {
            return com.omni.framework.spring.config.ConfigLoader.getProperty("ai.backend.default", "ollama");
        } catch (Exception e) {
            return "ollama";
        }
    }

    // ==================== 小工具 ====================

    /** 第一跳判定结果 */
    private static final class Decision {
        String category = AgentRouteSchema.CAT_SYSTEM;
        String by = "model";
        double confidence = 0.6;
        String rationale = "";
    }

    /** 第三跳动作草稿 */
    private static final class Draft {
        String tool = "";
        Map<String, Object> args = new LinkedHashMap<>();
        double confidence = 0.6;
        boolean finish;
        String note = "";
        String raw = "";
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String brief(String s, int max) {
        if (s == null) return "";
        String t = s.replace("\n", " ").trim();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }
}
