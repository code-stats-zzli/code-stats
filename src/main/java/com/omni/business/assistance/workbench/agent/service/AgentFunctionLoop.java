package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.agent.service.AIChatService;
import com.omni.business.assistance.agent.service.backend.ToolCallResult;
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
 * 真实 Agent 闭环：模型只做 function_call，系统负责校验、执行、验证和回灌。
 *
 * <p>与旧路径的区别：</p>
 * <ul>
 *   <li>模型不再在正文里"写 JSON 计划"，而是由 Ollama 的 {@code tools} 参数做
 *       guided decoding，直接返回结构化 {@code tool_calls}；</li>
 *   <li>函数清单来自 {@link AgentFunctionManifest}——内置能力 + swag 真实 API 模块，
 *       不是模型凭记忆编出来的；</li>
 *   <li>一次只调一个函数，拿到真实 observation 后再决定下一步（小模型最稳的节奏）；</li>
 *   <li>每一步都过 {@link AgentRouteValidator}：越模块/参数错误/重复/违规 id 直接拒绝并回灌，
 *       让模型带着具体原因改，而不是自己脑补；</li>
 *   <li>独立的 {@link AgentLoopGuard} 检测语义循环和震荡，触发即终止并输出可定位的报告。</li>
 * </ul>
 */
@Service
public class AgentFunctionLoop {

    private static final Logger log = LoggerFactory.getLogger(AgentFunctionLoop.class);

    public static final int HANDLED = 1;
    public static final int NOT_HANDLED = 0;

    /** 单条 observation 回灌给模型的上限：小模型上下文越短越稳 */
    private static final int OBS_CHARS = 5000;
    /** 最终整理时保留的真实数据上限 */
    private static final int FINAL_CHARS = 6000;

    @Autowired private AIChatService aiChatService;
    @Autowired private AgentContextService contextService;
    @Autowired private TokenBudgetService tokenBudget;
    @Autowired private AgentFunctionManifest manifest;
    @Autowired private AgentRouteValidator validator;
    @Autowired private AgentRunner runner;
    @Autowired private AgentRouteSchema schema;
    @Autowired private AgentToolRegistry registry;
    @Autowired private AgentApiCatalog apiCatalog;

    private final ObjectMapper mapper = new ObjectMapper();

    /** 是否走函数调用主路径 */
    public static boolean enabled() {
        String v = cfg("agent.function.enabled", "true");
        return v == null || !"false".equalsIgnoreCase(v.trim());
    }

    /**
     * 是否由本循环处理：纯闲聊交回原路由（那边有更轻的直答路径），其余都走函数调用。
     */
    public boolean handles(String question) {
        if (!enabled() || question == null || question.trim().isEmpty()) return false;
        String q = question.trim().toLowerCase(Locale.ROOT);
        boolean chat = has(q, "你好", "您好", "谢谢", "你是谁", "你叫什么", "你能做什么", "你会什么",
                "翻译", "润色", "讲个笑话");
        boolean sys = has(q, "项目", "代码", "文件", "目录", "结构", "接口", "api", "数据库", "库表",
                "表", "sql", "连接", "ssh", "远程", "服务器", "磁盘", "内存", "进程", "构建", "打包",
                "maven", "查询", "读取", "搜索", "写入", "执行");
        return !(chat && !sys);
    }

