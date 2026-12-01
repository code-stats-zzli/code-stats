package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.business.assistance.agent.service.AIChatService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.BiConsumer;


/**
 * Function-Calling Agent 核心服务。
 *
 * <p>统一的 function call 清单（工具注册表）+ Agent 核心循环：
 * <ol>
 *   <li>把「当前项目路径 workspace + 统一 function 清单」作为上下文注入 System Prompt；</li>
 *   <li>LLM 判断意图，输出严格 JSON：要么 {@code {"thought":"...","call":{"name":"...","arguments":{...}}}} 请求调用某个工具，要么 {@code {"thought":"...","final":"结论"}} 结束任务；</li>
 *   <li>服务端执行工具，把结果与是否成功回填（作为 tool 结果消息），继续下一轮；</li>
 *   <li>工具执行失败 / 返回错误 → 把错误回传 LLM，由它重新规划工具或重新提问；</li>
 *   <li>重复直到 LLM 输出 final 或达到最大轮数。</li>
 * </ol>
 * 兼容无原生 function calling 的网关：以文本 JSON 协议实现，与后端（ollama/deepseek/custom）无关。
 */
@Service
public class FunctionCallAgentService {

    private static final Logger log = LoggerFactory.getLogger(FunctionCallAgentService.class);

    @Autowired private AIChatService aiChatService;
    @Autowired private AgentMemoryService agentMemoryService;
    @Autowired private ConversationCompressor conversationCompressor;
    @Autowired private MemoryUpdater memoryUpdater;

    private final ObjectMapper mapper = new ObjectMapper();

    // ==================== 统一 function call 清单 ====================

    /** 工具注册中心：统一工具清单（defs）与统一执行入口（execute） */
    @Autowired
    private AgentToolRegistry agentToolRegistry;

    private String toolLabel(String name) {
        AgentTool t = agentToolRegistry.get(name);
        return t != null ? t.label() : name;
    }

    /** 统一 function call 清单（供 /functions 与 /tools 输出） */
    public List<Map<String, Object>> getFunctionDefs() {
        return agentToolRegistry.defs();
    }

    // ==================== 核心循环 ====================

    /** 总执行超时：5 分钟 */
    private static final long TOTAL_TIMEOUT_MS = 10 * 60 * 1000L;

    /** 默认模型：本机 Ollama 1.5B（可用 ai.model 配置或前端选择覆盖） */
    private static final String DEFAULT_MODEL = "deepseek-r1:1.5b";

