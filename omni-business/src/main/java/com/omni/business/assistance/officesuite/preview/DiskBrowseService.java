package com.omni.business.assistance.officesuite.preview;

import com.omni.common.util.FileUtils;
import com.omni.framework.spring.annotation.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 磁盘浏览服务：让文档预览可以跨整个文件系统（所有磁盘）浏览与读取。
 * <p>与 DirectoryService 隔离：DirectoryService 锁定在项目工作目录内，供文件管理使用；
 * 本服务专供预览，root 是真实磁盘根（File.listRoots），子路径通过
 * FileUtils.resolveSafePath 校验不越出该磁盘根，避免访问越界。</p>
 */
@Service
public class DiskBrowseService {

    /** 列出本机所有磁盘根（Windows 盘符 / Linux 挂载点） */
    public List<Map<String, Object>> listRoots() {
        List<Map<String, Object>> list = new ArrayList<>();
        File[] roots = File.listRoots();
        if (roots == null) return list;
        for (File root : roots) {
            String abs = root.getAbsolutePath();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", abs);
            m.put("path", "");
            m.put("rootType", "disk:" + abs);
            m.put("type", "directory");
            m.put("hasChildren", true);
            m.put("totalSpace", root.getTotalSpace());
            m.put("usableSpace", root.getUsableSpace());
            list.add(m);
        }
        return list;
    }

    /**
     * 解析并校验磁盘根：必须是一个已存在的磁盘根目录，防止 rootType 被篡改成任意路径。
     * 同时兼容前端传 "C:\"、"C:/"、"C:" 三种写法。
     */
    public Path resolveDiskRoot(String rootType) {
        if (rootType == null || !rootType.startsWith("disk:")) {
            throw new SecurityException("非法磁盘根类型: " + rootType);
        }
        String raw = rootType.substring(5);
        if (raw.trim().isEmpty()) throw new SecurityException("磁盘根为空");
        Path candidate = Paths.get(raw).toAbsolutePath().normalize();
        // 必须是真实存在的磁盘根之一
        File[] roots = File.listRoots();
        if (roots != null) {
            for (File root : roots) {
                Path rp = root.toPath().toAbsolutePath().normalize();
                if (rp.equals(candidate)) return rp;
            }
        }
        throw new SecurityException("未授权的磁盘根: " + raw);
    }

    /**
     * 读取磁盘目录树节点，path 为相对磁盘根的路径。
     * <p>磁盘根下存在大量无权限的系统目录（如 C:\Documents and Settings、
     * D:\Config.Msi），FileUtils.getTreeNode 的 isDirectoryEmpty 会因访问被拒
     * 抛异常导致整棵树失败。此处实现容错版：跳过无权限/异常的子项，保证可用目录正常展示。</p>
     */
    public Map<String, Object> tree(String rootType, String path, boolean includeChildren) throws IOException {
        Path root = resolveDiskRoot(rootType);
        Path target = FileUtils.resolveSafePath(root, path);
        Map<String, Object> node = new LinkedHashMap<>();
        boolean isDir = Files.isDirectory(target);
        node.put("name", target.equals(root) ? root.toString() : String.valueOf(target.getFileName()));
        node.put("path", relPath(root, target));
        node.put("type", isDir ? "directory" : "file");
        node.put("hasChildren", isDir && hasChildrenSafe(target));

        List<Map<String, Object>> children = new ArrayList<>();
        if (includeChildren && isDir) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(target)) {
                for (Path child : stream) {
                    Map<String, Object> c = safeChild(root, child);
                    if (c != null) children.add(c);
                }
            } catch (IOException e) {
                // 目录本身不可读，返回空children，不中断
            }
            children.sort((a, b) -> {
                String ta = (String) a.get("type"), tb = (String) b.get("type");
                if (!ta.equals(tb)) return ta.equals("directory") ? -1 : 1;
                return ((String) a.get("name")).compareToIgnoreCase((String) b.get("name"));
            });
        }
        node.put("children", children);
        return node;
    }

    /** 构造单个子节点信息；访问被拒/异常时返回 null 跳过 */
    private Map<String, Object> safeChild(Path root, Path child) {
        try {
            boolean dir = Files.isDirectory(child);
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("name", String.valueOf(child.getFileName()));
            c.put("path", relPath(root, child));
            c.put("type", dir ? "directory" : "file");
            c.put("hasChildren", dir && hasChildrenSafe(child));
            c.put("expanded", false);
            return c;
        } catch (Exception e) {
            return null; // 跳过无权限项
        }
    }

    /** 判断非空目录（容错：无权限视为空） */
    private boolean hasChildrenSafe(Path dir) {
        if (!Files.isDirectory(dir)) return false;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            return stream.iterator().hasNext();
        } catch (Exception e) {
            return false;
        }
    }

    /** 计算相对 root 的路径，统一用 / 分隔 */
    private String relPath(Path root, Path target) {
        String rel = root.relativize(target).toString().replace('\\', '/');
        return "".equals(rel) ? "" : rel;
    }

    /** 读取磁盘上文件字节，path 为相对磁盘根的路径 */
    public byte[] readBytes(String rootType, String path) throws IOException {
        Path root = resolveDiskRoot(rootType);
        Path target = FileUtils.resolveSafePath(root, path);
        if (!Files.isRegularFile(target)) throw new IOException("不是文件: " + target);
        return Files.readAllBytes(target);
    }
}
