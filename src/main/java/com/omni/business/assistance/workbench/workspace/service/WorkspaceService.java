package com.omni.business.assistance.workbench.workspace.service;

import com.omni.business.assistance.sys.model.RemoteFile;
import com.omni.business.assistance.sys.service.SshConnectionService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工作区目录服务：为「项目 / 对话 / 开发」三处入口提供统一的服务器目录树。
 *
 * <p>统一抽象：source = "local" 表示后端所在服务器；source = "ssh:&lt;id&gt;" 表示已配置的 SSH 服务器。
 * 两者返回完全一致的节点结构，前端目录树选择器不需要区分来源。</p>
 */
@Service
public class WorkspaceService {

    /** 目录列举时忽略的噪声目录（仅本地） */
    private static final List<String> IGNORED = Arrays.asList(
            ".git", "node_modules", "target", "build", "dist", ".idea", ".gradle", "__pycache__"
    );

    @Autowired private SshConnectionService sshService;

    /** 可用根节点：本地磁盘驱动器 + 当前项目目录 + 用户主目录 + 已配置 SSH 服务器 */
    public Map<String, Object> roots() {
        List<Map<String, Object>> locals = new ArrayList<>();
        String projectRoot = normalize(System.getProperty("user.dir"));
        String home = normalize(System.getProperty("user.home"));

        locals.add(root("项目目录", projectRoot, "project"));
        if (home != null && !home.equals(projectRoot)) locals.add(root("用户主目录", home, "home"));

        try {
            File[] roots = File.listRoots();
            if (roots != null) {
                for (File f : roots) {
                    String p = normalize(f.getAbsolutePath());
                    if (p != null) locals.add(root("磁盘 " + p.replace("\\", ""), p, "disk"));
                }
            }
        } catch (Exception ignored) {}

        List<Map<String, Object>> remotes = new ArrayList<>();
        try {
            for (Object o : sshService.list()) {
                com.omni.business.assistance.sys.model.SshConnection c =
                        (com.omni.business.assistance.sys.model.SshConnection) o;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getId());
                m.put("name", c.getName() == null || c.getName().isEmpty()
                        ? ((c.getUsername() == null ? "" : c.getUsername()) + "@" + (c.getHost() == null ? "" : c.getHost()))
                        : c.getName());
                m.put("host", c.getHost());
                m.put("osType", c.getOsType());
                m.put("hasPassword", c.isHasPassword());
                m.put("hasKeyPath", c.isHasKeyPath());
                remotes.add(m);
            }
        } catch (Exception ignored) {}

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("projectRoot", projectRoot);
        result.put("home", home);
        result.put("local", locals);
        result.put("ssh", remotes);
        result.put("separator", File.separator);
        return result;
    }

    private Map<String, Object> root(String label, String path, String kind) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("label", label);
        m.put("path", path);
        m.put("kind", kind);
        return m;
    }

    /**
     * 列举目录。
     *
     * @param source local / ssh:&lt;id&gt;
     * @param path   目标路径；为空时取默认根（本地=项目目录，SSH=用户主目录）
     */
    public Map<String, Object> list(String source, String path) throws Exception {
        String src = (source == null || source.trim().isEmpty()) ? "local" : source.trim();
        if (src.startsWith("ssh:")) {
            return listRemote(src.substring(4), path == null ? "" : path.trim());
        }
        return listLocal(path == null ? "" : path.trim());
    }

    // ==================== 本地 ====================

    private Map<String, Object> listLocal(String path) {
        String target = path;
        if (target.isEmpty()) target = normalize(System.getProperty("user.dir"));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("source", "local");
        result.put("path", target);

        File dir = new File(target);
        if (!dir.exists() || !dir.isDirectory()) {
            result.put("success", false);
            result.put("error", "目录不存在或不可访问：" + target);
            result.put("items", new ArrayList<>());
            return result;
        }

        File[] files = dir.listFiles();
        List<Map<String, Object>> items = new ArrayList<>();
        if (files != null) {
            Arrays.sort(files, Comparator
                    .comparing((File f) -> !f.isDirectory())
                    .thenComparing(f -> f.getName().toLowerCase()));
            for (File f : files) {
                boolean isDir = f.isDirectory();
                if (isDir && IGNORED.contains(f.getName())) continue;
                Map<String, Object> node = new LinkedHashMap<>();
                node.put("name", f.getName().isEmpty() ? f.getAbsolutePath() : f.getName());
                node.put("path", normalize(f.getAbsolutePath()));
                node.put("directory", isDir);
                node.put("size", isDir ? 0 : f.length());
                node.put("modified", f.lastModified());
                node.put("hidden", f.isHidden());
                items.add(node);
            }
        }
        result.put("items", items);
        result.put("parent", normalize(dir.getParent()));
        result.put("isRoot", dir.getParent() == null);
        result.put("separator", File.separator);
        return result;
    }

    // ==================== SSH ====================

    private Map<String, Object> listRemote(String id, String path) throws Exception {
        if (id == null || id.isEmpty()) throw new IllegalArgumentException("缺少 SSH 连接 id");
        String target = path;
        if (target.isEmpty()) target = ".";

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("source", "ssh:" + id);
        result.put("path", target);

        List<RemoteFile> list = sshService.listDir(id, target);
        List<Map<String, Object>> items = new ArrayList<>();
        if (list != null) {
            for (RemoteFile rf : list) {
                Map<String, Object> node = new LinkedHashMap<>();
                node.put("name", rf.getName());
                node.put("path", rf.getPath());
                node.put("directory", rf.isDirectory());
                node.put("size", rf.getSize());
                node.put("modified", rf.getModified());
                node.put("permissions", rf.getPermissions());
                node.put("hidden", false);
                items.add(node);
            }
        }
        result.put("items", items);
        result.put("parent", parentOf(target, true));
        result.put("isRoot", "/".equals(target) || ".".equals(target) || "\\".equals(target)
                || target.matches("^[A-Za-z]:[\\\\/]?$"));
        result.put("separator", "/");
        return result;
    }

    /** 远程路径的父目录（同时兼容 / 与 \\） */
    private String parentOf(String path, boolean remote) {
        if (path == null || path.isEmpty()) return null;
        String p = path;
        if (p.length() > 1 && (p.endsWith("/") || p.endsWith("\\"))) p = p.substring(0, p.length() - 1);
        if ("/".equals(p) || "\\".equals(p) || p.matches("^[A-Za-z]:$") || ".".equals(p)) return null;
        int idx = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        if (idx < 0) return remote ? "/" : null;
        if (idx == 0) return "/";
        String parent = p.substring(0, idx);
        if (parent.matches("^[A-Za-z]:$")) return parent + (remote ? "/" : "\\");
        return parent;
    }

    private String normalize(String p) {
        if (p == null) return null;
        return p.replace('\\', '/');
    }
}
