package com.omni.business.assistance.workbench.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.business.assistance.agent.service.AIChatService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.spring.mvc.RequestContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletRequest;
import com.omni.framework.util.JsonUtil;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 开发工作台聚合 API。
 *
 * <pre>
 * GET  /workbench/api/bootstrap            → 一次性拉取会话/模型/用量/配置
 * POST /workbench/api/session/save         → 保存会话 {session:{...}}
 * POST /workbench/api/session/delete       → 删除会话 {id}
 * POST /workbench/api/session/rename       → 重命名 {id,title}
 * POST /workbench/api/chat                 → 对话（复用 AIChatService）+ 记录用量
 * POST /workbench/api/exec                 → 本地命令执行 {cmd,cwd,timeout}
 * GET  /workbench/api/usage                → 用量统计
 * POST /workbench/api/usage/reset          → 重置用量
 * POST /workbench/api/config/save          → 保存工作台配置（模型/温度/最后会话）
 * </pre>
 *
 * 数据以 JSON 文件持久化到 user.home/.codestats/workbench/，避免污染项目工作区。
 */
@Controller
@RequestMapping("/workbench/api")
public class WorkbenchController {

    @Autowired
    private AIChatService chatService;

    private final ObjectMapper mapper = new ObjectMapper();

    private static final Path DATA_DIR = Paths.get(
            System.getProperty("user.home"), ".codestats", "workbench");
    private static final Path SESSIONS_FILE = DATA_DIR.resolve("sessions.json");
    private static final Path USAGE_FILE = DATA_DIR.resolve("usage.json");
    private static final Path CONFIG_FILE = DATA_DIR.resolve("config.json");

    private static final Object SESSION_LOCK = new Object();
    private static final Object USAGE_LOCK = new Object();

    // ==================== 一次性引导 ====================

