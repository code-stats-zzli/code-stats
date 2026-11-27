package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.business.assistance.agent.service.AIChatService;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * 工作台 Agent 编排服务。
 *
 * <p>核心流程：意图识别（追问 / 规划）→ 逐步执行 → 汇总结论。
 * 每一步都会通过事件回调把「计划」「执行中」「命令输出」「耗时」推给前端，支持 UI 实时进度。</p>
 *
 * <p>执行能力复用现有后端接口服务：本地命令（ExecService）、SSH（SshCommandRunner）、
 * 数据库、文件读写等。本服务不直接操作这些领域，而是通过注入的服务组合编排。</p>
 */
@Service
public class AgentService {

    private static final Logger log = LoggerFactory.getLogger(AgentService.class);

    @Autowired private AIChatService aiChatService;
    @Autowired private com.omni.business.assistance.sys.service.SshConnectionService sshConnService;
    @Autowired private com.omni.business.assistance.workbench.common.WbStore wbStore;

    private final ObjectMapper mapper = new ObjectMapper();
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "workbench-agent-worker");
        t.setDaemon(true);
        return t;
    });

    // ==================== 公共编排 ====================

    /**
     * 运行一个 agent 任务（阻塞直到完成，事件通过回调下发）。
     *
     * @param root        请求体（sessionId / question / agent / workspace / messages…）
     * @param onSseEvent  事件回调，(type, ObjectNode) → 写到 SSE
     */
    public void run(JsonNode root, BiConsumer<String, ObjectNode> onSseEvent) {
        ObjectNode ev = null;
        try {
            String question = text(root, "question");
            if (question == null || question.trim().isEmpty()) {
                onSseEvent.accept("error", event("缺少问题描述"));
                return;
            }
            String workspace = text(root, "workspace");   // 当前项目工作目录（AI 工作空间）
            long t0 = System.currentTimeMillis();
            String backend = text(root, "backend");
            String model = text(root, "model");
            CustomLLM llm = new CustomLLM(backend, model);

            // 1) 意图识别 + 规划：让 LLM 输出结构化任务计划
            onSseEvent.accept("phase", event("正在理解意图并规划任务…"));

            plan(llm, question, workspace, onSseEvent).forEach(step -> onSseEvent.accept("plan", step.toJson(mapper)));

            // 2) 逐个执行步骤
            onSseEvent.accept("phase", event("开始执行计划"));
            int stepNo = 0;
            for (PlanStep step : new ArrayList<>(lastPlan)) {
                stepNo++;
                ObjectNode s = step.toJson(mapper);
                s.put("stepNo", stepNo);
                s.put("total", lastPlan.size());
                s.put("status", "running");
                onSseEvent.accept("step", s);
                try {
                    ObjectNode result = executeStep(step, workspace, llm, onSseEvent);
                    ObjectNode s2 = step.toJson(mapper);
                    s2.put("stepNo", stepNo);
                    s2.put("total", lastPlan.size());
                    s2.put("status", result.path("success").asBoolean() ? "done" : "error");
                    s2.put("output", truncate(result.path("output").asText(), 2000));
                    s2.put("durationMs", result.path("durationMs").asLong(0));
                    if (result.has("error")) s2.put("error", truncate(result.path("error").asText(), 500));
                    onSseEvent.accept("step", s2);
                    if (!result.path("success").asBoolean()) break;   // 步骤失败停止
                } catch (Exception e) {
                    ObjectNode s2 = step.toJson(mapper);
                    s2.put("stepNo", stepNo);
                    s2.put("total", lastPlan.size());
                    s2.put("status", "error");
                    s2.put("error", truncate(e.getMessage(), 500));
                    onSseEvent.accept("step", s2);
                    break;
                }
            }

            // 3) 结论汇总（流式输出 markdown 消息）
            onSseEvent.accept("phase", event("正在生成结论…"));
            StringBuilder conclusionBuf = new StringBuilder();
            try {
                summarize(llm, question, lastPlan, (type, payload) -> {
                    if ("reasoning".equals(type)) {
                        ObjectNode r = payload.deepCopy();
                        r.put("type", "conclusion_reasoning");
                        onSseEvent.accept("conclusion_reasoning", r);
                    } else if ("content".equals(type)) {
                        String chunk = payload.path("chunk").asText("");
                        conclusionBuf.append(chunk);
                        ObjectNode c = event(chunk);
                        onSseEvent.accept("conclusion_delta", c);
                    }
                });
            } catch (Exception e) {
                conclusionBuf.setLength(0);
                conclusionBuf.append("已执行上述步骤（执行过程含错误）。\n\n> ").append(e.getMessage());
                ObjectNode c = event(conclusionBuf.toString());
                onSseEvent.accept("conclusion_delta", c);
            }
            String conclusion = conclusionBuf.toString();

            long totalMs = System.currentTimeMillis() - t0;
            ObjectNode done = event("任务完成");
            done.put("conclusion", conclusion);
            done.put("totalMs", totalMs);
            done.put("planSize", lastPlan.size());
            onSseEvent.accept("done", done);
        } catch (Exception e) {
            log.error("agent run failed", e);
            ev = event("任务执行异常: " + e.getMessage());
            onSseEvent.accept("error", ev);
        }
    }

    /** 内部 LLM 封装：直接复用既有 ChatBackend 流式能力（无需 function calling 的约束，用提示词解析计划） */
    private class CustomLLM {
        final String backend, model;
        CustomLLM(String backend, String model) {
            this.backend = backend;
            this.model = model;
        }
        /** 调用非流式 chat；失败抛异常 */
        String chat(String system, List<Map<String, String>> history, String user) throws Exception {
            List<Map<String, String>> messages = new ArrayList<>();
            if (system != null && !system.isEmpty()) {
                Map<String, String> m = new LinkedHashMap<>();
                m.put("role", "system"); m.put("content", system);
                messages.add(m);
            }
            if (history != null) messages.addAll(history);
            if (user != null && !user.isEmpty()) {
                Map<String, String> m = new LinkedHashMap<>();
                m.put("role", "user"); m.put("content", user);
                messages.add(m);
            }
            String reply = aiChatService.chat("agent", user, messages, backend, model, 0.3,
                    ConfigLoader.getProperty("custom.api.url", null),
                    ConfigLoader.getProperty("custom.api.key", null));
            if (reply == null) throw new IllegalStateException("LLM 返回为空");
            return reply;
        }

        /** 流式调用；onReasoning/onContent 回调增量文本 */
        void chatStream(List<Map<String, String>> messages, String user,
                        BiConsumer<String, ObjectNode> onChunk) throws Exception {
            List<Map<String, String>> msgs = new ArrayList<>(messages);
            if (user != null && !user.isEmpty()) {
                Map<String, String> m = new LinkedHashMap<>();
                m.put("role", "user"); m.put("content", user);
                msgs.add(m);
            }
            aiChatService.chatStream("agent", user, msgs, backend, model, 0.3,
                    ConfigLoader.getProperty("custom.api.url", null),
                    ConfigLoader.getProperty("custom.api.key", null),
                    chunk -> onChunk.accept("reasoning", event(chunk)),
                    chunk -> onChunk.accept("content", event(chunk)));
        }
    }

    // ==================== 计划解析 ====================

    private final List<PlanStep> lastPlan = new CopyOnWriteArrayList<>();

    private List<PlanStep> plan(CustomLLM llm, String question, String workspace,
                                BiConsumer<String, ObjectNode> onSseEvent) throws Exception {
        String system = "你是一名软件开发智能体（AI Agent）。用户向你提出一个开发任务，你需要把它拆解成可执行的步骤。\n"
                + "你的回答必须是 JSON 数组，例如：\n"
                + "[\n"
                + "  {\"type\":\"file\", \"action\":\"read\", \"path\":\"src/main/java/com/omni/Bootstrap.java\", \"desc\":\"先读取入口类\"},\n"
                + "  {\"type\":\"cmd\", \"action\":\"run\", \"cmd\":\"mvn compile\", \"desc\":\"编译项目\"}\n"
                + "]\n"
                + "每个步骤可用的 type：cmd（本地命令执行）、file（本地文件读取/编辑）、ssh（SSH 远程命令）、sql（数据库查询）、analyze（分析，无副作用）。\n"
                + "action 与 step 说明：\n"
                + " - cmd: {\"type\":\"cmd\",\"action\":\"run\",\"cmd\":\"<命令>\",\"desc\":\"<说明>\"}\n"
                + " - file: {\"type\":\"file\",\"action\":\"read|write\",\"path\":\"<路径>\",\"content\":\"<写入内容，仅write>\",\"desc\":\"<说明>\"}\n"
                + " - ssh: {\"type\":\"ssh\",\"action\":\"exec\",\"id\":\"<SSH连接ID，可选>\",\"cmd\":\"<远程命令>\",\"desc\":\"<说明>\"}\n"
                + " - sql: {\"type\":\"sql\",\"action\":\"query\",\"dsId\":\"<数据源ID，可选>\",\"sql\":\"<SQL>\",\"desc\":\"<说明>\"}\n"
                + " - analyze: {\"type\":\"analyze\",\"action\":\"think\",\"desc\":\"<说明>\"}\n"
                + "步骤尽量精简（3~6 步），不要输出任何 JSON 以外的文本。默认工作目录：" + (workspace == null ? "" : workspace);

        // 流式获取计划：思考过程实时推送（reasoning），最终内容解析为步骤
        StringBuilder replyBuf = new StringBuilder();
        List<Map<String, String>> msgs = new ArrayList<>();
        {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("role", "system"); m.put("content", system);
            msgs.add(m);
        }
        llm.chatStream(msgs, question, (type, payload) -> {
            if ("reasoning".equals(type)) {
                ObjectNode r = payload.deepCopy();
                r.put("type", "reasoning");
                onSseEvent.accept("reasoning", r);
            } else {
                replyBuf.append(payload.path("chunk").asText(""));
            }
        });
        return parsePlan(replyBuf.toString(), onSseEvent);
    }

    private List<PlanStep> parsePlan(String json, BiConsumer<String, ObjectNode> onSseEvent) {
        List<PlanStep> steps = new ArrayList<>();
        try {
            String trimmed = json.trim();
            int start = trimmed.indexOf('[');
            int end = trimmed.lastIndexOf(']');
            if (start >= 0 && end > start) trimmed = trimmed.substring(start, end + 1);
            JsonNode arr = mapper.readTree(trimmed);
            if (!arr.isArray()) throw new IllegalStateException("计划不是数组");
            for (JsonNode n : arr) {
                PlanStep s = new PlanStep();
                s.type = n.path("type").asText("analyze");
                s.action = n.path("action").asText("run");
                s.path = n.path("path").asText("");
                s.content = n.path("content").asText("");
                s.cmd = n.path("cmd").asText("");
                s.id = n.path("id").asText("");
                s.sqlText = n.path("sql").asText("");
                s.dsId = n.path("dsId").asText("");
                s.desc = n.path("desc").asText("执行步骤");
                steps.add(s);
            }
        } catch (Exception e) {
            log.warn("解析计划失败，回退为单步 cmd: {}", e.getMessage());
            PlanStep fallback = new PlanStep();
            fallback.type = "analyze"; fallback.action = "think";
            fallback.desc = "无法解析模型计划，直接给出结论回答";
            fallback.cmd = "";
            steps.add(fallback);
        }
        if (steps.isEmpty()) {
            PlanStep s = new PlanStep();
            s.type = "analyze"; s.action = "think"; s.desc = "（空计划）生成回答";
            steps.add(s);
        }
        lastPlan.clear();
        lastPlan.addAll(steps);
        return steps;
    }

    // ==================== 步骤执行 ====================

    private ObjectNode executeStep(PlanStep step, String workspace, CustomLLM llm,
                                   BiConsumer<String, ObjectNode> onSseEvent) throws Exception {
        long t0 = System.currentTimeMillis();
        ObjectNode output = event("");
        output.put("success", true);
        try {
            switch (step.type) {
                case "cmd": {
                    // 本地命令执行
                    String cmd = step.cmd;
                    if (cmd == null || cmd.trim().isEmpty()) {
                        if (step.action.equals("cd") || cmd == null) cmd = "pwd";
                        else cmd = step.cmd;
                    }
                    onSseEvent.accept("log", event("$ " + cmd));
                    ExecResult r = execLocal(cmd, workspace, 120);
                    output.put("success", r.success);
                    output.put("output", r.output);
                    break;
                }
                case "file": {
                    if ("read".equals(step.action) || step.action == null || step.action.isEmpty()) {
                        Path p = resolvePath(workspace, step.path);
                        String content = Files.exists(p) ? new String(Files.readAllBytes(p), "UTF-8") : "（文件不存在）" + p;
                        onSseEvent.accept("log", event("📄 读取文件 " + p));
                        output.put("success", true);
                        output.put("output", truncate(content, 4000));
                    } else if ("write".equals(step.action)) {
                        Path p = resolvePath(workspace, step.path);
                        if (p.getParent() != null) Files.createDirectories(p.getParent());
                        Files.write(p, step.content.getBytes("UTF-8"));
                        onSseEvent.accept("log", event("✏️ 写入文件 " + p));
                        output.put("success", true);
                        output.put("output", "已写入 " + step.content.length() + " 字符");
                    } else {
                        output.put("success", false);
                        output.put("error", "未知 file action: " + step.action);
                    }
                    break;
                }
                case "ssh": {
                    // SSH 远程命令（使用配置好/传入的连接 id；若无 id，则尝试第一个 ssh 连接由调用方注入 —— 这里简单提示）
                    if (step.id == null || step.id.isEmpty()) {
                        output.put("success", false);
                        output.put("error", "未指定 SSH 连接 id");
                        break;
                    }
                    onSseEvent.accept("log", event("🖥 SSH#"+step.id+" $ " + step.cmd));
                    ExecResult r = execSsh(step.id, step.cmd, 60);
                    output.put("success", r.success);
                    output.put("output", r.output);
                    break;
                }
                case "sql": {
                    output.put("success", false);
                    output.put("error", "SQL 执行需接入数据源配置，跳过（可在后续版本启用）");
                    break;
                }
                case "analyze":
                default: {
                    // 分析步骤：无副作用，直接让 LLM 产出小结
                    String prompt = "基于下面的任务背景，输出简洁的中文小结（不超过 200 字）：\n" + step.desc;
                    String summary = llm.chat("你是开发助手。", null, prompt);
                    output.put("success", true);
                    output.put("output", summary == null ? step.desc : truncate(summary, 1000));
                    break;
                }
            }
        } catch (Exception e) {
            output.put("success", false);
            output.put("error", e.getMessage());
        }
        output.put("durationMs", System.currentTimeMillis() - t0);
        return output;
    }

    // ==================== 结论汇总 ====================

    private void summarize(CustomLLM llm, String question, List<PlanStep> plan,
                           BiConsumer<String, ObjectNode> onSseEvent) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("请根据以下任务和已执行计划的步骤（含结果），给用户一个清晰的中文总结：哪些已完成、哪些失败、下一步可做什么。\n");
        sb.append("任务：").append(question).append("\n");
        sb.append("计划步骤：").append(plan.size()).append(" 步\n");
        List<Map<String, String>> messages = new ArrayList<>();
        {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("role", "system");
            m.put("content", "你是软件开发智能体的总结员，用简洁的 Markdown 输出总结。");
            messages.add(m);
        }
        llm.chatStream(messages, sb.toString(), onSseEvent);
    }

    // ==================== 底层执行封装 ====================

    public static class ExecResult {
        public boolean success;
        public String output = "";
        public int exitCode = -1;
        public long durationMs;
    }

    private ExecResult execLocal(String cmd, String cwd, int timeoutSec) {
        ExecResult r = new ExecResult();
        long t0 = System.currentTimeMillis();
        try {
            ProcessBuilder pb = isWindows()
                    ? new ProcessBuilder("cmd.exe", "/c", cmd)
                    : new ProcessBuilder("sh", "-c", cmd);
            if (cwd != null && !cwd.trim().isEmpty()) {
                Path p = Paths.get(cwd.trim());
                if (Files.isDirectory(p)) pb.directory(p.toFile());
            }
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            StringBuilder out = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (var in = proc.getInputStream()) {
                    byte[] buf = new byte[4096]; int n;
                    while ((n = in.read(buf)) > 0) out.append(new String(buf, 0, n, "UTF-8"));
                } catch (Exception ignored) {}
            });
            reader.setDaemon(true); reader.start();
            boolean done = proc.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!done) { proc.destroyForcibly(); r.success = false; r.output = "命令超时（" + timeoutSec + "s）"; }
            else { r.exitCode = proc.exitValue(); r.success = r.exitCode == 0; }
            r.output = truncate(out.toString().trim(), 6000);
            r.durationMs = System.currentTimeMillis() - t0;
        } catch (Exception e) {
            r.success = false;
            r.output = "执行异常: " + e.getMessage();
            r.durationMs = System.currentTimeMillis() - t0;
        }
        return r;
    }

    private ExecResult execSsh(String id, String cmd, int timeoutSec) {
        ExecResult r = new ExecResult();
        long t0 = System.currentTimeMillis();
        try {
            if (sshConnService == null) throw new IllegalStateException("SSH 服务不可用");
            Map<String, Object> res = sshConnService.exec(id, cmd);
            Object exit = res.get("exitCode");
            Object out = res.get("stdout");
            r.success = exit == null || ((Number) exit).intValue() == 0;
            r.output = truncate(String.valueOf(out == null ? "" : out), 6000);
            r.durationMs = System.currentTimeMillis() - t0;
        } catch (Exception e) {
            r.success = false;
            r.output = "SSH 执行异常: " + e.getMessage();
            r.durationMs = System.currentTimeMillis() - t0;
        }
        return r;
    }

    // ==================== 工具 ====================

    private Path resolvePath(String workspace, String rel) {
        Path base = (workspace == null || workspace.trim().isEmpty())
                ? Paths.get(System.getProperty("user.dir"))
                : Paths.get(workspace.trim());
        if (rel == null || rel.isEmpty()) return base;
        Path p = Paths.get(rel);
        if (p.isAbsolute()) return p;
        return base.resolve(rel).normalize();
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "\n…（已截断）" : s;
    }

    private String text(JsonNode root, String key) {
        if (root == null || !root.has(key) || root.get(key).isNull()) return null;
        return root.get(key).asText();
    }

    private ObjectNode event(String msg) {
        ObjectNode n = mapper.createObjectNode();
        if (msg != null) n.put("msg", msg);
        return n;
    }

    // ==================== 计划步骤 POJO ====================

    public static class PlanStep {
        public String type = "cmd";
        public String action = "run";
        public String path = "";
        public String content = "";
        public String cmd = "";
        public String id = "";
        public String sqlText = "";
        public String dsId = "";
        public String desc = "";

        public ObjectNode toJson(ObjectMapper m) {
            ObjectNode n = m.createObjectNode();
            n.put("type", type);
            n.put("action", action);
            n.put("desc", desc);
            n.put("cmd", cmd);
            n.put("path", path);
            n.put("id", id);
            n.put("sql", sqlText);
            n.put("dsId", dsId);
            return n;
        }
    }
}
