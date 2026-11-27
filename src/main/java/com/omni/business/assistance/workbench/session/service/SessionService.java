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
    @Autowired
    private com.omni.business.assistance.workbench.project.service.WorkbenchProjectService projectService;

    public String save(JsonNode root) {
        try {
            JsonNode sessionNode = root.get("session");
            if (sessionNode == null || !sessionNode.isObject()) return store.error("缺少 session 对象");

            ObjectNode session = ((ObjectNode) sessionNode).deepCopy();
            long now = System.currentTimeMillis();
            // ★ 项目归属：session 必须挂在某个项目下（前端带 projectId）
            String projectId = session.path("projectId").asText("");
            if (projectId.isEmpty()) return store.error("缺少 projectId（会话需挂在项目下）");
            if (projectService == null) return store.error("项目服务不可用");
            if (projectService.projectSessionsFile(projectId) == null) {
                return store.error("项目不存在: " + projectId);
            }
            if (!session.has("id") || session.get("id").asText().isEmpty()) {
                session.put("id", "s-" + now + "-" + (int) (Math.random() * 900 + 100));
            }
            if (!session.has("createdAt") || session.get("createdAt").asLong() <= 0) session.put("createdAt", now);
            session.put("updatedAt", now);
            if (!session.has("title") || session.get("title").asText().trim().isEmpty()) {
                session.put("title", store.deriveTitle(session));
            }

            synchronized (WbStore.SESSION_LOCK) {
                ArrayNode sessions = projectService.readProjectSessionsNode(projectId);
                String id = session.get("id").asText();
                boolean replaced = false;
                for (int i = 0; i < sessions.size(); i++) {
                    if (id.equals(sessions.get(i).path("id").asText())) {
                        sessions.set(i, session); replaced = true; break;
                    }
                }
                if (!replaced) sessions.insert(0, session);
                projectService.writeProjectSessions(projectId, sessions);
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
            String projectId = store.text(root, "projectId");
            if (id == null) return store.error("缺少 id");
            if (projectId == null || projectService == null) return store.error("缺少 projectId");
            synchronized (WbStore.SESSION_LOCK) {
                ArrayNode sessions = projectService.readProjectSessionsNode(projectId);
                ArrayNode kept = store.mapper.createArrayNode();
                for (JsonNode s : sessions) if (!id.equals(s.path("id").asText())) kept.add(s);
                projectService.writeProjectSessions(projectId, kept);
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
            String projectId = store.text(root, "projectId");
            if (id == null || title == null) return store.error("缺少 id 或 title");
            if (projectId == null || projectService == null) return store.error("缺少 projectId");
            synchronized (WbStore.SESSION_LOCK) {
                ArrayNode sessions = projectService.readProjectSessionsNode(projectId);
                for (JsonNode s : sessions) {
                    if (id.equals(s.path("id").asText())) {
                        ((ObjectNode) s).put("title", title);
                        ((ObjectNode) s).put("updatedAt", System.currentTimeMillis());
                    }
                }
                projectService.writeProjectSessions(projectId, sessions);
            }
            return store.ok(null);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    public String list() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        // 按 projectId 过滤：未指定 projectId 返回空（前端按项目拉取）
        String projectId = com.omni.framework.spring.mvc.RequestContextHolder.getRequest() == null
                ? null : com.omni.framework.spring.mvc.RequestContextHolder.getRequest().getParameter("projectId");
        List<Map<String, Object>> sessions = new java.util.ArrayList<>();
        if (projectId != null && projectService != null) {
            sessions = projectService.listProjectSessions(projectId);
        }
        result.put("sessions", sessions);
        return com.omni.framework.util.JsonUtil.toJson(result);
    }
}
