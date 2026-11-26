package com.omni.business.assistance.diskmanager.service;

import com.omni.business.assistance.diskmanager.model.FileEntry;
import com.omni.framework.spring.annotation.Service;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Everything 风格的文件检索：按文件名/路径关键字跨磁盘递归查找。
 * <p>性能与健壮性约束：
 * - 单目录访问被拒不中断整体（跳过）；
 * - 全局访问条目上限 + 时间上限，防止大盘卡死；
 * - 结果数上限，按名称相关性与时间排序；
 * - 跳过系统/缓存目录，避免无意义遍历。</p>
 */
@Service
public class FileSearchService {

    /** 默认最多扫描的文件/目录条目 */
    private static final int DEFAULT_SCAN_LIMIT = 200_000;
    /** 默认时间上限（毫秒） */
    private static final long DEFAULT_TIME_LIMIT = 8_000L;
    /** 默认返回结果上限 */
    private static final int DEFAULT_RESULT_LIMIT = 500;

    /** 检索参数 */
    public static class Query {
        public String rootType;       // disk:C:\
        public String keyword = "";   // 名称/路径关键字，支持 * ? 通配
        public String ext;            // 扩展名过滤（逗号分隔）
        public Long minSize;          // 最小字节
        public Long maxSize;          // 最大字节
        public Integer resultLimit;   // 返回上限
        public Integer scanLimit;     // 扫描上限
        public Long timeLimitMs;      // 时间上限
        /** 只搜文件名(true) 还是同时匹配全路径(false) */
        public boolean nameOnly = true;
    }

    /** 执行检索 */
    public Map<String, Object> search(Query q) {
        long start = System.currentTimeMillis();
        List<FileEntry> results = new ArrayList<>();
        AtomicInteger scanned = new AtomicInteger();
        AtomicInteger skipped = new AtomicInteger();
        final boolean[] timeOut = {false};

        Path root = PathSafety.withinRoot(q.rootType, "");
        int scanLimit = q.scanLimit != null && q.scanLimit > 0 ? Math.min(q.scanLimit, 500_000) : DEFAULT_SCAN_LIMIT;
        long timeLimit = q.timeLimitMs != null && q.timeLimitMs > 0 ? Math.min(q.timeLimitMs, 30_000) : DEFAULT_TIME_LIMIT;
        int resultLimit = q.resultLimit != null && q.resultLimit > 0 ? Math.min(q.resultLimit, 2000) : DEFAULT_RESULT_LIMIT;

        Pattern namePattern = buildPattern(q.keyword, q.nameOnly);
        Set<String> extSet = parseExts(q.ext);

        try {
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (shouldSkip(dir)) return FileVisitResult.SKIP_SUBTREE;
                    if (scanned.incrementAndGet() > scanLimit || System.currentTimeMillis() - start > timeLimit) {
                        timeOut[0] = true;
                        return FileVisitResult.TERMINATE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (scanned.incrementAndGet() > scanLimit || System.currentTimeMillis() - start > timeLimit) {
                        timeOut[0] = true;
                        return FileVisitResult.TERMINATE;
                    }
                    try {
                        String name = file.getFileName().toString();
                        long size = attrs.size();
                        if (q.minSize != null && size < q.minSize) return FileVisitResult.CONTINUE;
                        if (q.maxSize != null && size > q.maxSize) return FileVisitResult.CONTINUE;
                        String ext = PathSafety.extOf(name).toLowerCase(Locale.ROOT);
                        if (!extSet.isEmpty() && !extSet.contains(ext)) return FileVisitResult.CONTINUE;
                        String matchTarget = q.nameOnly ? name : file.toString();
                        if (namePattern != null && !namePattern.matcher(matchTarget).matches()) return FileVisitResult.CONTINUE;

                        FileEntry e = new FileEntry();
                        e.setPath(file.toString());
                        e.setName(name);
                        e.setExt(ext);
                        e.setSize(size);
                        e.setModified(attrs.lastModifiedTime().toMillis());
                        e.setCategory(PathSafety.categoryOf(name));
                        results.add(e);
                        if (results.size() >= resultLimit) {
                            timeOut[0] = true; // 达到上限提前结束
                            return FileVisitResult.TERMINATE;
                        }
                    } catch (Exception ignored) {
                        skipped.incrementAndGet();
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    skipped.incrementAndGet();
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // 根不可读，返回空结果
        }

        // 排序：关键字在前匹配优先，然后按修改时间倒序
        results.sort((a, b) -> {
            if (!q.keyword.isEmpty()) {
                boolean aStart = a.getName().toLowerCase(Locale.ROOT).startsWith(q.keyword.toLowerCase(Locale.ROOT));
                boolean bStart = b.getName().toLowerCase(Locale.ROOT).startsWith(q.keyword.toLowerCase(Locale.ROOT));
                if (aStart != bStart) return aStart ? -1 : 1;
            }
            return Long.compare(b.getModified(), a.getModified());
        });

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("files", results);
        resp.put("count", results.size());
        resp.put("scanned", scanned.get());
        resp.put("skipped", skipped.get());
        resp.put("elapsedMs", System.currentTimeMillis() - start);
        resp.put("truncated", timeOut[0]);
        resp.put("root", root.toString());
        return resp;
    }

    /** 构造通配模式：无关键字返回 null；含 * ? 用通配，否则包含匹配 */
    private Pattern buildPattern(String keyword, boolean nameOnly) {
        if (keyword == null || keyword.trim().isEmpty()) return null;
        String k = keyword.trim();
        if (k.contains("*") || k.contains("?")) {
            StringBuilder sb = new StringBuilder();
            for (char c : k.toCharArray()) {
                if (c == '*') sb.append(".*");
                else if (c == '?') sb.append('.');
                else sb.append(Pattern.quote(String.valueOf(c)));
            }
            return Pattern.compile(sb.toString(), Pattern.CASE_INSENSITIVE);
        }
        String quoted = Pattern.quote(k);
        return Pattern.compile((nameOnly ? ".*" : ".*") + quoted + ".*", Pattern.CASE_INSENSITIVE);
    }

    private Set<String> parseExts(String ext) {
        Set<String> set = new HashSet<>();
        if (ext == null || ext.trim().isEmpty()) return set;
        for (String e : ext.split("[,，\\s]+")) {
            String v = e.trim().toLowerCase(Locale.ROOT);
            if (v.startsWith(".")) v = v.substring(1);
            if (!v.isEmpty()) set.add(v);
        }
        return set;
    }

    /** 跳过的系统/缓存目录 */
    private boolean shouldSkip(Path dir) {
        String s = dir.toString().replace('\\', '/').toLowerCase(Locale.ROOT);
        String name = dir.getFileName() == null ? "" : dir.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.equals("$recycle.bin") || name.equals("system volume information")
                || name.equals("windows") || name.equals("programdata")) return true;
        if (s.contains("/node_modules/") || s.contains("/.git/") || s.contains("/target/classes")) return true;
        // 磁盘根本身不跳过
        return false;
    }
}
