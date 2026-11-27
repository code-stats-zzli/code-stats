package com.omni.business.assistance.workbench.project.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.business.assistance.directory.service.DirectoryService;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * 项目功能域：项目 CRUD、磁盘驱动/目录浏览、会话按项目分组持久化。
 *
 * <p>项目元信息存 {@code resources/agent/workbench/projects.json}：
 * <pre>{"projects":[{"id","name","path","shortName","createdAt","updatedAt"}]}</pre>
 * 会话按项目分组：每个项目独立文件 {@code sessions-{projectId}.json}，避免会话互相混聚。
 */
@Service
public class WorkbenchProjectService {

    @Autowired private WbStore store;
    @Autowired private DirectoryService directoryService;

    // ==================== 项目 CRUD ====================

    public List<Map<String, Object>> listProjects() {
        List<Map<String, Object>> list = readProjects();
        if (list.isEmpty()) ensureDefaultProject();
        return readProjects();
    }

    /** 无项目时自动注册当前工作目录为默认项目 */
    public Map<String, Object> ensureDefaultProject() {
        String cwd = System.getProperty("user.dir");
        if (cwd == null) return null;
        // 已存在同路径项目则不重复
        for (Map<String, Object> p : readProjects()) {
            String path = String.valueOf(p.get("path") == null ? "" : p.get("path"));
            if (path.replace('\\', '/').equals(cwd.replace('\\', '/'))) return p;
        }
        return addProject(cwd, null);
    }

    /** 新增项目：校验目录存在（磁盘验证），同路径查重，生成 id 后写入 projects.json */
    public Map<String, Object> addProject(String path, String name) {
        if (path == null || path.trim().isEmpty()) throw new IllegalArgumentException("缺少 path 参数");
        String norm = path.trim().replace('\\', '/').replaceAll("/+$", "");
        Path p = Paths.get(norm);
        // 磁盘验证：目录必须存在且可读
        if (!Files.isDirectory(p)) throw new IllegalArgumentException("目录不存在或不可访问: " + norm);
        if (!Files.isReadable(p)) throw new IllegalArgumentException("目录不可读: " + norm);

        // 同路径查重：已存在则直接返回（不重复添加）
        for (Map<String, Object> existing : readProjects()) {
            String ep = String.valueOf(existing.get("path") == null ? "" : existing.get("path"));
            if (ep.replace('\\', '/').equals(norm)) {
                return existing;
            }
        }

        // 简名 = 最后一级目录
        String shortName = p.getFileName() == null ? norm : p.getFileName().toString();
        if (shortName.isEmpty()) shortName = norm;
        String finalName = (name == null || name.trim().isEmpty()) ? shortName : name.trim();

        String id = "p-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        synchronized (WbStore.PROJECT_LOCK) {
            ArrayNode projects = readProjectsNode();
            ObjectNode project = projects.addObject();
            project.put("id", id);
            project.put("name", finalName);
            project.put("path", norm);
            project.put("shortName", shortName);
            project.put("createdAt", System.currentTimeMillis());
            project.put("updatedAt", System.currentTimeMillis());
            writeProjects(projects);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("name", finalName);
        out.put("path", norm);
        out.put("shortName", shortName);
        return out;
    }

    public boolean removeProject(String id) {
        if (id == null) return false;
        synchronized (WbStore.PROJECT_LOCK) {
            ArrayNode projects = readProjectsNode();
            boolean removed = false;
            for (int i = projects.size() - 1; i >= 0; i--) {
                if (id.equals(projects.get(i).path("id").asText())) {
                    projects.remove(i);
                    removed = true;
                }
            }
            if (!removed) return false;
            writeProjects(projects);
            // 删除该项目的会话文件
            try {
                Path f = store.DATA_DIR.resolve("sessions-" + id + ".json");
                if (Files.exists(f)) Files.deleteIfExists(f);
            } catch (Exception ignored) {}
        }
        return true;
    }

    // ==================== 磁盘浏览 ====================

    public List<Map<String, Object>> listDrives() {
        try {
            return directoryService.listSystemRoots();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /** 列举任意绝对目录（system 模式；path 空 → 返回磁盘根） */
    public List<Map<String, Object>> listDir(String path) {
        try {
            return directoryService.listDirectory(DirectoryService.ROOT_TYPE_SYSTEM,
                    path == null ? "" : path.trim());
        } catch (Exception e) {
            List<Map<String, Object>> err = new ArrayList<>();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("error", e.getMessage());
            m.put("path", path);
            err.add(m);
            return err;
        }
    }

    // ==================== 会话分组持久化 ====================

    /** 读取某项目的会话列表（不存在返回空） */
    public List<Map<String, Object>> listProjectSessions(String projectId) {
        ArrayNode arr = readProjectSessionsNode(projectId);
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            for (JsonNode s : arr) {
                list.add(store.mapper.readValue(store.mapper.writeValueAsString(s), Map.class));
            }
        } catch (Exception ignored) {}
        return list;
    }

    public ArrayNode readProjectSessionsNode(String projectId) {
        try {
            Path f = projectSessionsFile(projectId);
            if (f != null && Files.exists(f)) {
                JsonNode n = store.mapper.readTree(Files.readAllBytes(f));
                if (n != null && n.isArray()) return (ArrayNode) n;
            }
        } catch (Exception ignored) {}
        return store.mapper.createArrayNode();
    }

    public void writeProjectSessions(String projectId, ArrayNode sessions) {
        try {
            Path f = projectSessionsFile(projectId);
            if (f == null) throw new IllegalStateException("项目不存在: " + projectId);
            if (!Files.exists(f.getParent())) Files.createDirectories(f.getParent());
            Files.write(f, store.mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(sessions));
        } catch (Exception e) {
            throw new IllegalStateException("会话持久化失败: " + e.getMessage());
        }
    }

    /** 项目会话文件路径；项目不存在返回 null（会话不能挂在未知项目下） */
    public Path projectSessionsFile(String projectId) {
        if (projectId == null) return null;
        boolean exists = false;
        for (JsonNode pr : readProjectsNode()) {
            if (projectId.equals(pr.path("id").asText())) { exists = true; break; }
        }
        if (!exists) return null;
        return store.DATA_DIR.resolve("sessions-" + projectId + ".json");
    }

    // ==================== 内部 ====================

    private List<Map<String, Object>> readProjects() {
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            for (JsonNode s : readProjectsNode()) {
                list.add(store.mapper.readValue(store.mapper.writeValueAsString(s), Map.class));
            }
        } catch (Exception ignored) {}
        return list;
    }

    private ArrayNode readProjectsNode() {
        try {
            if (Files.exists(WbStore.PROJECTS_FILE)) {
                JsonNode n = store.mapper.readTree(Files.readAllBytes(WbStore.PROJECTS_FILE));
                if (n != null && n.has("projects") && n.get("projects").isArray()) {
                    return (ArrayNode) n.get("projects");
                }
            } else {
                if (!Files.exists(WbStore.DATA_DIR)) Files.createDirectories(WbStore.DATA_DIR);
            }
        } catch (Exception ignored) {}
        return store.mapper.createArrayNode();
    }

    private void writeProjects(ArrayNode projects) {
        try {
            if (!Files.exists(WbStore.DATA_DIR)) Files.createDirectories(WbStore.DATA_DIR);
            ObjectNode root = store.mapper.createObjectNode();
            root.set("projects", projects);
            Files.write(WbStore.PROJECTS_FILE,
                    store.mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(root));
        } catch (Exception e) {
            throw new IllegalStateException("项目持久化失败: " + e.getMessage());
        }
    }
}
