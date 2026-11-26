package com.omni.business.assistance.diskmanager.service;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 路径安全边界：磁盘管理工具的"保险丝"。
 * <p>原则：
 * 1) 所有外部传入路径必须规范化为绝对路径并做越界校验；
 * 2) 系统关键目录、用户个人目录根目录、项目自身目录禁止作为删除目标；
 * 3) 删除一律进隔离区（可恢复），不做物理删除；
 * 4) 批量操作有数量上限。</p>
 * <p>注意：这是工具类而非 Spring Bean，全部为静态方法。</p>
 */
public final class PathSafety {

    /** 单次批量删除/下载的最大条目数 */
    public static final int MAX_BATCH = 100;

    /** 隔离区目录名（位于项目 tmp 下） */
    public static final String TRASH_DIR_NAME = ".diskmanager-trash";

    private PathSafety() {}

    /** 规范化绝对路径（不要求存在） */
    public static Path normalize(String raw) {
        if (raw == null || raw.trim().isEmpty()) throw new IllegalArgumentException("路径为空");
        return Paths.get(raw.trim()).toAbsolutePath().normalize();
    }

    /**
     * 校验路径位于给定磁盘根之内，防越界。
     * @return 规范化后的绝对路径
     */
    public static Path withinRoot(String rootType, String path) {
        String raw = rootType == null ? "" : rootType;
        if (!raw.startsWith("disk:")) throw new SecurityException("非法磁盘根: " + rootType);
        String rootRaw = raw.substring(5);
        Path root = Paths.get(rootRaw).toAbsolutePath().normalize();
        boolean isRoot = false;
        File[] roots = File.listRoots();
        if (roots != null) {
            for (File r : roots) {
                if (r.toPath().toAbsolutePath().normalize().equals(root)) { isRoot = true; break; }
            }
        }
        if (!isRoot) throw new SecurityException("未授权磁盘根: " + rootRaw);
        Path target = (path == null || path.trim().isEmpty()) ? root : root.resolve(path).normalize();
        if (!target.startsWith(root)) throw new SecurityException("路径越界: " + path);
        return target;
    }

    /** 直接对绝对路径做根目录合法性校验（操作文件时用） */
    public static Path safeAbsolute(String raw) {
        Path p = normalize(raw);
        File[] roots = File.listRoots();
        boolean underRoot = false;
        if (roots != null) {
            for (File r : roots) {
                if (p.startsWith(r.toPath().toAbsolutePath().normalize())) { underRoot = true; break; }
            }
        }
        if (!underRoot) throw new SecurityException("路径不在任何磁盘内: " + raw);
        return p;
    }

    /**
     * 判断是否受保护、禁止删除的路径。
     * 系统目录、用户个人目录根、项目自身、隔离区自身一律禁止。
     */
    public static String protectedReason(Path p) {
        String s = p.toString();
        String lower = s.toLowerCase(Locale.ROOT);
        // 磁盘根本身
        File[] roots = File.listRoots();
        if (roots != null) {
            for (File r : roots) {
                if (p.equals(r.toPath().toAbsolutePath().normalize())) return "磁盘根目录禁止删除";
            }
        }
        // Windows 系统关键目录
        String[] windowsForbidden = {
            "windows", "program files", "program files (x86)", "programdata",
            "system volume information", "$recycle.bin", "recovery", "boot",
            "perflogs", "documents and settings"
        };
        for (String seg : windowsForbidden) {
            if (lower.contains("\\" + seg + "\\") || lower.endsWith("\\" + seg)
                    || lower.contains("/" + seg + "/") || lower.endsWith("/" + seg)) {
                return "系统目录禁止删除: " + seg;
            }
        }
        // 用户个人目录根（Desktop/Downloads/Documents/Home 本身）
        String home = System.getProperty("user.home", "").replace('\\', '/').toLowerCase(Locale.ROOT);
        String now = s.replace('\\', '/').toLowerCase(Locale.ROOT);
        String[] personal = {"/desktop", "/downloads", "/documents", "/pictures", "/music", "/videos"};
        if (!home.isEmpty() && now.equals(home)) return "用户主目录禁止删除";
        for (String pd : personal) {
            if (!home.isEmpty() && now.equals(home + pd)) return "个人目录根禁止删除: " + pd;
        }
        // 项目自身与隔离区
        String project = Paths.get(System.getProperty("user.dir", "")).toAbsolutePath().normalize().toString();
        if (s.equals(project) || s.startsWith(project + File.separator)) return "项目目录禁止删除";
        if (lower.contains(TRASH_DIR_NAME.toLowerCase(Locale.ROOT))) return "隔离区禁止删除";
        return null;
    }

