package com.omni.business.assistance.workbench.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.mvc.RequestContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletRequest;
import com.omni.framework.util.JsonUtil;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工作台公共基础服务：JSON 持久化、会话/用量/配置存储、请求体解析、通用响应。
 * 各功能域 Service 通过 @Autowired 注入本组件，共享同一份数据与锁，避免重复实现。
 *
 * <p>数据落盘于 user.home/.codestats/workbench/，不污染项目工作区。</p>
 */
@Service
public class WbStore {

    public final ObjectMapper mapper = new ObjectMapper();

    public static final Path DATA_DIR = Paths.get(
            System.getProperty("user.dir"), "resources", "agent", "workbench");
    public static final Path SESSIONS_FILE = DATA_DIR.resolve("sessions.json");
    public static final Path USAGE_FILE = DATA_DIR.resolve("usage.json");
    public static final Path CONFIG_FILE = DATA_DIR.resolve("config.json");
    public static final Path PROJECTS_FILE = DATA_DIR.resolve("projects.json");

    public static final Object SESSION_LOCK = new Object();
    public static final Object USAGE_LOCK = new Object();
    public static final Object PROJECT_LOCK = new Object();

    private static final boolean MIGRATED = migrateOldDataDir();

    /** 旧数据迁移：user.home/.codestats/workbench → resources/agent/workbench（一次） */
    private static boolean migrateOldDataDir() {
        try {
            Path old = Paths.get(
                    System.getProperty("user.home"), ".codestats", "workbench");
            if (Files.isDirectory(old) && !Files.exists(DATA_DIR)) {
                Files.createDirectories(DATA_DIR.getParent());
                // 逐文件复制，含 sessions.json / usage.json / config.json
                try (java.util.stream.Stream<Path> s = Files.list(old)) {
                    s.forEach(f -> {
                        try {
                            Path dst = DATA_DIR.resolve(f.getFileName().toString());
                            if (!Files.exists(dst)) Files.copy(f, dst);
                        } catch (Exception ignored) {}
                    });
                }
            }
        } catch (Exception ignored) {}
        return true;
    }

    // ==================== 请求体 / 响应 ====================

    public JsonNode parseBody() throws Exception {
        HttpServletRequest request = RequestContextHolder.getRequest();
        String body = request == null ? null : request.getBody();
        if (body == null || body.trim().isEmpty()) return mapper.createObjectNode();
        return mapper.readTree(body);
    }

    public String text(JsonNode root, String key) {
        if (root == null || !root.has(key) || root.get(key).isNull()) return null;
        return root.get(key).asText();
    }

    public String nullToEmpty(String s) { return s == null ? "" : s; }

    public String ok(Object data) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        if (data != null) result.put("data", data);
        return JsonUtil.toJson(result);
    }

    public String error(String msg) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", false);
        result.put("error", msg == null ? "未知错误" : msg);
        return JsonUtil.toJson(result);
    }

    // ==================== JSON 读写 ====================

    public ObjectNode readJsonObject(Path file) {
        try {
            if (Files.exists(file)) {
                JsonNode n = mapper.readTree(Files.readAllBytes(file));
                if (n != null && n.isObject()) return (ObjectNode) n;
            }
        } catch (Exception ignored) {}
        return mapper.createObjectNode();
    }

    public void writeJson(Path file, JsonNode node) throws Exception {
        if (!Files.exists(DATA_DIR)) Files.createDirectories(DATA_DIR);
        Files.write(file, mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(node));
    }

    // ==================== 会话存储 ====================

    public ArrayNode readSessionsArray() {
        try {
            if (Files.exists(SESSIONS_FILE)) {
                JsonNode n = mapper.readTree(Files.readAllBytes(SESSIONS_FILE));
                if (n != null && n.isArray()) return (ArrayNode) n;
            }
        } catch (Exception ignored) {}
        return mapper.createArrayNode();
    }

    public java.util.List<Map<String, Object>> readSessions() {
        java.util.List<Map<String, Object>> list = new java.util.ArrayList<>();
        try {
            for (JsonNode s : readSessionsArray()) {
                list.add(mapper.readValue(mapper.writeValueAsString(s), Map.class));
            }
        } catch (Exception ignored) {}
        return list;
    }

    public String deriveTitle(ObjectNode session) {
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

    // ==================== 用量存储 ====================

    public ObjectNode newUsage() {
        ObjectNode u = mapper.createObjectNode();
        u.put("totalRequests", 0);
        u.put("totalPromptChars", 0);
        u.put("totalReplyChars", 0);
        u.put("totalDurationMs", 0);
        u.put("byModel", mapper.createObjectNode());
        u.set("recent", mapper.createArrayNode());
        return u;
    }

    public ObjectNode readUsage() {
        try {
            if (Files.exists(USAGE_FILE)) {
                JsonNode n = mapper.readTree(Files.readAllBytes(USAGE_FILE));
                if (n != null && n.isObject()) return (ObjectNode) n;
            }
        } catch (Exception ignored) {}
        return newUsage();
    }

    public void recordUsage(String model, int promptChars, int replyChars, long durationMs) {
        try {
            synchronized (USAGE_LOCK) {
                ObjectNode u = readUsage();
                u.put("totalRequests", u.path("totalRequests").asLong() + 1);
                u.put("totalPromptChars", u.path("totalPromptChars").asLong() + promptChars);
                u.put("totalReplyChars", u.path("totalReplyChars").asLong() + replyChars);
                u.put("totalDurationMs", u.path("totalDurationMs").asLong() + durationMs);

                ObjectNode byModel = (ObjectNode) u.get("byModel");
                if (byModel == null) { byModel = mapper.createObjectNode(); u.set("byModel", byModel); }
                byModel.put(model, byModel.path(model).asLong() + 1);

                ArrayNode recent = (ArrayNode) u.get("recent");
                if (recent == null) { recent = mapper.createArrayNode(); u.set("recent", recent); }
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

    // ==================== 命令执行工具 ====================

    public String checkDangerous(String cmd) {
        String lower = cmd.toLowerCase();
        String[] dangerous = {
                "rm -rf /", "rm -rf /*", "del /f /s /q c:\\", "format c:", "mkfs",
                "shutdown", "halt -p", "dd if=/dev/zero", ":(){:|:&};:"
        };
        for (String d : dangerous) if (lower.contains(d)) return d;
        return null;
    }

    public boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    public String readStream(InputStream in) throws Exception {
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
}