    public int run(JsonNode root, Consumer<Map<String, Object>> emit, BooleanSupplier cancelled) {
        long started = System.currentTimeMillis();
        long deadlineMs = cfgLong("agent.loop.deadline.seconds", 180) * 1000L;
        int maxTurns = Math.max(1, Math.min(cfgInt("agent.function.maxTurns", 10), 16));

        Map<String, Object> ctx = contextService.build();
        String rootDir = str(ctx.get("root"));
        String question = root.path("question").asText("").trim();
        String sessionId = root.path("sessionId").asText("fn-" + System.currentTimeMillis());
        String backend = root.path("backend").asText("");
        String model = root.path("model").asText("");
        // 可选：限定只暴露某个 swag 模块的系统 API 函数（小模型一次只看一个模块的函数清单）
        String apiModule = root.path("apiModule").asText("").trim();
        boolean systemApiMode = root.path("systemApiMode").asBoolean(false);
        double temperature = root.has("temperature") ? root.path("temperature").asDouble(0.1) : 0.1;
        int window = Math.min(tokenBudget.windowOf(backend), cfgInt("agent.function.windowCap", 6144));

        if (question.isEmpty()) {
            emitAnswer(emit, "请输入你要做的事，例如「列出工作台模块的 API」「查看项目目录」「检查连接」。");
            done(emit, 0, started, "failed", "blocked", null);
            return HANDLED;
        }

        List<Map<String, Object>> tools = manifest.definitions(rootDir);
        // 系统 API 模式：函数清单完全来自 swag 真实接口（按模块自动生成，最终调用系统自己的方法）
        if (systemApiMode && apiCatalog != null) {
            tools = apiModule.isEmpty() ? apiCatalog.definitions() : apiCatalog.definitionsOf(apiModule);
            emitIntent(emit, "L1 方向列表", "已加载 swag 真实 API 函数：" + tools.size() + " 个" +
                    (apiModule.isEmpty() ? "" : "（模块 " + apiModule + "）"), "done", 1, "rule");
        }
        boolean nativeTools = false;

        // ---------- 初始意图与上下文 ----------
        if (!systemApiMode) {
            emitIntent(emit, "L1 函数调用", "已加载真实能力清单：" + tools.size() + " 个函数（内置能力 + swag 接口模块）",
                    "done", 1, "rule");
        }
        String familyHint = guessFamily(question, rootDir);
        if (!familyHint.isEmpty()) {
            emitIntent(emit, "L1 范围", "优先在本模块内选函数：" + familyHint, "done", 1, "rule");
        }
        Map<String, Object> ctxEvt = new LinkedHashMap<>();
        ctxEvt.put("type", "context");
        ctxEvt.put("window", window);
        ctxEvt.put("used", question.length() * 2);
        ctxEvt.put("ratio", window > 0 ? Math.round(question.length() * 200.0 / window) : 0);
        ctxEvt.put("backend", backend);
        ctxEvt.put("tools", tools.size());
        emit.accept(ctxEvt);

        // ---------- 对话历史：system + user，之后每轮追加 assistant/tool ----------
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(msg("system", systemPrompt(ctx, rootDir, systemApiMode, apiModule)));
        messages.add(msg("user", question));

        AgentLoopGuard guard = new AgentLoopGuard(maxTurns,
                cfgInt("agent.route.exactRepeat", 3),
                cfgDouble("agent.route.simThreshold", 0.92),
                cfgInt("agent.route.simConsecutive", 3),
                cfgInt("agent.route.oscillationCycles", 3));

        List<String> recentFingerprints = new ArrayList<>();
        List<String> completed = new ArrayList<>();
        List<String> observations = new ArrayList<>();
        String finalAnswer = "";
        String status = "completed";
        String blockedAt = "";
        String blockedReason = "";
        int turns = 0;
        int failedTurns = 0;

        // ---------- 主循环：选函数 → 校验 → 执行 → 回灌 → 再来 ----------
        for (int turn = 1; turn <= maxTurns; turn++) {
            turns = turn;
            if (cancelled.getAsBoolean()) {
                status = "aborted";
                blockedReason = "用户停止";
                break;
            }
            if (System.currentTimeMillis() - started > deadlineMs) {
                status = "partial";
                blockedReason = "达到时间上限 " + (deadlineMs / 1000) + "s";
                break;
            }

            // 小模型每轮只看一个模块的函数定义（范围明确时），否则看全量
            List<Map<String, Object>> visible;
            if (systemApiMode && apiCatalog != null) {
                // 系统 API 模式始终用 catalog 清单，不被内置家族裁剪
                visible = apiModule.isEmpty() ? apiCatalog.definitions() : apiCatalog.definitionsOf(apiModule);
            } else {
                visible = familyHint.isEmpty() ? tools : manifest.definitionsFor(familyHint, rootDir);
            }
            if (visible.isEmpty()) visible = tools;

            emitProgress(emit, turn, "模型选择函数", "thinking", 0);
            Map<String, Object> thinking = new LinkedHashMap<>();
            thinking.put("type", "thinking");
            thinking.put("round", turn);
            thinking.put("text", "模型正在从 " + visible.size() + " 个真实函数中选择下一步…");
            emit.accept(thinking);

            final int currentTurn = turn;
            final StringBuilder delta = new StringBuilder();
            final long[] lastProgressAt = {0};
            final String[] lastProgressText = {""};
            emitProgress(emit, turn, "模型正在思考并选择函数", "thinking", 0);
            long modelStarted = System.currentTimeMillis();
            ToolCallResult res = aiChatService.chatWithTools(model, messages, visible, backend,
                    temperature, window, chunk -> {
                        delta.append(chunk);
                        Map<String, Object> d = new LinkedHashMap<>();
                        d.put("type", "answer_delta");
                        d.put("round", currentTurn);
                        d.put("text", chunk);
                        emit.accept(d);
                    }, progress -> {
                        if (progress == null) return;
                        String txt = progress.trim();
                        if (txt.isEmpty()) return;
                        long now = System.currentTimeMillis();
                        boolean repeat = txt.equals(lastProgressText[0]);
                        if (now - lastProgressAt[0] < 220 || (repeat && now - lastProgressAt[0] < 3000)) return;
                        lastProgressAt[0] = now;
                        lastProgressText[0] = txt;
                        if (txt.startsWith("[工具]")) {
                            emitProgress(emit, currentTurn, txt.substring(4).trim(), "thinking", 0);
                        } else {
                            Map<String, Object> td = new LinkedHashMap<>();
                            td.put("type", "thinking_delta");
                            td.put("round", currentTurn);
                            td.put("text", clip(txt, 200));
                            emit.accept(td);
                        }
                    }, () -> cancelled.getAsBoolean()
                            || System.currentTimeMillis() - started > deadlineMs);
            Map<String, Object> thinkingDone = new LinkedHashMap<>();
            thinkingDone.put("type", "thinking_done");
            thinkingDone.put("round", currentTurn);
            thinkingDone.put("durationMs", System.currentTimeMillis() - modelStarted);
            emit.accept(thinkingDone);
            if (res == null) break;
            nativeTools = nativeTools || res.nativeTools;

            if (!res.hasCalls()) {
                finalAnswer = res.content.trim();
                emitIntent(emit, "L3 完成", "模型不再调用函数，直接给出答案", "done", 3, "model");
                break;
            }
            // 一次只执行一个函数：小模型多函数并行时参数容易互相污染
            ToolCallResult.ToolCall call = res.calls.get(0);
            String fn = call.name.trim();
            Map<String, Object> args = call.arguments;

            Map<String, Object> fcEvt = new LinkedHashMap<>();
            fcEvt.put("type", "function");
            fcEvt.put("round", turn);
            fcEvt.put("name", fn);
            fcEvt.put("arguments", args);
            fcEvt.put("native", res.nativeTools);
            emit.accept(fcEvt);
            emitIntent(emit, "L2 函数调用", fn + "(" + shortArgs(args) + ")", "done", 2, "model");

            // ---------- 系统真实 API 函数：swag 自动生成，经系统内部接口回调真实方法 ----------
            if (apiCatalog != null && apiCatalog.has(fn)) {
                int r = runSystemApi(emit, turn, fn, args, messages, guard, completed, observations,
                        recentFingerprints, currentTurn);
                if (r < 0) { // 硬违规
                    status = "blocked";
                    blockedAt = "第 " + turn + " 步";
                    blockedReason = "系统 API 函数校验失败";
                    break;
                }
                String trip = guard.tripped();
                if (trip != null) {
                    status = "blocked";
                    blockedAt = "第 " + turn + " 步";
                    blockedReason = trip;
                    emitIntent(emit, "L3 循环守卫", trip, "done", 3, "rule");
                    break;
                }
                continue;
            }

            // ---------- 确定性校验：拒绝要带字段级原因 ----------
            String fam = registry.moduleOf(fn);
            AgentRouteValidator.Result v = validator.validate(fam, fn, args, ctx, recentFingerprints);
            if (!v.ok) {
                failedTurns++;
                emitIntent(emit, "L2 校验拒绝", v.rejectionText(), "done", 2, "rule");
                Map<String, Object> ve = new LinkedHashMap<>();
                ve.put("type", "verify");
                ve.put("round", turn);
                ve.put("ok", false);
                ve.put("title", fn);
                ve.put("note", v.rejectionText());
                emit.accept(ve);
                String rejection = "函数 " + fn + " 被校验拒绝：" + v.rejectionText()
                        + "。请用其它函数或修正参数后继续，不要原样重复。";
                record(guard, v.fingerprint, fn, rejection);
                messages.add(msg("assistant", "调用函数 " + fn + "(" + shortArgs(args) + ")"));
                messages.add(toolMsg(fn, rejection));
                if (v.hard) {
                    status = "blocked";
                    blockedAt = "第 " + turn + " 步";
                    blockedReason = v.rejectionText();
                    break;
                }
                continue;
            }

            // ---------- 执行真实工具 ----------
            Map<String, Object> step = new LinkedHashMap<>();
            step.put("id", "f" + turn);
            step.put("index", 1);
            step.put("round", turn);
            step.put("type", v.tool);
            step.put("title", registry.label(v.tool));
            step.put("status", "pending");
            step.put("cwd", rootDir);
            for (Map.Entry<String, Object> e : v.args.entrySet()) step.put(e.getKey(), e.getValue());

            Map<String, Object> roundEvt = new LinkedHashMap<>();
            roundEvt.put("type", "round");
            roundEvt.put("index", turn);
            roundEvt.put("total", maxTurns);
            roundEvt.put("title", "函数调用 · " + registry.label(v.tool));
            roundEvt.put("steps", java.util.Collections.singletonList(step));
            roundEvt.put("estimatedMs", AgentToolRegistry.etaMs(v.tool));
            roundEvt.put("source", "function");
            emit.accept(roundEvt);

            final StringBuilder output = new StringBuilder();
            final boolean[] ok = {false};
            Map<String, Object> runRoot = new LinkedHashMap<>();
            runRoot.put("steps", java.util.Collections.singletonList(step));
            try {
                runner.run(mapper.valueToTree(runRoot), evt -> {
                    String t = str(evt.get("type"));
                    if ("step".equals(t) && "done".equals(str(evt.get("status")))) {
                        String o = str(evt.get("output"));
                        ok[0] = AgentLoopService.verifyOutput(v.tool, o);
                        output.append(o);
                        emitVerify(emit, currentTurn, registry.label(v.tool), ok[0], o);
                    } else if ("step".equals(t) && "error".equals(str(evt.get("status")))) {
                        output.append(str(evt.get("output")));
                        emitVerify(emit, currentTurn, registry.label(v.tool), false, str(evt.get("output")));
                    }
                    emit.accept(evt); // fallback / step_delta 原样透出
                });
            } catch (Exception e) {
                output.append("执行异常：").append(e.getMessage());
                emitVerify(emit, turn, registry.label(v.tool), false, e.getMessage());
            }

            String obs = clip(output.toString(), OBS_CHARS);
            observations.add("- [" + turn + "] " + fn + shortArgs(v.args) + " →\n" + clip(obs, 1500));
            if (ok[0]) {
                completed.add(registry.label(v.tool));
                recentFingerprints.add(v.fingerprint);
                if (recentFingerprints.size() > 6) recentFingerprints.remove(0);
            } else {
                failedTurns++;
            }
            record(guard, ok[0] ? "" : v.fingerprint, fn, obs);

            Map<String, Object> rd = new LinkedHashMap<>();
            rd.put("type", "round_done");
            rd.put("index", turn);
            rd.put("failed", ok[0] ? 0 : 1);
            rd.put("durationMs", 0);
            emit.accept(rd);

            // observation 回灌：模型看到的永远是真实结果，不是我们编的摘要
            messages.add(msg("assistant", "调用函数 " + fn + "(" + shortArgs(v.args) + ")"));
            messages.add(toolMsg(fn, obs + (!ok[0] ? "\n【验证未通过】请换函数或修正参数。" : "")));

            String trip = guard.tripped();
            if (trip != null) {
                status = "blocked";
                blockedAt = "第 " + turn + " 步";
                blockedReason = trip;
                emitIntent(emit, "L3 循环守卫", trip, "done", 3, "rule");
                break;
            }
        }

        // ---------- 收尾：结构化报告，不再"莫名其妙结束" ----------
        if (finalAnswer.isEmpty()) {
            if ("blocked".equals(status)) {
                finalAnswer = "【已停止】" + blockedAt + "：" + blockedReason
                        + "\n\n【已完成】" + (completed.isEmpty() ? "无" : String.join(" → ", completed))
                        + "\n\n【最后观测】\n" + clip(last(observations), 1800)
                        + "\n\n请按上面的原因修正输入后再试，或把问题说得更具体。";
            } else {
                finalAnswer = observations.isEmpty()
                        ? "没有可用的真实数据，无法回答。请检查项目目录与连接配置。"
                        : "根据工具读取的真实数据：\n\n" + clip(String.join("\n\n", observations), FINAL_CHARS);
            }
        }
        if (!nativeTools) {
            finalAnswer = "【注意】当前模型后端不支持原生函数调用，已用文本兜底。\n\n" + finalAnswer;
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("status", status);
        report.put("completed_steps", completed);
        report.put("blocked_at", blockedAt.isEmpty() ? null : blockedAt);
        report.put("reason", blockedReason.isEmpty() ? null : blockedReason);
        report.put("escalations_used", 0);
        report.put("total_turns", turns);
        report.put("failed_turns", failedTurns);

        // 前端 report 事件：blocked_at 用 {step,reason} 结构，界面直接显示"卡在哪、为什么"
        Map<String, Object> uiReport = new LinkedHashMap<>(report);
        if (!blockedAt.isEmpty()) {
            Map<String, Object> at = new LinkedHashMap<>();
            at.put("step", blockedAt);
            at.put("reason", blockedReason);
            uiReport.put("blocked_at", at);
        }
        Map<String, Object> repEvt = new LinkedHashMap<>(uiReport);
        repEvt.put("type", "report");
        emit.accept(repEvt);

        emitAnswer(emit, finalAnswer);
        done(emit, turns, started, "completed".equals(status) ? "done" : "failed", status, report);
        return HANDLED;
    }

    // ==================== 系统 API 函数执行 ====================

    /**
     * 执行一个 swag 自动生成的系统 API 函数：字段级校验 → 经系统内部接口回调真实 Controller →
     * observation 回灌。返回 0=正常继续，-1=硬违规终止。
     */
    private int runSystemApi(Consumer<Map<String, Object>> emit, int turn, String fn,
                             Map<String, Object> args, List<Map<String, Object>> messages,
                             AgentLoopGuard guard, List<String> completed,
                             List<String> observations, List<String> recent, int currentTurn) {
        AgentApiCatalog.Func def = apiCatalog.find(fn);
        String bad = apiCatalog.validate(fn, args);
        if (bad != null) {
            emitIntent(emit, "L2 校验拒绝", bad, "done", 2, "rule");
            Map<String, Object> ve = new LinkedHashMap<>();
            ve.put("type", "verify");
            ve.put("round", turn);
            ve.put("ok", false);
            ve.put("title", fn);
            ve.put("note", bad);
            emit.accept(ve);
            String rejection = "系统 API 函数 " + fn + " 校验未通过：" + bad
                    + "。请修正参数或改用其它函数，不要原样重复。";
            messages.add(msg("assistant", "调用函数 " + fn + shortArgs(args)));
            messages.add(toolMsg(fn, rejection));
            guard.record("", fn, clip(rejection, 400));
            return 0;
        }

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("id", "api" + turn);
        step.put("index", 1);
        step.put("round", turn);
        step.put("type", "api");
        step.put("title", def.method + " " + def.path + "（" + def.module + "）");
        step.put("status", "pending");
        step.put("detail", def.method + " " + def.path);
        Map<String, Object> rd = new LinkedHashMap<>();
        rd.put("type", "round");
        rd.put("index", turn);
        rd.put("total", cfgInt("agent.function.maxTurns", 10));
        rd.put("title", "系统接口 · " + def.summary);
        rd.put("steps", java.util.Collections.singletonList(step));
        rd.put("estimatedMs", 8000);
        rd.put("source", "system-api");
        emit.accept(rd);

        Map<String, Object> inv = apiCatalog.invoke(fn, args);
        boolean ok = Boolean.TRUE.equals(inv.get("success"));
        String output = str(inv.get("output"));
        emitVerify(emit, currentTurn, def.method + " " + def.path, ok, output);

        Map<String, Object> de = new LinkedHashMap<>();
        de.put("type", "step");
        de.put("id", "api" + turn);
        de.put("status", ok ? "done" : "error");
        de.put("title", def.method + " " + def.path);
        de.put("detail", def.path);
        de.put("output", clip(output, 2000));
        emit.accept(de);

        Map<String, Object> dd = new LinkedHashMap<>();
        dd.put("type", "round_done");
        dd.put("index", turn);
        dd.put("failed", ok ? 0 : 1);
        dd.put("durationMs", 0);
        emit.accept(dd);

        String obs = clip(output, OBS_CHARS);
        observations.add("- [" + turn + "] " + def.method + " " + def.path + " →\n" + clip(obs, 1500));
        if (ok) {
            completed.add(def.summary.isEmpty() ? def.method + " " + def.path : def.summary);
            recent.add(validator.fingerprint(fn, args));
            if (recent.size() > 6) recent.remove(0);
        }
        guard.record("", fn, clip(obs, 400));

        messages.add(msg("assistant", "调用函数 " + fn + shortArgs(args)));
        messages.add(toolMsg(fn, obs + (!ok ? "\n【调用失败】请修正参数或换函数。" : "")));
        return 0;
    }

    // ==================== 辅助 ====================

    /** system prompt 保持极短：真实 id 白名单直接给，避免模型为了拿 id 跨模块乱跳 */
    private String systemPrompt(Map<String, Object> ctx, String rootDir, boolean systemApiMode, String apiModule) {
        StringBuilder sb = new StringBuilder();
        if (systemApiMode) {
            sb.append("你是系统接口助手。tools 里的函数全部来自本系统真实 API（swag 自动生成），函数名带 method/path。\n");
            if (!apiModule.isEmpty()) sb.append("本次只允许调用模块【").append(apiModule).append("】的函数。\n");
            sb.append("规则：\n");
            sb.append("- 一次只调用一个函数，按任务需要把参数填全（path 变量/query/body）。\n");
            sb.append("- 拿到返回结果后判断：任务已完成就直接给最终答案；没完成就继续调用下一个函数。\n");
            sb.append("- 只用函数返回的真实结果回答，不要编造接口名、参数或数据。\n");
            sb.append("- 不需要调用接口时直接给最终答案，不要解释规划过程。\n");
            return sb.toString();
        }
        sb.append("你是系统操作助手。可用函数已由 tools 参数提供，只能调用清单里的函数。\n");
        sb.append("规则：\n");
        sb.append("- 一次只调用一个函数；拿到真实结果后决定继续调用还是直接回答。\n");
        sb.append("- 只依据函数返回的真实数据回答，不要编造接口名、表名、id 或结果。\n");
        sb.append("- 不需要工具时直接给最终答案；不要解释你的规划过程。\n");
        sb.append("- SQL 只能只读；SSH 连接不能用于数据库查询。\n");
        sb.append("真实上下文：项目根目录=").append(rootDir).append("\n");
        Object dbs = ctx.get("databases");
        if (dbs instanceof List) {
            for (Object o : (List<?>) dbs) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) o;
                sb.append("数据源 id=").append(m.get("id")).append("  ").append(m.get("name"))
                        .append("  db=").append(m.get("databaseName")).append("\n");
            }
        }
        Object ssh = ctx.get("ssh");
        if (ssh instanceof List) {
            for (Object o : (List<?>) ssh) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) o;
                sb.append("SSH id=").append(m.get("id")).append("  ").append(m.get("name")).append("\n");
            }
        }
        return sb.toString();
    }

    /** 规则先行圈定范围：只有明确命中模块名/描述时才缩小函数集，避免误裁剪 */
    private String guessFamily(String question, String root) {
        String q = question.toLowerCase(Locale.ROOT);
        AgentRouteSchema.Family best = null;
        int bestScore = 0;
        for (AgentRouteSchema.Family f : schema.families(root)) {
            int score = 0;
            String label = f.label.toLowerCase(Locale.ROOT);
            if (!label.isEmpty() && q.contains(label)) score += 6;
            for (String w : f.desc.toLowerCase(Locale.ROOT).split("[、，,/\\s]+")) {
                if (w.length() >= 2 && q.contains(w)) score += 1;
            }
            if (f.id.startsWith("api:") && (q.contains("接口") || q.contains("api"))) score += 2;
            if (AgentToolRegistry.M_PROJECT.equals(f.id) && has(q, "项目", "代码", "文件", "目录")) score += 3;
            if (AgentToolRegistry.M_DATA.equals(f.id) && has(q, "数据库", "库表", "sql", "表")) score += 3;
            if (AgentToolRegistry.M_REMOTE.equals(f.id) && has(q, "ssh", "远程")) score += 3;
            if (score > bestScore) { bestScore = score; best = f; }
        }
        return bestScore >= 3 && best != null ? best.id : "";
    }

    private static void record(AgentLoopGuard guard, String fp, String tool, String text) {
        guard.record(fp, tool, clip(text, 400));
    }

    private static Map<String, Object> msg(String role, String content) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("content", content);
        return m;
    }

    private static Map<String, Object> toolMsg(String name, String content) {
        Map<String, Object> m = msg("tool", content);
        m.put("tool_name", name);
        return m;
    }

    private void emitIntent(Consumer<Map<String, Object>> emit, String phase, String text,
                            String state, int layer, String by) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "intent");
        e.put("phase", phase);
        e.put("text", text);
        e.put("state", state);
        e.put("layer", layer);
        e.put("by", by);
        emit.accept(e);
    }

    private void emitProgress(Consumer<Map<String, Object>> emit, int round, String phase,
                              String state, int gathered) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", "progress");
        p.put("round", round);
        p.put("intent", "function");
        p.put("phase", phase);
        p.put("state", state);
        p.put("gathered", gathered);
        emit.accept(p);
    }

    private void emit(Consumer<Map<String, Object>> emit, String type, String key, String value) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", type);
        e.put(key, value);
        emit.accept(e);
    }

    private void emitVerify(Consumer<Map<String, Object>> emit, int turn, String title,
                            boolean ok, String output) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("type", "verify");
        v.put("round", turn);
        v.put("title", title);
        v.put("ok", ok);
        if (!ok) v.put("note", clip(str(output), 180));
        emit.accept(v);
    }

    private void emitAnswer(Consumer<Map<String, Object>> emit, String text) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "answer");
        e.put("text", text);
        emit.accept(e);
    }

    private void done(Consumer<Map<String, Object>> emit, int turns, long started,
                      String result, String status, Map<String, Object> report) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("type", "done");
        d.put("text", "");
        d.put("result", result);
        d.put("rounds", turns);
        d.put("durationMs", System.currentTimeMillis() - started);
        d.put("status", status);
        if (report != null) d.put("report", report);
        emit.accept(d);
    }

    private static String shortArgs(Map<String, Object> args) {
        if (args == null || args.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> e : args.entrySet()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(e.getKey()).append("=").append(clip(str(e.getValue()), 60));
        }
        return "(" + clip(sb.toString(), 240) + ")";
    }

    private static String last(List<String> list) {
        return list == null || list.isEmpty() ? "" : list.get(list.size() - 1);
    }

    private static boolean has(String text, String... keys) {
        for (String k : keys) if (text.contains(k)) return true;
        return false;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    private static String cfg(String key, String def) {
        try {
            String v = com.omni.framework.spring.config.ConfigLoader.getProperty(key, def);
            return v == null || v.trim().isEmpty() ? def : v.trim();
        } catch (Exception e) {
            return def;
        }
    }

    private static int cfgInt(String key, int def) {
        try { return Integer.parseInt(cfg(key, String.valueOf(def))); }
        catch (Exception e) { return def; }
    }

    private static long cfgLong(String key, long def) {
        try { return Long.parseLong(cfg(key, String.valueOf(def))); }
        catch (Exception e) { return def; }
    }

    private static double cfgDouble(String key, double def) {
        try { return Double.parseDouble(cfg(key, String.valueOf(def))); }
        catch (Exception e) { return def; }
    }
}
