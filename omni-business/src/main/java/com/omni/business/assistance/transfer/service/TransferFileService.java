package com.omni.business.assistance.transfer.service;

import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 工作目录文件清单：按目录列出文件，并按上传规则筛选待上传文件。
 */
@Service
public class TransferFileService {

    private static final int MAX_FILES_PER_DIR = 1500;
    private static final int LIST_DEPTH = 4;

    @Autowired
    private TransferConfigService configService;
    @Autowired
    private TransferConfigStore configStore;

    /** 列出全部工作目录及文件（旧入口：单配置） */
    public Map<String, Object> list() {
        return listOf(configService.get().workDirs);
    }

    /** 按 configId 列目录；未传时兼容旧单配置 */
    public Map<String, Object> list(String configId) {
        if (configId != null && !configId.trim().isEmpty()) {
            TransferConfig cfg = configStore.get(configId.trim());
            if (cfg == null) {
                Map<String, Object> resp = new LinkedHashMap<>();
                resp.put("success", false);
                resp.put("error", "配置不存在: " + configId);
                resp.put("dirs", new ArrayList<>());
                return resp;
            }
            return listOf(cfg.workDirs);
        }
        return list();
    }

    private Map<String, Object> listOf(List<String> workDirsRaw) {
        List<Map<String, Object>> dirs = new ArrayList<>();
        long totalFiles = 0, totalSize = 0;
        for (String raw : workDirsRaw == null ? Collections.<String>emptyList() : workDirsRaw) {
            Path dir = configService.resolve(raw);
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("configured", raw);
            d.put("path", dir.toString());
            boolean exists = Files.isDirectory(dir);
            d.put("exists", exists);
            List<Map<String, Object>> files = new ArrayList<>();
            long size = 0;
            boolean truncated = false;
            if (exists) {
                List<Path> found = new ArrayList<>();
                try {
                    Files.walkFileTree(dir, EnumSet.noneOf(FileVisitOption.class), LIST_DEPTH, new SimpleFileVisitor<Path>() {
                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            if (attrs.isRegularFile() && !isHidden(file)) {
                                found.add(file);
                                if (found.size() >= MAX_FILES_PER_DIR) return FileVisitResult.TERMINATE;
                            }
                            return FileVisitResult.CONTINUE;
                        }
                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException exc) {
                            return FileVisitResult.CONTINUE;
                        }
                    });
                } catch (IOException ignored) {
                }
                truncated = found.size() >= MAX_FILES_PER_DIR;
                found.sort((a, b) -> Long.compare(lastModified(b), lastModified(a)));
                for (Path p : found) {
                    long s = sizeOf(p);
                    size += s;
                    Map<String, Object> f = new LinkedHashMap<>();
                    f.put("name", p.getFileName().toString());
                    f.put("relPath", dir.relativize(p).toString().replace('\\', '/'));
                    f.put("path", p.toString());
                    f.put("size", s);
                    f.put("modified", lastModified(p));
                    files.add(f);
                }
            }
            d.put("fileCount", files.size());
            d.put("totalSize", size);
            d.put("truncated", truncated);
            d.put("files", files);
            dirs.add(d);
            totalFiles += files.size();
            totalSize += size;
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("dirs", dirs);
        resp.put("totalFiles", totalFiles);
        resp.put("totalSize", totalSize);
        return resp;
    }

    /** 待上传文件（旧入口：单配置工作目录） */
    public List<Path> collectForUpload(TransferConfig.Upload upload) {
        return collectForUpload(upload, configService.get().workDirs);
    }

    /** 待上传文件：严格使用传入配置自己的工作目录，避免跨配置串目录 */
    public List<Path> collectForUpload(TransferConfig.Upload upload, List<String> workDirsRaw) {
        LinkedHashSet<Path> result = new LinkedHashSet<>();
        List<Path> workDirs = new ArrayList<>();
        if (workDirsRaw != null) {
            for (String raw : workDirsRaw) {
                Path p = configService.resolve(raw);
                if (Files.isDirectory(p) && !workDirs.contains(p)) workDirs.add(p);
            }
        }
        if (workDirs.isEmpty()) return new ArrayList<>();
        if (upload.rules == null || upload.rules.isEmpty()) return new ArrayList<>();
        for (TransferConfig.Rule rule : upload.rules) {
            if (rule == null || !rule.enabled) continue;
            List<Path> roots = new ArrayList<>();
            String rawDir = rule.dir == null ? "" : rule.dir.trim();
            Path direct = rawDir.isEmpty() ? null : configService.resolve(rawDir);
            if (direct != null && Files.isDirectory(direct)) {
                roots.add(direct);
            } else if (direct == null) {
                roots.addAll(workDirs);
            } else {
                // 相对目录：在每个工作目录下找同名子目录
                for (Path w : workDirs) {
                    Path sub = w.resolve(rawDir).normalize();
                    if (Files.isDirectory(sub)) roots.add(sub);
                }
            }
            Pattern pattern = buildPattern(rule.patterns);
            for (Path root : roots) {
                collect(root, rule.recursive, pattern, result);
                if (result.size() >= 3000) return new ArrayList<>(result);
            }
        }
        return new ArrayList<>(result);
    }

    /** 文件指纹：大小 + 修改时间 */
    public String fingerprint(Path p) {
        return sizeOf(p) + "|" + lastModified(p);
    }

    private void collect(Path root, boolean recursive, Pattern pattern, Set<Path> out) {
        try {
            if (!recursive) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
                    for (Path p : ds) {
                        if (Files.isRegularFile(p) && !isHidden(p)
                                && (pattern == null || pattern.matcher(p.getFileName().toString()).matches())) {
                            out.add(p.toAbsolutePath().normalize());
                        }
                    }
                }
                return;
            }
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile() && !isHidden(file)
                            && (pattern == null || pattern.matcher(file.getFileName().toString()).matches())) {
                        out.add(file.toAbsolutePath().normalize());
                        if (out.size() >= 3000) return FileVisitResult.TERMINATE;
                    }
                    return FileVisitResult.CONTINUE;
                }
                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
        }
    }

    /** 通配符转正则；支持逗号分隔多个，* 匹配全部 */
    private Pattern buildPattern(String patterns) {
        if (patterns == null || patterns.trim().isEmpty() || "*".equals(patterns.trim())) return null;
        StringBuilder sb = new StringBuilder();
        for (String part : patterns.split("[,，;；\\s]+")) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append('|');
            StringBuilder one = new StringBuilder();
            for (char c : part.toCharArray()) {
                if (c == '*') one.append(".*");
                else if (c == '?') one.append('.');
                else one.append(Pattern.quote(String.valueOf(c)));
            }
            sb.append(one);
        }
        return sb.length() == 0 ? null : Pattern.compile("(?i)^(?:" + sb + ")$");
    }

    private boolean isHidden(Path p) {
        try {
            return Files.isHidden(p);
        } catch (IOException e) {
            return p.getFileName().toString().startsWith(".");
        }
    }

    private long sizeOf(Path p) {
        try { return Files.size(p); } catch (IOException e) { return 0; }
    }

    private long lastModified(Path p) {
        try { return Files.getLastModifiedTime(p).toMillis(); } catch (IOException e) { return 0; }
    }
}