    /** 校验批量大小 */
    public static void checkBatch(int size) {
        if (size <= 0) throw new IllegalArgumentException("没有选中任何条目");
        if (size > MAX_BATCH) throw new IllegalArgumentException("单次最多处理 " + MAX_BATCH + " 项，当前 " + size);
    }

    /** 隔离区根目录：项目 tmp/.diskmanager-trash */
    public static Path trashRoot() {
        Path project = Paths.get(System.getProperty("user.dir", "")).toAbsolutePath().normalize();
        return project.resolve("tmp").resolve(TRASH_DIR_NAME);
    }

    /** 文件分类 */
    public static String categoryOf(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String ext = dot > 0 ? n.substring(dot + 1) : "";
        if (matches(ext, "doc docx pdf xls xlsx ppt pptx txt md rtf odt csv epub")) return "文档";
        if (matches(ext, "jpg jpeg png gif bmp webp svg ico tif tiff heic")) return "图片";
        if (matches(ext, "mp4 avi mkv mov wmv flv webm m4v rmvb")) return "视频";
        if (matches(ext, "mp3 wav flac aac ogg m4a wma")) return "音频";
        if (matches(ext, "zip rar 7z tar gz bz2 xz iso")) return "压缩包";
        if (matches(ext, "exe msi bat cmd sh dll so appdmg apk deb rpm")) return "程序";
        if (matches(ext, "java py js ts html css c cpp h hpp cs go rs php rb sql json xml yml yaml properties")) return "代码";
        if (matches(ext, "class jar war ear pyc obj o a lib pdb")) return "编译产物";
        return "其它";
    }

    /** 扩展名是否命中（空格分隔列表） */
    public static boolean matches(String ext, String list) {
        if (ext == null || ext.isEmpty()) return false;
        for (String e : list.split("\\s+")) {
            if (e.equalsIgnoreCase(ext)) return true;
        }
        return false;
    }

    /** 疑似垃圾文件判定：命名规则 + 扩展名 + 临时目录 */
    public static String garbageReason(Path p) {
        String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
        String full = p.toString().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (name.startsWith("~$")) return "Office 临时文件";
        if (name.equals("thumbs.db") || name.equals(".ds_store") || name.equals("desktop.ini")) return "系统缩略图/配置文件";
        if (matches(extOf(name), "tmp temp log bak old dmp swp swo") && !full.contains("/node_modules/")) return "临时/备份/日志文件";
        if (name.endsWith(".crdownload") || name.endsWith(".part") || name.endsWith(".downloading")) return "未完成下载";
        if (full.contains("/temp/") || full.contains("/tmp/") || full.contains("/cache/")
                || full.contains("/appdata/local/temp/")) return "临时目录内文件";
        return null;
    }

    public static String extOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && dot < name.length() - 1 ? name.substring(dot + 1) : "";
    }

    /** 人类可读容量 */
    public static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    /** 收集待删除路径（去重、校验数量、拦截受保护路径） */
    public static List<Path> collectPaths(List<String> rawPaths) {
        return collect(rawPaths, true);
    }

    /**
     * 收集只读路径（下载用）：只校验磁盘范围与批量上限，不做“禁止删除”拦截。
     * <p>下载是只读操作，允许读取系统目录/项目目录中的文件。</p>
     */
    public static List<Path> collectReadablePaths(List<String> rawPaths) {
        return collect(rawPaths, false);
    }

    private static List<Path> collect(List<String> rawPaths, boolean forDelete) {
        if (rawPaths == null) throw new IllegalArgumentException("缺少 paths");
        checkBatch(rawPaths.size());
        List<Path> out = new ArrayList<>();
        for (String raw : rawPaths) {
            Path p = safeAbsolute(raw);
            if (forDelete) {
                String reason = protectedReason(p);
                if (reason != null) throw new SecurityException("禁止删除 " + raw + "：" + reason);
            }
            if (!out.contains(p)) out.add(p);
        }
        return out;
    }
}
