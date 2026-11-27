package com.omni.business.assistance.workbench.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.mvc.RequestContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletRequest;
import com.omni.framework.util.NetworkUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Agent 双级记忆：
 * <ul>
 *   <li>长期（作者画像 profile）：跨会话记住背景/习惯/偏好/提问方式，存 resources/agent/memory/{ip}.json</li>
 *   <li>短期（每日会话摘要 daily/）：每次对话结束用 LLM 生成 JSON 摘要，按天拆文件 {ip}/daily/YYYY-MM-DD.json</li>
 *   <li>兼容旧结构：facts / summary 字段仍保留并可读写</li>
 * </ul>
 */
@Service
public class AgentMemoryService {

    private final ObjectMapper mapper = new ObjectMapper();

    /** resources/agent/memory 目录（随项目运行目录） */
    private static final Path MEMORY_DIR = Paths.get(
            System.getProperty("user.dir"), "resources", "agent", "memory");

    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 长期画像最大字段值长度 */
    private static final int PROFILE_MAX_LEN = 2000;
    /** 短期每日摘要保留条数上限 */
    private static final int MAX_DAILY = 60;

    // ==================== 基础 ====================

    public String memoryDir() { return MEMORY_DIR.toString(); }

    public String currentIp() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        String ip = NetworkUtils.getClientIp(request);
        if (ip == null || ip.isEmpty()) return "unknown";
        return ip.replaceAll("[^a-zA-Z0-9.:_\\-]", "_");
    }

    public Path memoryFile(String ip) {
        if (ip == null || ip.isEmpty()) return MEMORY_DIR.resolve("unknown.json");
        return MEMORY_DIR.resolve(ip + ".json");
    }

    private ObjectNode readIp(String ip) {
        try {
            if (!Files.exists(MEMORY_DIR)) Files.createDirectories(MEMORY_DIR);
            Path f = memoryFile(ip);
            if (Files.exists(f)) {
                JsonNode n = mapper.readTree(Files.readAllBytes(f));
                if (n != null && n.isObject()) return (ObjectNode) n;
            }
        } catch (Exception ignored) {}
        ObjectNode root = mapper.createObjectNode();
        root.set("facts", mapper.createArrayNode());
        root.set("summary", mapper.createArrayNode());
        root.set("profile", mapper.createObjectNode());
        root.put("ip", ip);
        root.put("updatedAt", System.currentTimeMillis());
        return root;
    }

    private void writeIp(String ip, ObjectNode root) {
        try {
            if (!Files.exists(MEMORY_DIR)) Files.createDirectories(MEMORY_DIR);
            root.put("ip", ip);
            root.put("updatedAt", System.currentTimeMillis());
            Files.write(memoryFile(ip),
                    mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(root));
        } catch (Exception ignored) {}
    }

    // ==================== 长期记忆一：事实（facts，兼容旧） ====================

    public ObjectNode addFact(String content, String category) {
        String ip = currentIp();
        return addFact(ip, content, category);
    }

    public ObjectNode addFact(String ip, String content, String category) {
        ObjectNode root = readIp(ip);
        ArrayNode facts = (ArrayNode) root.get("facts");
        ObjectNode f = mapper.createObjectNode();
        f.put("id", System.currentTimeMillis());
        f.put("content", content == null ? "" : content);
        f.put("category", category == null ? "general" : category);
        f.put("time", System.currentTimeMillis());
        facts.add(f);
        while (facts.size() > 100) facts.remove(0);
        writeIp(ip, root);
        return f;
    }

    public List<ObjectNode> listFacts(String ip) {
        String useIp = (ip == null || ip.isEmpty()) ? currentIp() : ip;
        List<ObjectNode> out = new ArrayList<>();
        JsonNode facts = readIp(useIp).get("facts");
        if (facts != null && facts.isArray()) {
            for (JsonNode f : facts) out.add((ObjectNode) f);
        }
        return out;
    }

    public boolean deleteFact(String ip, long id) {
        String useIp = (ip == null || ip.isEmpty()) ? currentIp() : ip;
        ObjectNode root = readIp(useIp);
        ArrayNode facts = (ArrayNode) root.get("facts");
        boolean removed = false;
        for (int i = 0; i < facts.size(); i++) {
            if (facts.get(i).path("id").asLong() == id) { facts.remove(i); removed = true; break; }
        }
        if (removed) writeIp(useIp, root);
        return removed;
    }

    public String factsToPrompt(String ip) {
        StringBuilder sb = new StringBuilder();
        for (ObjectNode f : listFacts(ip)) {
            String c = f.path("content").asText("");
            if (c.isEmpty()) continue;
            String cat = f.path("category").asText("general");
            sb.append("- ").append(c);
            if (!"general".equals(cat)) sb.append(" [").append(cat).append("]");
            sb.append("\n");
        }
        return sb.toString();
    }

    // ==================== 长期记忆二：作者画像（profile） ====================

    /** 更新作者画像：增量合并 LLM 提取的 profile JSON（不删旧值，仅覆盖同名字段） */
    public void updateProfile(String ip, ObjectNode profile) {
        if (profile == null) return;
        String useIp = (ip == null || ip.isEmpty()) ? currentIp() : ip;
        ObjectNode root = readIp(useIp);
        ObjectNode cur = root.has("profile") && root.get("profile").isObject()
                ? (ObjectNode) root.get("profile") : mapper.createObjectNode();
        profile.fields().forEachRemaining(e -> {
            JsonNode v = e.getValue();
            if (v == null || v.isNull()) return;
            if (v.isTextual()) {
                String s = v.asText();
                cur.put(e.getKey(), s.length() > PROFILE_MAX_LEN ? s.substring(0, PROFILE_MAX_LEN) : s);
            } else {
                cur.set(e.getKey(), v);
            }
        });
        root.set("profile", cur);
        writeIp(useIp, root);
    }

    /** 读取作者画像（ObjectNode） */
    public ObjectNode getProfile(String ip) {
        String useIp = (ip == null || ip.isEmpty()) ? currentIp() : ip;
        JsonNode p = readIp(useIp).get("profile");
        return (p != null && p.isObject()) ? (ObjectNode) p : mapper.createObjectNode();
    }

    /** 作者画像 → 注入 System Prompt 的文本 */
    public String profileToPrompt(String ip) {
        ObjectNode p = getProfile(ip);
        if (p == null || p.size() == 0) return "";
        StringBuilder sb = new StringBuilder();
        p.fields().forEachRemaining(e -> {
            String label = e.getKey();
            String v = e.getValue().isTextual() ? e.getValue().asText() : e.getValue().toString();
            if (v != null && !v.trim().isEmpty()) {
                sb.append("- ").append(label).append("：").append(v).append("\n");
            }
        });
        return sb.toString();
    }

    // ==================== 短期记忆：按日会话摘要（daily/YYYY-MM-DD.json） ====================

    private Path dailyFile(String ip, String day) {
        return MEMORY_DIR.resolve(ip).resolve("daily").resolve(day + ".json");
    }

    private ObjectNode readDaily(String ip, String day) {
        try {
            Path f = dailyFile(ip, day);
            if (Files.exists(f)) {
                JsonNode n = mapper.readTree(Files.readAllBytes(f));
                if (n != null && n.isObject()) return (ObjectNode) n;
            }
        } catch (Exception ignored) {}
        ObjectNode root = mapper.createObjectNode();
        root.put("day", day);
        root.set("sessions", mapper.createArrayNode());
        return root;
    }

    private void writeDaily(String ip, String day, ObjectNode root) {
        try {
            Path dir = MEMORY_DIR.resolve(ip).resolve("daily");
            if (!Files.exists(dir)) Files.createDirectories(dir);
            root.put("day", day);
            Files.write(dailyFile(ip, day),
                    mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(root));
        } catch (Exception ignored) {}
    }

    /** 追加一条当日会话摘要 JSON（一次对话结束后由 LLM 生成） */
    public void addDailySummary(String ip, ObjectNode summary) {
        if (summary == null) return;
        String useIp = (ip == null || ip.isEmpty()) ? currentIp() : ip;
        String day = LocalDate.now().format(DAY_FMT);
        ObjectNode root = readDaily(useIp, day);
        if (!summary.has("time")) summary.put("time", System.currentTimeMillis());
        ArrayNode arr = (ArrayNode) root.get("sessions");
        arr.add(summary);
        while (arr.size() > MAX_DAILY) arr.remove(0);
        writeDaily(useIp, day, root);
    }

    /** 当日会话摘要列表（原始节点） */
    public List<JsonNode> listDailySummaries(String ip) {
        String useIp = (ip == null || ip.isEmpty()) ? currentIp() : ip;
        String day = LocalDate.now().format(DAY_FMT);
        return listDailySummaries(useIp, day);
    }

    public List<JsonNode> listDailySummaries(String ip, String day) {
        String useIp = (ip == null || ip.isEmpty()) ? currentIp() : ip;
        List<JsonNode> out = new ArrayList<>();
        JsonNode arr = readDaily(useIp, day == null ? LocalDate.now().format(DAY_FMT) : day).get("sessions");
        if (arr != null && arr.isArray()) {
            for (JsonNode s : arr) out.add(s);
        }
        return out;
    }

    // ==================== 完整对话记录 + 摘要索引 ====================

    private Path dialoguesDir(String ip) { return MEMORY_DIR.resolve(ip).resolve("dialogues"); }
    private Path historyIndexFile(String ip) { return MEMORY_DIR.resolve(ip).resolve("history.json"); }

    /**
     * 保存一次完整对话记录，并在 history 索引里登记一句话摘要（带 id 关联）。
     * 平时上下文只读 history 索引；需要详情时按 id 读 dialogues/{id}.json。
     *
     * @return 生成的对话 id（毫秒时间戳）
     */
    public String saveDialogue(String ip, String question, String answer,
                               List<Map<String, String>> messages, String oneLineSummary) {
        if (ip == null || ip.isEmpty()) ip = currentIp();
        String id = String.valueOf(System.currentTimeMillis());
        try {
            // 1) 完整记录 → dialogues/{id}.json
            Path dir = dialoguesDir(ip);
            if (!Files.exists(dir)) Files.createDirectories(dir);
            ObjectNode rec = mapper.createObjectNode();
            rec.put("id", id);
            rec.put("question", question == null ? "" : question);
            rec.put("answer", answer == null ? "" : answer);
            rec.put("summary", oneLineSummary == null ? "" : oneLineSummary);
            rec.put("time", System.currentTimeMillis());
            ArrayNode msgs = rec.putArray("messages");
            if (messages != null) {
                for (Map<String, String> m : messages) {
                    if (m == null) continue;
                    msgs.addObject().put("role", String.valueOf(m.get("role")))
                            .put("content", String.valueOf(m.get("content") == null ? "" : m.get("content")));
                }
            }
            Files.write(dir.resolve(id + ".json"),
                    mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(rec));

            // 2) history 索引 → history.json（最新在前，保留 100 条）
            Path idx = historyIndexFile(ip);
            ObjectNode hroot = mapper.createObjectNode();
            if (Files.exists(idx)) {
                JsonNode n = mapper.readTree(Files.readAllBytes(idx));
                if (n != null && n.isObject()) hroot = (ObjectNode) n;
            }
            ArrayNode arr = hroot.has("items") && hroot.get("items").isArray()
                    ? (ArrayNode) hroot.get("items") : hroot.putArray("items");
            ObjectNode item = arr.insertObject(0);
            item.put("id", id);
            item.put("summary", oneLineSummary == null ? "" : oneLineSummary);
            item.put("time", System.currentTimeMillis());
            while (arr.size() > 100) arr.remove(arr.size() - 1);
            Files.write(idx, mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(hroot));
            return id;
        } catch (Exception ignored) { return null; }
    }

    /** 读取某次完整对话记录（按 id） */
    public ObjectNode getDialogue(String ip, String id) {
        if (id == null || id.isEmpty()) return null;
        String useIp = (ip == null || ip.isEmpty()) ? currentIp() : ip;
        try {
            Path f = dialoguesDir(useIp).resolve(id + ".json");
            if (Files.exists(f)) {
                JsonNode n = mapper.readTree(Files.readAllBytes(f));
                if (n != null && n.isObject()) return (ObjectNode) n;
            }
        } catch (Exception ignored) {}
        return null;
    }

    /** history 索引（一句话摘要 + id），最新在前 */
    public List<JsonNode> listHistoryIndex(String ip) {
        String useIp = (ip == null || ip.isEmpty()) ? currentIp() : ip;
        List<JsonNode> out = new ArrayList<>();
        try {
            Path idx = historyIndexFile(useIp);
            if (Files.exists(idx)) {
                JsonNode n = mapper.readTree(Files.readAllBytes(idx));
                JsonNode arr = n != null ? n.get("items") : null;
                if (arr != null && arr.isArray()) {
                    for (JsonNode s : arr) out.add(s);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** history 索引 → 一句话摘要文本（供 System Prompt 注入，带 id 便于详情关联） */
    public String historyIndexToPrompt(String ip) {
        List<JsonNode> list = listHistoryIndex(ip);
        if (list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (JsonNode s : list) {
            String id = s.path("id").asText("");
            String sum = s.path("summary").asText("");
            if (sum.isEmpty() || id.isEmpty()) continue;
            sb.append("- [").append(id).append("] ").append(truncate(sum, 150)).append("\n");
        }
        if (sb.length() > 4000) sb.setLength(4000);
        return sb.toString();
    }

    /** 当日摘要 → 文本（供 System Prompt / 压缩注入） */
    public String dailySummariesToPrompt(String ip) {
        List<JsonNode> list = listDailySummaries(ip);
        if (list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (JsonNode s : list) {
            sb.append("- ").append(compactSummary(s)).append("\n");
        }
        if (sb.length() > 4000) sb.setLength(4000);
        return sb.toString();
    }

    /** 把一条 JSON 摘要压成一行文本 */
    private String compactSummary(JsonNode s) {
        StringBuilder sb = new StringBuilder();
        if (s.path("intent").isTextual() && !s.path("intent").asText("").isEmpty()) {
            sb.append("意图:").append(s.path("intent").asText()).append(" ");
        }
        if (s.path("question").isTextual() && !s.path("question").asText("").isEmpty()) {
            sb.append("问题:").append(truncate(s.path("question").asText(), 80)).append(" ");
        }
        if (s.path("conclusion").isTextual() && !s.path("conclusion").asText("").isEmpty()) {
            sb.append("结论:").append(truncate(s.path("conclusion").asText(), 120)).append(" ");
        }
        JsonNode c = s.get("constraints");
        if (c != null && c.isArray() && c.size() > 0) {
            sb.append("约束:[");
            StringBuilder cs = new StringBuilder();
            for (JsonNode x : c) {
                if (x.isTextual()) { if (cs.length() > 0) cs.append(", "); cs.append(x.asText()); }
            }
            if (cs.length() > 0) sb.append(truncate(cs.toString(), 100)).append("] ");
        }
        if (sb.length() == 0) {
            String t = s.path("summary").asText("");
            if (!t.isEmpty()) sb.append(t);
        }
        return truncate(sb.toString(), 300);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    // ==================== 兼容旧 API（summary 字段） ====================

    /** 旧：追加一条摘要到 summary 数组（仍保留，供 ConversationCompressor 使用） */
    public void addSummary(String summary) { addSummary(currentIp(), summary); }

    public void addSummary(String ip, String summary) {
        if (summary == null || summary.trim().isEmpty()) return;
        ObjectNode root = readIp(ip);
        ArrayNode arr = (ArrayNode) root.get("summary");
        ObjectNode s = mapper.createObjectNode();
        s.put("text", summary.trim());
        s.put("time", System.currentTimeMillis());
        arr.add(s);
        while (arr.size() > 50) arr.remove(0);
        writeIp(ip, root);
    }

    public List<JsonNode> listSummaries(String ip) {
        String useIp = (ip == null || ip.isEmpty()) ? currentIp() : ip;
        List<JsonNode> out = new ArrayList<>();
        JsonNode arr = readIp(useIp).get("summary");
        if (arr != null && arr.isArray()) {
            for (JsonNode s : arr) out.add(s);
        }
        return out;
    }

    public String summariesToPrompt(String ip) {
        StringBuilder sb = new StringBuilder();
        for (JsonNode s : listSummaries(ip)) {
            sb.append("- ").append(s.path("text").asText("")).append("\n");
        }
        if (sb.length() > 4000) sb.setLength(4000);
        return sb.toString();
    }
}