    /**
     * 运行 Function-Calling Agent（阻塞直到结束，事件经回调推送）。
     *
     * <p>循环不设最大次数：while(true) 直到 LLM 输出 final 结束，或超过 5 分钟总超时。
     * 每一步 LLM 决策都走 {@link AIChatService#chatStream}（思极智研网关 chatStream 流式），
     * 思考过程实时转发（thinking 增量事件），正文增量在工具轮次内不发（每轮只关心 JSON）。
     * 工具执行失败 → 回传错误重问；解析失败 → 回传重问。</p>
     *
     * @param question      用户问题
     * @param workspace     当前项目工作目录（注入上下文）
     * @param allowWrite    是否允许写文件
     * @param backend       AI 后端（缺省 "ollama"，实际走 chatStream 网关）
     * @param model         模型名
     * @param history       对话历史（role/content，来自前端最近几条，提升上下文理解）
     * @param onSseEvent    事件回调 (type, ObjectNode)
     */
    public void run(String question, String workspace, boolean allowWrite,
                    String backend, String model, List<Map<String, String>> history,
                    BiConsumer<String, ObjectNode> onSseEvent) {
        if (question == null || question.trim().isEmpty()) {
            onSseEvent.accept("error", event("缺少问题描述"));
            return;
        }
        String root = (workspace == null || workspace.trim().isEmpty())
                ? System.getProperty("user.dir") : workspace.trim();
        long t0 = System.currentTimeMillis();

        List<Map<String, String>> messages = new ArrayList<>();
        // ---- 1) System Prompt：项目路径 + 统一 function call 清单作为上下文 ----
        messages.add(Map.of("role", "system", "content", buildSystemPrompt(root, allowWrite)));

        // ---- 1.5) 对话历史（user+assistant 配对）→ 交给 LLM 压缩成"历史任务精确摘要"。
        //      前端回传最近几轮的 user 提问 + assistant 结论；这里用 ConversationCompressor
        //      生成 ≤20000 字的精确总结（缓存到 IP 记忆，复用不重复调用），注入【历史任务·已完成】。
        //      历史与当前 user 地位不同：历史=已完成任务（仅上下文），当前=唯一执行对象。 ----
        if (history != null && !history.isEmpty()) {
            // 剔除与当前问题重复的最后一条 user（避免自问自答）
            String curQ = question == null ? "" : question.replaceAll("[\\r\\n]+", " ").trim();
            List<Map<String, String>> hist = new ArrayList<>();
            for (int i = 0; i < history.size(); i++) {
                Map<String, String> m = history.get(i);
                if (m == null || m.get("content") == null) continue;
                String c = m.get("content").trim();
                if (c.isEmpty()) continue;
                if (c.contains("现在开始新的对话") || c.contains("用户消息：")
                        || c.contains("可用工具清单") || c.contains("{/\"thought\"")) continue;
                // ★ 剔除已带标记的历史摘要/任务消息（避免把旧摘要+原始流原文反复塞回上下文）
                if (c.startsWith("【历史任务·已完成") || c.startsWith("【当前任务】")
                        || c.startsWith("【历史对话摘要】")) continue;
                if ("user".equals(m.get("role")) && curQ.equals(c)) continue;   // 跳过与当前重复的
                hist.add(Map.of("role", m.get("role"), "content", c));
            }
            String summary = conversationCompressor.compressToSummary(hist);
            if (summary != null && !summary.trim().isEmpty()) {
                messages.add(Map.of("role", "user",
                        "content", "【历史任务·已完成，仅供参考】以下是之前任务的精确摘要，仅作背景上下文，请勿重新执行：\n" + summary));
            }
        }

        // ---- 1.6) ★ 当前用户问题必须作为最新 user 消息（唯一执行对象，尽量醒目） ----
        messages.add(Map.of("role", "user", "content",
                "【当前任务】" + question.replaceAll("[\\r\\n]+", " ").trim()));

        // ---- LLM 网关配置：默认 chatStream 网关 URL + key，模型用前端选择或默认 ----
        final String useBackend = (backend == null || backend.isEmpty()) ? "ollama" : backend;
        final String useModel = (model == null || model.trim().isEmpty())
                ? ConfigLoader.getProperty("ai.model", DEFAULT_MODEL) : model.trim();
        final String gwUrl = ConfigLoader.getProperty("custom.api.url", null);
        final String gwKey = ConfigLoader.getProperty("custom.api.key", null);

        onSseEvent.accept("status", event("正在理解意图并规划工具调用…"));

        String finalAnswer = null;
        int round = 0;
        int parseFailStreak = 0;
        while (true) {
            round++;
            // ---- 总超时：5 分钟 ----
            if (System.currentTimeMillis() - t0 > TOTAL_TIMEOUT_MS) {
                finalAnswer = "任务执行超过 5 分钟，已自动停止。当前工作目录：" + root;
                onSseEvent.accept("error", event("超过 5 分钟总超时，循环已终止"));
                break;
            }

            final int curRound = round;
            onSseEvent.accept("round_start", event("第 " + round + " 轮开始").put("index", round));
            onSseEvent.accept("status", event("第 " + round + " 轮思考…"));

            // ---- 2) LLM 决策（流式 chatStream）----
            // 注意：DeepSeek-V4 会把完整 JSON 决策都放在 reasoning 流，content 可能为空。
            // 因此 reasoning 增量既实时转发给前端，也累积进 replyBuf（供决策解析）。
            final StringBuilder replyBuf = new StringBuilder();
            try {
                String curTask = "【当前任务】" + (question == null ? "" : question.replaceAll("[\\r\\n]+", " ").trim());
                logCtx(round, curTask, messages);
                aiChatService.chatStream("agent", curTask, messages, useBackend, useModel, 0.2,
                        gwUrl, gwKey,
                        // onReasoning：思考增量 → 前端实时显示 + 累积为决策文本
                        reasonChunk -> {
                            if (reasonChunk != null) {
                                onSseEvent.accept("thinking_delta", event(reasonChunk)
                                        .put("round", curRound));
                                replyBuf.append(reasonChunk);
                            }
                        },
                        // onContent：正文增量 → 也累积（部分模型走 content 输出 JSON）
                        contentChunk -> {
                            if (contentChunk != null) replyBuf.append(contentChunk);
                        });
            } catch (Exception e) {
                log.error("function-call LLM round {} failed", round, e);
                onSseEvent.accept("error", event("调用 AI 服务失败: " + e.getMessage()));
                return;
            }

            String reply = replyBuf.toString().trim();
            if (reply.isEmpty()) {
                // 可能是 401 / 网关错误（chatStream 静默吞掉）或真正空回复
                if (System.currentTimeMillis() - t0 > TOTAL_TIMEOUT_MS) {
                    finalAnswer = "超过 5 分钟总超时";
                    break;
                }
                onSseEvent.accept("error", event("模型未返回任何内容，请检查 AI 网关配置（token 是否过期）"));
                return;
            }

            // ---- 3) 解析 LLM 输出：{call:...} 或 {final:...} ----
            ObjectNode decision = parseDecision(reply);
            if (decision == null) {
                // 网关错误 JSON（401 等）→ 立即终止
                if (isGatewayError(reply)) {
                    onSseEvent.accept("error", event("AI 服务鉴权失败（登录过期）。请更新应用配置中的 AI token 后重试。响应: "
                            + truncate(reply, 160)));
                    return;
                }
                // ★ 模型输出非 JSON：若内容是"自然语言结论"（Markdown 长文或明显是最终回答），直接结束，
                //   不再反复重问导致死循环（模型倾向把结论写成普通文本而非 {final}）。
                String trimmedReply = reply.trim();
                if (trimmedReply.length() > 40 && !trimmedReply.contains("\"call\"")
                        && !trimmedReply.contains("{\"thought\"") && !trimmedReply.contains("\"final\"")) {
                    finalAnswer = trimmedReply;
                    break;
                }
                // 否则回传重问（限制连续失败次数）
                parseFailStreak++;
                if (parseFailStreak >= 3) {
                    onSseEvent.accept("error", event("模型多次未按 JSON 格式输出，已停止。最后输出片段: "
                            + truncate(reply, 200)));
                    return;
                }
                String lastError = "无法解析模型输出为合法 JSON，请严格按 {thought, call} 或 {thought, final} 格式输出，不要输出其他内容。原文: "
                        + truncate(reply, 300);
                messages.add(Map.of("role", "user", "content",
                        "你的上一次输出无法解析，请修正。错误：" + lastError));
                onSseEvent.accept("tool_result", event("")
                        .put("name", "解析")
                        .put("success", false)
                        .put("output", "模型输出无法解析，正重新询问…（" + truncate(reply, 120) + "）"));
                continue;
            }
            parseFailStreak = 0;

            String thought = decision.has("thought") ? decision.get("thought").asText("") : "";
            if (thought != null && !thought.isEmpty()) {
                onSseEvent.accept("thinking", event(thought).put("round", round));
            }

            // ---- 4a) 追问澄清：模型对意图不确定 → 反问用户，别再瞎猜 ----
            if (decision.has("ask") && decision.get("ask") != null
                    && !decision.get("ask").asText("").isEmpty()) {
                String ask = decision.get("ask").asText("");
                onSseEvent.accept("ask", event(ask)
                        .put("text", ask)
                        .put("round", round));
                finalAnswer = "需要向你确认：**" + ask + "**\n\n请补充信息后重新提问，我将继续执行。";
                onSseEvent.accept("answer", event(finalAnswer).put("text", finalAnswer));
                onSseEvent.accept("done", event("需要澄清")
                        .put("text", finalAnswer)
                        .put("durationMs", System.currentTimeMillis() - t0)
                        .put("rounds", round));
                return;
            }

            // ---- 4b) 任务结束 ----
            if (decision.has("final")) {
                finalAnswer = decision.get("final").asText("");
                if (finalAnswer == null || finalAnswer.isEmpty()) finalAnswer = truncate(thought, 2000);
                break;
            }

            // ---- 4c) 工具调用 ----
            JsonNode call = decision.get("call");
            if (call == null || !call.isObject() || !call.has("name")) {
                String lastError = "输出中缺少 call.name，请重新按 {thought, call:{name, arguments}} 输出";
                messages.add(Map.of("role", "user", "content", "请修正输出格式：" + lastError));
                onSseEvent.accept("tool_result", event("")
                        .put("name", "解析")
                        .put("success", false)
                        .put("output", "缺少 call.name，正重新询问…"));
                continue;
            }
            String fnName = call.get("name").asText("");
            Map<String, Object> args = argumentsToMap(call.get("arguments"));

            onSseEvent.accept("tool_call", event(thought)
                    .put("round", round)
                    .put("name", fnName)
                    .put("label", toolLabel(fnName))
                    .put("arguments", String.valueOf(mapper.valueToTree(args != null ? args : Map.of()))));

            // ---- 5) 执行工具 ----
            long fnT0 = System.currentTimeMillis();
            ToolResult tr = executeTool(fnName, args, root, allowWrite);
            tr.durationMs = System.currentTimeMillis() - fnT0;

            ObjectNode toolEvt = event(thought)
                    .put("round", round)
                    .put("name", fnName)
                    .put("label", toolLabel(fnName))
                    .put("success", tr.success)
                    .put("durationMs", tr.durationMs)
                    .put("output", truncate(tr.output, 3000));
            if (tr.error != null) toolEvt.put("error", truncate(tr.error, 500));
            onSseEvent.accept("tool_result", toolEvt);

            // ---- 6) 回填结果（tool 角色），继续循环 ----
            // 大输出（如 project_structure 20万）回填前截断到 30000，避免撑爆上下文；
            // 前端 tool_result 展示另行裁剪 3000（UI 不卡）。结构总览 3 万字足够模型全局理解。
            String backfill = truncate(tr.output == null ? "" : tr.output, 30000);
            String toolResultText;
            if (tr.success) {
                toolResultText = "工具 " + fnName + " 执行成功。\n"
                        + (backfill != null && !backfill.isEmpty() ? "输出：\n" + backfill + "\n" : "")
                        + "若结果已满足任务，请输出 {thought,final:结论}；否则继续调用下一个工具或修正参数。";
            } else {
                toolResultText = "工具 " + fnName + " 执行失败。\n"
                        + (tr.error != null && !tr.error.isEmpty() ? "错误：\n" + tr.error + "\n" : "")
                        + (backfill != null && !backfill.isEmpty() ? "输出：\n" + backfill + "\n" : "")
                        + "请按顺序处理：① 检查错误，修正参数后重试；"
                        + "② 若因缺少信息（数据源id/接口id/服务器id/文件路径等），先调用相应查询工具获取（db_datasets/api_search/ssh_list/search_code）；"
                        + "③ 确实查不到或无法继续时，输出 {\\\"ask\\\":\\\"需要用户提供哪些信息或失败原因\\\"} 告诉用户，不要编造、不要硬试无关工具。";
            }
            messages.add(Map.of("role", "user", "content", toolResultText));
            compactMessages(messages);

            // ---- 7) 单轮完成 ----
            onSseEvent.accept("round_done", event("第 " + round + " 轮")
                    .put("index", round)
                    .put("name", fnName)
                    .put("success", tr.success)
                    .put("durationMs", tr.durationMs));
        }

        if (finalAnswer == null) {
            finalAnswer = "任务未收敛，已自动停止。当前工作目录：" + root;
        }

        long totalMs = System.currentTimeMillis() - t0;
        onSseEvent.accept("answer", event(finalAnswer).put("text", finalAnswer));
        onSseEvent.accept("done", event("任务完成")
                .put("text", finalAnswer)
                .put("durationMs", totalMs)
                .put("rounds", round));

        // ---- 8) 收尾：更新记忆（短期会话 JSON 摘要 + 长期作者画像），后台线程不阻塞响应 ----
        try {
            final String fQuestion = question;
            final String fAnswer = finalAnswer;
            final List<Map<String, String>> fMessages =
                    new ArrayList<>(messages);
            Thread t = new Thread(() -> {
                try {
                    if (memoryUpdater != null) memoryUpdater.updateAfterTurn(fQuestion, fAnswer, fMessages);
                } catch (Exception ignored) {}
            });
            t.setDaemon(true);
            t.start();
        } catch (Exception ignored) {}
    }

