package com.omni.business.assistance.workbench.session.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 会话功能域：会话的保存 / 删除 / 重命名 / 列表业务逻辑。 */
@Service
public class SessionService {

    @Autowired
    private WbStore store;

    public String save(JsonNode root) {
        try {
            JsonNode sessionNode = root.get("session");
            if (sessionNode == null || !sessionNode.isObject()) return store.error("缺少 session 对象");

            ObjectNode session = ((ObjectNode) sessionNode).deepCopy();
            long now = System.currentTimeMillis();
            if (!session.has("id") || session.get("id").asText().isEmpty()) {
                session.put("id", "s-" + now + "-" + (int) (Math.random() * 900 + 100));
            }
            if (!session.has("createdAt") || session.get("createdAt").asLong() <= 0) session.put("createdAt", now);
            session.put("updatedAt", now);
            if (!session.has("title") || session.get("title").asText().trim().isEmpty()) {
                session.put("title", store.deriveTitle(session));
            }

            synchronized (WbStore.SESSION_LOCK) {
                ArrayNode sessions = store.readSessionsArray();
                String id = session.get("id").asText();
                boolean replaced = false;
                for (int i = 0; i < sessions.size(); i++) {
                    if (id.equals(sessions.get(i).path("id").asText())) {
                        sessions.set(i, session); replaced = true; break;
                    }
                }
                if (!replaced) sessions.insert(0, session);
                store.writeJson(WbStore.SESSIONS_FILE, sessions);
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("session", store.mapper.readValue(store.mapper.writeValueAsString(session), Map.class));
            return store.mapper.writeValueAsString(result);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    public String delete(JsonNode root) {
        try {
            String id = store.text(root, "id");
            if (id == null) return store.error("缺少 id");
            synchronized (WbStore.SESSION_LOCK) {
                ArrayNode sessions = store.readSessionsArray();
                ArrayNode kept = store.mapper.createArrayNode();
                for (JsonNode s : sessions) if (!id.equals(s.path("id").asText())) kept.add(s);
                store.writeJson(WbStore.SESSIONS_FILE, kept);
            }
            return store.ok(null);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    public String rename(JsonNode root) {
        try {
            String id = store.text(root, "id");
            String title = store.text(root, "title");
            if (id == null || title == null) return store.error("缺少 id 或 title");
            synchronized (WbStore.SESSION_LOCK) {
                ArrayNode sessions = store.readSessionsArray();
                for (JsonNode s : sessions) {
                    if (id.equals(s.path("id").asText())) {
                        ((ObjectNode) s).put("title", title);
                        ((ObjectNode) s).put("updatedAt", System.currentTimeMillis());
                    }
                }
                store.writeJson(WbStore.SESSIONS_FILE, sessions);
            }
            return store.ok(null);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    public String list() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("sessions", store.readSessions());
        return com.omni.framework.util.JsonUtil.toJson(result);
    }
}