    @RequestMapping("/bootstrap")
    @ResponseBody
    public String bootstrap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("sessions", readSessions());
        result.put("models", buildModels());
        result.put("usage", readUsage());
        result.put("config", readJsonObject(CONFIG_FILE));
        result.put("capabilities", buildCapabilities());
        return JsonUtil.toJson(result);
    }

    // ==================== 会话管理 ====================

    @RequestMapping("/session/save")
    @ResponseBody
    public String saveSession() {
        try {
            JsonNode root = parseBody();
            JsonNode sessionNode = root.get("session");
            if (sessionNode == null || !sessionNode.isObject()) {
                return error("缺少 session 对象");
            }
            ObjectNode session = ((ObjectNode) sessionNode).deepCopy();
            long now = System.currentTimeMillis();
            if (!session.has("id") || session.get("id").asText().isEmpty()) {
                session.put("id", "s-" + now + "-" + (int) (Math.random() * 900 + 100));
            }
            if (!session.has("createdAt") || session.get("createdAt").asLong() <= 0) {
                session.put("createdAt", now);
            }
            session.put("updatedAt", now);
            if (!session.has("title") || session.get("title").asText().trim().isEmpty()) {
                session.put("title", deriveTitle(session));
            }

            synchronized (SESSION_LOCK) {
                ArrayNode sessions = readSessionsArray();
                String id = session.get("id").asText();
                boolean replaced = false;
                for (int i = 0; i < sessions.size(); i++) {
                    if (id.equals(sessions.get(i).path("id").asText())) {
                        sessions.set(i, session);
                        replaced = true;
                        break;
                    }
                }
                if (!replaced) sessions.insert(0, session);
                writeJson(SESSIONS_FILE, sessions);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("session", mapper.readValue(mapper.writeValueAsString(session), Map.class));
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    @RequestMapping("/session/delete")
    @ResponseBody
    public String deleteSession() {
        try {
            JsonNode root = parseBody();
            String id = text(root, "id");
            if (id == null) return error("缺少 id");
            synchronized (SESSION_LOCK) {
                ArrayNode sessions = readSessionsArray();
                ArrayNode kept = mapper.createArrayNode();
                for (JsonNode s : sessions) {
                    if (!id.equals(s.path("id").asText())) kept.add(s);
                }
                writeJson(SESSIONS_FILE, kept);
            }
            return ok(null);
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    @RequestMapping("/session/rename")
    @ResponseBody
    public String renameSession() {
        try {
            JsonNode root = parseBody();
            String id = text(root, "id");
            String title = text(root, "title");
            if (id == null || title == null) return error("缺少 id 或 title");
            synchronized (SESSION_LOCK) {
                ArrayNode sessions = readSessionsArray();
                for (JsonNode s : sessions) {
                    if (id.equals(s.path("id").asText())) {
                        ((ObjectNode) s).put("title", title);
                        ((ObjectNode) s).put("updatedAt", System.currentTimeMillis());
                    }
                }
                writeJson(SESSIONS_FILE, sessions);
            }
            return ok(null);
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    @RequestMapping("/session/list")
    @ResponseBody
    public String listSessions() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("sessions", readSessions());
        return JsonUtil.toJson(result);
    }

    // ==================== 对话（复用 AI 能力）+ 用量记录 ====================

    @RequestMapping("/chat")
    @ResponseBody
    public String chat() {
        long start = System.currentTimeMillis();
        try {
            JsonNode root = parseBody();
            String sessionId = text(root, "sessionId");
            String question = text(root, "question");
            String backend = text(root, "backend");
            String model = text(root, "model");
            String customUrl = text(root, "customUrl");
            String customKey = text(root, "customKey");
            double temperature = root.has("temperature") ? root.get("temperature").asDouble(0.7) : 0.7;

            List<Map<String, String>> messages = new ArrayList<>();
            if (root.has("messages") && root.get("messages").isArray()) {
                for (JsonNode msg : root.get("messages")) {
                    Map<String, String> m = new LinkedHashMap<>();
                    if (msg.has("role")) m.put("role", msg.get("role").asText());
                    if (msg.has("content")) m.put("content", msg.get("content").asText());
                    messages.add(m);
                }
            }

            String reply = chatService.chat(sessionId, question, messages,
                    backend, model, temperature, customUrl, customKey);

            // 用量统计（近似 token 估算）
            int promptChars = 0;
            for (Map<String, String> m : messages) promptChars += nullToEmpty(m.get("content")).length();
            recordUsage(model == null ? "default" : model, promptChars, reply == null ? 0 : reply.length(),
                    System.currentTimeMillis() - start);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("response", reply == null ? "" : reply);
            result.put("durationMs", System.currentTimeMillis() - start);
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    // ==================== 本地命令执行 ====================

    @RequestMapping("/exec")
    @ResponseBody
    public String exec() {
        try {
            JsonNode root = parseBody();
            String cmd = text(root, "cmd");
            String cwd = text(root, "cwd");
            int timeout = root.has("timeout") ? root.get("timeout").asInt(30) : 30;
            if (cmd == null || cmd.trim().isEmpty()) return error("缺少 cmd");
            if (timeout < 1 || timeout > 300) timeout = 30;

            String danger = checkDangerous(cmd);
            if (danger != null) {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("success", false);
                result.put("blocked", true);
                result.put("error", "已拦截高危命令 (" + danger + ")。如确需执行，请在本地终端手动操作。");
                return JsonUtil.toJson(result);
            }

            File workDir = null;
            if (cwd != null && !cwd.trim().isEmpty()) {
                File candidate = new File(cwd.trim());
                if (candidate.isDirectory()) workDir = candidate;
            }
            if (workDir == null) workDir = new File(System.getProperty("user.dir"));

            ProcessBuilder pb = isWindows()
                    ? new ProcessBuilder("cmd.exe", "/c", cmd)
                    : new ProcessBuilder("sh", "-c", cmd);
            pb.directory(workDir);
            pb.redirectErrorStream(true);

            long t0 = System.currentTimeMillis();
            Process process = pb.start();
            String output;
            try (InputStream in = process.getInputStream()) {
                output = readStream(in);
            }
            boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("success", false);
                result.put("error", "命令执行超时 (" + timeout + " 秒)");
                result.put("output", output);
                result.put("durationMs", System.currentTimeMillis() - t0);
                return JsonUtil.toJson(result);
            }
            int exitCode = process.exitValue();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", exitCode == 0);
            result.put("exitCode", exitCode);
            result.put("output", output);
            result.put("cwd", workDir.getAbsolutePath());
            result.put("durationMs", System.currentTimeMillis() - t0);
            return JsonUtil.toJson(result);
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    // ==================== 用量统计 ====================

    @RequestMapping("/usage")
    @ResponseBody
    public String usage() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("usage", readUsage());
        return JsonUtil.toJson(result);
    }

    @RequestMapping("/usage/reset")
    @ResponseBody
    public String resetUsage() {
        try {
            synchronized (USAGE_LOCK) {
                writeJson(USAGE_FILE, newUsage());
            }
            return ok(null);
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    // ==================== 配置 ====================

    @RequestMapping("/config/save")
    @ResponseBody
    public String saveConfig() {
        try {
            JsonNode root = parseBody();
            JsonNode cfg = root.get("config");
            if (cfg == null || !cfg.isObject()) return error("缺少 config 对象");
            writeJson(CONFIG_FILE, cfg);
            return ok(null);
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    // ==================== 模型与能力元数据 ====================

    private ArrayNode buildModels() {
        ArrayNode arr = mapper.createArrayNode();
        // 默认：本地免费 DeepSeek 1.5B（基于本机 Ollama 部署，无需联网、无费用）
        arr.add(model("ollama", "deepseek-r1:1.5b", "DeepSeek R1 1.5B · 本地", "本机免费部署 · 默认工作流模型", true));
        arr.add(model("ollama", "deepseek-r1:7b", "DeepSeek R1 7B · 本地", "本机免费部署 · 更强推理", false));
        arr.add(model("deepseek", "deepseek-chat", "DeepSeek Chat · 云端", "DeepSeek 官网 API · 通用对话", false));
        arr.add(model("deepseek", "deepseek-reasoner", "DeepSeek R1 · 云端", "DeepSeek 官网 API · 深度推理", false));
        arr.add(model("custom", "custom", "自定义 API", "OpenAI 兼容接口地址与 Key", false));
        arr.add(model("project", "project", "项目助手", "内置知识库 + n-gram 降级（离线）", false));
        return arr;
    }

    private ObjectNode model(String backend, String value, String label, String desc, boolean isDefault) {
        ObjectNode o = mapper.createObjectNode();
        o.put("backend", backend);
        o.put("value", value);
        o.put("label", label);
        o.put("desc", desc);
        o.put("isDefault", isDefault);
        return o;
    }

    private ObjectNode buildCapabilities() {
        ObjectNode c = mapper.createObjectNode();
        c.put("chat", true);
        c.put("localExec", true);
        c.put("ssh", true);
        c.put("fileReadWrite", true);
        c.put("database", true);
        c.put("apiGateway", true);
        c.put("codeAnalysis", true);
        return c;
    }

    // ==================== 用量内部实现 ====================

    private ObjectNode newUsage() {
        ObjectNode u = mapper.createObjectNode();
        u.put("totalRequests", 0);
        u.put("totalPromptChars", 0);
        u.put("totalReplyChars", 0);
        u.put("totalDurationMs", 0);
        u.put("byModel", mapper.createObjectNode());
        ArrayNode recent = mapper.createArrayNode();
        u.set("recent", recent);
        return u;
    }

    private void recordUsage(String model, int promptChars, int replyChars, long durationMs) {
        try {
            synchronized (USAGE_LOCK) {
                ObjectNode u = readUsage();
                u.put("totalRequests", u.path("totalRequests").asLong() + 1);
                u.put("totalPromptChars", u.path("totalPromptChars").asLong() + promptChars);
                u.put("totalReplyChars", u.path("totalReplyChars").asLong() + replyChars);
                u.put("totalDurationMs", u.path("totalDurationMs").asLong() + durationMs);

                ObjectNode byModel = (ObjectNode) u.get("byModel");
                if (byModel == null) {
                    byModel = mapper.createObjectNode();
                    u.set("byModel", byModel);
                }
                byModel.put(model, byModel.path(model).asLong() + 1);

                ArrayNode recent = (ArrayNode) u.get("recent");
                if (recent == null) {
                    recent = mapper.createArrayNode();
                    u.set("recent", recent);
                }
                ObjectNode rec = mapper.createObjectNode();
                rec.put("model", model);
                rec.put("promptChars", promptChars);
                rec.put("replyChars", replyChars);
                rec.put("durationMs", durationMs);
                rec.put("time", System.currentTimeMillis());
                recent.insert(0, rec);
                while (recent.size() > 30) recent.remove(recent.size() - 1);

                writeJson(USAGE_FILE, u);
            }
        } catch (Exception ignored) {
            // 用量统计失败不影响主对话流程
        }
    }

    private ObjectNode readUsage() {
        try {
            if (Files.exists(USAGE_FILE)) {
                JsonNode n = mapper.readTree(Files.readAllBytes(USAGE_FILE));
                if (n != null && n.isObject()) return (ObjectNode) n;
            }
        } catch (Exception ignored) {}
        return newUsage();
    }

    // ==================== 会话内部实现 ====================

    private List<Map<String, Object>> readSessions() {
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            for (JsonNode s : readSessionsArray()) {
                list.add(mapper.readValue(mapper.writeValueAsString(s), Map.class));
            }
        } catch (Exception ignored) {}
        return list;
    }

    private ArrayNode readSessionsArray() {
        try {
            if (Files.exists(SESSIONS_FILE)) {
                JsonNode n = mapper.readTree(Files.readAllBytes(SESSIONS_FILE));
                if (n != null && n.isArray()) return (ArrayNode) n;
            }
        } catch (Exception ignored) {}
        return mapper.createArrayNode();
    }

    private String deriveTitle(ObjectNode session) {
        JsonNode messages = session.get("messages");
        if (messages != null && messages.isArray()) {
            for (JsonNode m : messages) {
                if ("user".equals(m.path("role").asText())) {
                    String content = m.path("content").asText().trim();
                    if (!content.isEmpty()) {
                        return content.length() > 24 ? content.substring(0, 24) + "…" : content;
                    }
                }
            }
        }
        return "新会话 " + new java.text.SimpleDateFormat("MM-dd HH:mm").format(new java.util.Date());
    }

    // ==================== 通用工具 ====================

    private JsonNode parseBody() throws Exception {
        HttpServletRequest request = RequestContextHolder.getRequest();
        String body = request == null ? null : request.getBody();
        if (body == null || body.trim().isEmpty()) return mapper.createObjectNode();
        return mapper.readTree(body);
    }

    private ObjectNode readJsonObject(Path file) {
        try {
            if (Files.exists(file)) {
                JsonNode n = mapper.readTree(Files.readAllBytes(file));
                if (n != null && n.isObject()) return (ObjectNode) n;
            }
        } catch (Exception ignored) {}
        return mapper.createObjectNode();
    }

    private void writeJson(Path file, JsonNode node) throws Exception {
        if (!Files.exists(DATA_DIR)) Files.createDirectories(DATA_DIR);
        Files.write(file, mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(node));
    }

    private String text(JsonNode root, String key) {
        if (root == null || !root.has(key) || root.get(key).isNull()) return null;
        return root.get(key).asText();
    }

    private String nullToEmpty(String s) { return s == null ? "" : s; }

    private String readStream(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            int count = 0;
            while ((line = reader.readLine()) != null && count++ < 5000) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private String checkDangerous(String cmd) {
        String lower = cmd.toLowerCase();
        String[] dangerous = {
                "rm -rf /", "rm -rf /*", "del /f /s /q c:\\", "format c:", "mkfs",
                "shutdown", "halt -p", "dd if=/dev/zero", ":(){:|:&};:"
        };
        for (String d : dangerous) {
            if (lower.contains(d)) return d;
        }
        return null;
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private String ok(Object data) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        if (data != null) result.put("data", data);
        return JsonUtil.toJson(result);
    }

    private String error(String msg) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", false);
        result.put("error", msg == null ? "未知错误" : msg);
        return JsonUtil.toJson(result);
    }
}