    /** 识别网关错误 JSON：{code:401, message, success:false} 等 */
    private boolean isGatewayError(String reply) {
        if (reply == null) return false;
        String s = reply.trim();
        if (!s.startsWith("{")) return false;
        try {
            JsonNode n = mapper.readTree(s);
            if (!n.isObject()) return false;
            if (n.has("success") && n.path("success").asBoolean(false) == false
                    && n.has("code") && n.path("code").asInt() != 200) {
                return true;
            }
            if (n.has("message") && n.path("message").asText("").contains("登录") && n.has("code")) {
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    /** System Prompt：宪法 + 记忆 + 意图识别优先 + 详细工具描述 + 决策顺序 */
    private String buildSystemPrompt(String root, boolean allowWrite) {
        StringBuilder sb = new StringBuilder();

        // ---- 宪法：从 resources/agent/constitution.md 固定读取 ----
        appendConstitution(sb);

        // ---- 长期记忆注入（按 IP 持久化：作者画像 + 事实 + 会话摘要 + 当日摘要）----
        appendMemorySection(sb);

        sb.append("工作目录（文件系统根）：").append(root).append("；允许写文件：").append(allowWrite ? "是" : "否").append("\n\n");

        sb.append("【第一步：识别意图】（最重要，先做这一步，不要急着调任何工具）\n");
        sb.append("先弄清用户到底想做什么：是\"查什么信息/数据\"、\"执行什么操作/任务\"、\"分析/理解什么\"、还是\"生成/修改什么\"。\n");
        sb.append("只执行带【当前任务】前缀的最后一条 user 消息；带【历史任务·已完成，仅供参考】前缀的是已完成的旧任务，只当背景，绝不重新执行。\n");
        sb.append("用户的问题没有说数据库就不要碰数据库；没有说文件/项目就不用看代码目录。每一步先想清楚，再选工具。\n\n");

        sb.append("【可用工具】（名称 — 适用场景： 参数说明，与技能清单同源）\n");
        sb.append(buildToolListPrompt());

        sb.append("【如何选工具】（决策顺序，从上到下）\n");
        sb.append("0. **理解项目/目录结构 → 永远先调 project_structure**（一次返回整棵裁剪目录树，最多 20 万字），拿到全貌后再定向 read_file 精读；**禁止**用 list_directory 逐层展开代替 project_structure（那会浪费十几轮）。list_directory 仅用于 project_structure 已返回、你需要看某个具体子目录的下一层时。\n");
        sb.append("1. 意图与工具一一对应就直接用：查接口→api_search/api_call；查数据→db_datasets→db_query；看代码→read_file/fuzzy_find/grep_search；执行命令→exec_command；远程→ssh_*。\n");
        sb.append("2. 如果缺少信息（不知道数据源id/接口id/服务器id/文件路径），**先尝试用对应工具查出来**：查数据源→db_datasets；查接口→api_search（用相关关键词）；查服务器→ssh_list；找文件→fuzzy_find/grep_search/search_code。能查就先查，不要反问。\n");
        sb.append("3. **组合用工具、走最短路径**：能一步到位的不要分多步。例如：查库→db_datasets(不指定则默认源)→db_query 直接查；看某表结构→db_columns(表名) 直接出，不必先 db_tables 再 dc；查数据源是否存在→db_datasets 已有就用其 id，不重新登记。\n");
        sb.append("4. **连接服务前先测可用性**：要连数据库/SSH/HTTP 等远程服务时，**先用 tcp_probe 探测 host:port**（10s 超时）确认可达，再调用 db_test_connect / db_query / ssh_exec / web_fetch 等；探测不可达时直接向用户说明网络问题，不要盲目连接挂起。\n");
        sb.append("5. **复用历史结果，不要重复劳动**：历史摘要/记忆里已有数据源、服务器、接口、文件的 id 或路径，直接复用；同一次任务里前面工具已查到的 id/表名/结论，后续步骤直接用，不重复查。\n");
        sb.append("6. 确实没有工具能获取，或工具全部失败，再告诉用户：需要他提供什么（明确信息项），或解释失败原因。\n");
        sb.append("7. 不要为了\"做点什么\"而调用不相关的工具（如：和数据库无关的问题绝不调 db_*；和项目文件无关的问题绝不调 read_file/list_directory）。\n\n");

        sb.append("【输出】只输出严格 JSON，两种格式：\n");
        sb.append("需要工具：{\"thought\":\"思考\",\"call\":{\"name\":\"工具名\",\"arguments\":{参数}}}\n");
        sb.append("完成/回答：{\"thought\":\"总结\",\"final\":\"Markdown 最终回答\"} 结束\n");
        sb.append("意图不清需确认：{\"ask\":\"向用户澄清的问题\"}（只在工具无法获取信息时用）\n\n");

        sb.append("【执行原则】\n");
        sb.append("- 每个工具调用前先想清楚：它是否与当前任务直接相关。\n");
        sb.append("- 工具失败：看错误信息，先尝试修正参数重试或换一个更合适的工具；多次失败才询问用户。\n");
        sb.append("- 若工具结果已能完成任务，就输出 final 收尾，不要无意义地继续调用。\n");
        sb.append("- 最终回答用中文 Markdown，给出结论、关键数据、必要代码/命令。\n");
        sb.append("- 只处理用户**最近一条消息**的意图；与当前无关的旧对话只参考【历史对话摘要】，不要被旧任务带偏。\n");
        sb.append("- 对话很长时，你的记忆里会周期性保存【历史对话摘要】；请基于它保持上下文，而不是依赖堆叠的旧消息。");
        return sb.toString();
    }

    /** 把当前 IP 的长期记忆（画像 + facts + summary + 当日摘要）注入 System Prompt 开头 */
    private void appendMemorySection(StringBuilder sb) {
        try {
            if (agentMemoryService == null) return;
            // 1) 作者画像（跨会话长期）
            String profile = agentMemoryService.profileToPrompt("");
            if (profile != null && !profile.trim().isEmpty()) {
                sb.append("【用户画像】（作者背景/习惯/偏好，长期记忆，帮助理解这位用户）\n");
                sb.append(profile).append("\n");
            }
            // 2) 事实
            String facts = agentMemoryService.factsToPrompt("");
            if (facts != null && !facts.trim().isEmpty()) {
                sb.append("【用户长期记忆】（跨会话保留的事实与偏好，识别意图时优先参考，但不影响当前任务判断）\n");
                sb.append(facts).append("\n");
            }
            // 3) 历史摘要
            String summary = agentMemoryService.summariesToPrompt("");
            if (summary != null && !summary.trim().isEmpty()) {
                sb.append("【历史对话摘要】（更早的对话已被压缩为摘要，仅供参考，不要把它当成当前任务）\n");
                sb.append(summary).append("\n");
            }
            // 4) 当日会话摘要（短期记忆）
            String daily = agentMemoryService.dailySummariesToPrompt("");
            if (daily != null && !daily.trim().isEmpty()) {
                sb.append("【今日会话摘要】（今天早些时候的任务记录，参考但别当当前任务）\n");
                sb.append(daily).append("\n");
            }
            // 5) 历史任务一句话摘要索引（带 id，需要详情时用 history_detail 工具按 id 取完整记录）
            String hi = agentMemoryService.historyIndexToPrompt("");
            if (hi != null && !hi.trim().isEmpty()) {
                sb.append("【历史任务索引】（每行=一次已完成的对话的一句话摘要，[id] 是它的编号）\n");
                sb.append(hi);
                sb.append("需要引用某次历史任务的完整细节时，调用 history_detail 工具传对应 id，不要凭空猜测内容。\n\n");
            }
        } catch (Exception ignored) {
            // 记忆不可用不影响主流程
        }
    }

    /** 工具组（group）→ 类名与说明 */
    private static final Map<String, String> GROUP_NAMES = new LinkedHashMap<>();
    static {
        GROUP_NAMES.put("fs", "文件系统");
        GROUP_NAMES.put("cmd", "命令执行");
        GROUP_NAMES.put("net", "网络与API");
        GROUP_NAMES.put("ssh", "远程SSH");
        GROUP_NAMES.put("db", "数据库");
        GROUP_NAMES.put("sys", "系统信息");
        GROUP_NAMES.put("mem", "记忆");
    }

    /** 从已加载的 functionDefs（skills 外置）按分组生成"可用工具"列表段 */
    private String buildToolListPrompt() {
        StringBuilder sb = new StringBuilder();
        // 按 group 顺序分组渲染
        Map<String, List<Map<String, Object>>> byGroup = new LinkedHashMap<>();
        for (Map<String, Object> d : agentToolRegistry.defs()) {
            String g = d.get("group") != null ? String.valueOf(d.get("group")) : "other";
            byGroup.computeIfAbsent(g, k -> new ArrayList<>()).add(d);
        }
        for (Map.Entry<String, List<Map<String, Object>>> e : byGroup.entrySet()) {
            String gname = GROUP_NAMES.getOrDefault(e.getKey(), "其他");
            sb.append("【").append(gname).append("】(group=").append(e.getKey()).append(")：\n");
            for (Map<String, Object> d : e.getValue()) {
                String name = String.valueOf(d.get("name"));
                String desc = d.get("description") != null ? String.valueOf(d.get("description")) : "";
                String label = d.get("label") != null ? String.valueOf(d.get("label")) : name;
                Object paramsObj = d.get("parameters");
                String params = "";
                if (paramsObj instanceof Map) {
                    Object props = ((Map<?, ?>) paramsObj).get("properties");
                    if (props instanceof Map) {
                        @SuppressWarnings({"unchecked", "rawtypes"})
                        java.util.Set<String> keys = (java.util.Set) ((Map<?, ?>) props).keySet();
                        if (!keys.isEmpty()) params = ": " + String.join(", ", keys);
                    }
                }
                String shortDesc = desc.length() > 150 ? desc.substring(0, 150) + "…" : desc;
                sb.append("- ").append(name).append(" (").append(label).append(")");
                if (!shortDesc.isEmpty()) sb.append(" ").append(shortDesc);
                if (!params.isEmpty()) sb.append(params);
                sb.append("\n");
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    /** 从 resources/agent/constitution.md 读取宪法注入 System Prompt */
    private void appendConstitution(StringBuilder sb) {
        try {
            Path p = Paths.get(
                    System.getProperty("user.dir"), "resources", "agent", "constitution.md");
            if (java.nio.file.Files.exists(p)) {
                String text = new String(java.nio.file.Files.readAllBytes(p),
                        StandardCharsets.UTF_8);
                sb.append(text).append("\n\n");
            }
        } catch (Exception ignored) {}
        // 兜底：文件缺失时给最小化角色定义
        if (sb.length() == 0 || !sb.toString().contains("宪法")) {
            sb.insert(0, "你是一个通用软件助手 Agent，能理解用户意图、规划步骤、调用工具完成真实任务。\n\n");
        }
    }

    // ==================== 决策解析 ====================

    /** 从模型回复文本中抽出 JSON 决策（容忍思考前缀、```json 包覆与杂讯） */
    private ObjectNode parseDecision(String text) {
        if (text == null) return null;
        String s = text.trim();
        // 剥代码围栏
        if (s.startsWith("```")) {
            int first = s.indexOf('\n');
            if (first > 0) s = s.substring(first + 1);
            int last = s.lastIndexOf("```");
            if (last > 0) s = s.substring(0, last);
            s = s.trim();
        }
        // 优先：以 {"thought" 或 {"call" 开头的决策 JSON（模型可能把 JSON 放在思考末尾）
        // 逐个候选起始词扫描，兼顾 JSON 前后有思考文字的情况
        String[] anchors = { "\"final\"", "\"call\"", "\"thought\"" };
        for (String anchor : anchors) {
            int need = s.indexOf(anchor);
            while (need >= 0) {
                int start = s.lastIndexOf('{', need);
                if (start >= 0) {
                    int end = findJsonEnd(s, start);
                    if (end > start) {
                        try {
                            JsonNode node = mapper.readTree(s.substring(start, end + 1));
                            if (node.isObject()) return (ObjectNode) node;
                        } catch (Exception ignored) {}
                    }
                }
                need = s.indexOf(anchor, need + 1);
            }
        }
        // 回退：第一个 { 到最后一个 }
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        String sub = s.substring(start, end + 1);
        try {
            JsonNode node = mapper.readTree(sub);
            if (node.isObject()) return (ObjectNode) node;
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 从 start（指向 `{`）向后找到配对的 `}` 位置 */
    private int findJsonEnd(String s, int start) {
        int depth = 0;
        boolean inStr = false;
        char quote = 0;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (c == '\\') { i++; continue; }
                if (c == quote) inStr = false;
                continue;
            }
            if (c == '"' || c == '\'') { inStr = true; quote = c; continue; }
            if (c == '{' || c == '[') depth++;
            else if (c == '}' || c == ']') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private Map<String, Object> argumentsToMap(JsonNode args) {
        if (args == null || args.isNull() || !args.isObject()) return new HashMap<>();
        Map<String, Object> m = new HashMap<>();
        args.fields().forEachRemaining(e -> m.put(e.getKey(), jsonToJava(e.getValue())));
        return m;
    }

    private Object jsonToJava(JsonNode n) {
        if (n == null || n.isNull()) return null;
        if (n.isTextual()) return n.asText();
        if (n.isBoolean()) return n.asBoolean();
        if (n.isNumber()) return n.isIntegralNumber() ? n.asLong() : n.asDouble();
        if (n.isArray()) {
            List<Object> l = new ArrayList<>();
            n.forEach(x -> l.add(jsonToJava(x)));
            return l;
        }
        return n.toString();
    }

    // ==================== 工具执行 ====================

    /** 上下文压缩：保留 system + 最近 MAX 条，每条截断，避免窗口膨胀/旧结果干扰 */
    private void compactMessages(List<Map<String, String>> messages) {
        if (messages == null || messages.isEmpty()) return;
        final int MAX_TAIL = 12;
        final int MAX_CHARS = 30000;
        Map<String, String> sys = null;
        for (Map<String, String> m : messages) {
            if (m != null && "system".equals(m.get("role"))) { sys = m; break; }
        }
        List<Map<String, String>> tail = new ArrayList<>();
        int start = Math.max(0, messages.size() - MAX_TAIL);
        for (int i = start; i < messages.size(); i++) {
            Map<String, String> m = messages.get(i);
            if (m == null) continue;
            if ("system".equals(m.get("role"))) continue;
            String c = m.get("content");
            if (c != null && c.length() > MAX_CHARS) {
                tail.add(Map.of("role", m.get("role"), "content", truncate(c, MAX_CHARS)));
            } else {
                tail.add(m);
            }
        }
        messages.clear();
        if (sys != null) messages.add(sys);
        messages.addAll(tail);
    }

    public static class ToolResult {
        public boolean success = false;
        public String output = "";
        public String error;
        public long durationMs;
    }

    /** 统一工具执行入口：委托给 AgentToolRegistry（新工具注册制） */
    private ToolResult executeTool(String name, Map<String, Object> args, String root, boolean allowWrite) {
        AgentToolResult ar = agentToolRegistry.execute(name, args, new ToolContext(root, allowWrite));
        ToolResult tr = new ToolResult();
        tr.success = ar.success;
        tr.output = ar.output == null ? "" : ar.output;
        tr.error = ar.error;
        return tr;
    }

    private ToolResult fail(ToolResult r, String msg) {
        r.success = false;
        r.error = msg;
        return r;
    }

    // ==================== 工具方法 ====================

    private static String str(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        return v == null ? null : String.valueOf(v);
    }

    /** path 解析：相对路径基于 root；absolute=true 时缺省返回 root */
    private Path resolve(String root, String path, boolean absolute) {
        if (path == null || path.isEmpty()) {
            return absolute ? Paths.get(root) : null;
        }
        Path p = Paths.get(path);
        return p.isAbsolute() ? p.normalize() : Paths.get(root, path).normalize();
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "\n…（已截断）" : s;
    }

    private ObjectNode event(String msg) {
        ObjectNode n = mapper.createObjectNode();
        if (msg != null) {
            n.put("msg", msg);
            // 兼容前端多种字段读取（text / msg）
            n.put("text", msg);
        }
        return n;
    }

    /** 打印每次 LLM 调用的完整上下文（排障用）：轮次 + 每条消息 role/长度/内容 */
    private void logCtx(int round, String curTask, List<Map<String, String>> msgs) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("\n===== [Agent] 第 ").append(round)
                    .append(" 轮 LLM 上下文（").append(msgs == null ? 0 : msgs.size()).append(" 条）=====");
            if (curTask != null) {
                sb.append("\n-- 当前任务: ").append(truncate(curTask, 300));
            }
            if (msgs != null) {
                int idx = 0;
                for (Map<String, String> m : msgs) {
                    idx++;
                    if (m == null) { sb.append("\n[").append(idx).append("] <null>"); continue; }
                    String role = m.get("role");
                    String c = m.get("content");
                    if (c == null) c = "";
                    String head = c.length() > 200 ? c.substring(0, 200) + "…（后略 " + (c.length() - 200) + " 字）" : c;
                    sb.append("\n[").append(idx).append("] ").append(role)
                            .append(" (").append(c.length()).append("字): ").append(head);
                }
            }
            sb.append("\n===== [Agent] 上下文打印结束 =====");
            log.info(sb.toString());
        } catch (Exception ignored) {}
    }
}
