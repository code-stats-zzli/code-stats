package com.omni.business.assistance.diskmanager.service;

import com.omni.business.assistance.diskmanager.model.CategoryStat;
import com.omni.business.assistance.diskmanager.model.FileEntry;
import com.omni.business.assistance.diskmanager.model.ScanReport;
import com.omni.framework.spring.annotation.Service;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 磁盘扫描分析：只读地统计大文件、疑似垃圾文件、按类型分类汇总。
 * 关键原则：本服务绝不修改/删除任何文件，只产出报告；"清理"由 FileOperateService 在用户确认后执行。
 */
@Service
public class DiskScanService {

    private static final int DEFAULT_SCAN_LIMIT = 300_000;
    private static final long DEFAULT_TIME_LIMIT = 12_000L;
    private static final int TOP_N = 50;
    private static final long DEFAULT_LARGE_THRESHOLD = 100L * 1024 * 1024; // 100MB

    public static class Options {
        public String rootType;      // disk:C:\
        public String path = "";     // 相对磁盘根的子目录
        public Long largeThreshold;  // 大文件阈值
        public Integer scanLimit;
        public Long timeLimitMs;
        public boolean scanGarbage = true;
        public boolean scanCategory = true;
        public boolean scanLarge = true;
    }

    public ScanReport scan(Options opt) {
        long start = System.currentTimeMillis();
        ScanReport report = new ScanReport();
        Path root = PathSafety.withinRoot(opt.rootType, "");
        Path target = (opt.path == null || opt.path.trim().isEmpty()) ? root : root.resolve(opt.path).normalize();
        if (!target.startsWith(root)) throw new SecurityException("扫描路径越界");
        report.setScope(target.toString());

        long largeThreshold = opt.largeThreshold != null && opt.largeThreshold > 0 ? opt.largeThreshold : DEFAULT_LARGE_THRESHOLD;
        int scanLimit = opt.scanLimit != null && opt.scanLimit > 0 ? Math.min(opt.scanLimit, 1_000_000) : DEFAULT_SCAN_LIMIT;
        long timeLimit = opt.timeLimitMs != null && opt.timeLimitMs > 0 ? Math.min(opt.timeLimitMs, 60_000) : DEFAULT_TIME_LIMIT;

        final AtomicInteger files = new AtomicInteger();
        final AtomicInteger dirs = new AtomicInteger();
        final long[] totalSize = {0};
        final boolean[] truncated = {false};
        final List<FileEntry> large = new ArrayList<>();
        final List<FileEntry> garbage = new ArrayList<>();
        final Map<String, long[]> categoryMap = new LinkedHashMap<>(); // category -> [count, size]

        try {
            Files.walkFileTree(target, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (skipDir(dir)) return FileVisitResult.SKIP_SUBTREE;
                    if (dirs.incrementAndGet() > scanLimit || System.currentTimeMillis() - start > timeLimit) {
                        truncated[0] = true;
                        return FileVisitResult.TERMINATE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (files.incrementAndGet() > scanLimit || System.currentTimeMillis() - start > timeLimit) {
                        truncated[0] = true;
                        return FileVisitResult.TERMINATE;
                    }
                    try {
                        String name = file.getFileName().toString();
                        long size = attrs.size();
                        totalSize[0] += size;

                        // 分类汇总
                        if (opt.scanCategory) {
                            String cat = PathSafety.categoryOf(name);
                            long[] acc = categoryMap.computeIfAbsent(cat, k -> new long[2]);
                            acc[0]++;
                            acc[1] += size;
                        }
                        // 大文件
                        if (opt.scanLarge && size >= largeThreshold) {
                            large.add(toEntry(file, name, size, attrs, "大文件"));
                        }
                        // 垃圾文件
                        if (opt.scanGarbage) {
                            String reason = PathSafety.garbageReason(file);
                            if (reason != null) {
                                FileEntry e = toEntry(file, name, size, attrs, reason);
                                garbage.add(e);
                                if (garbage.size() > 5000) truncated[0] = true; // 防止内存膨胀
                            }
                        }
                    } catch (Exception ignored) {
                        if (report.getErrors().size() < 20) report.getErrors().add("读取失败: " + file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    if (report.getErrors().size() < 20) report.getErrors().add("跳过: " + file + " (" + shortMsg(e) + ")");
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            report.getErrors().add("扫描终止: " + shortMsg(e));
        }

        // 大文件取 TopN（按体积倒序）
        large.sort((a, b) -> Long.compare(b.getSize(), a.getSize()));
        report.setLargeFiles(large.size() > TOP_N ? new ArrayList<>(large.subList(0, TOP_N)) : large);
        garbage.sort((a, b) -> Long.compare(b.getSize(), a.getSize()));
        report.setGarbageFiles(garbage.size() > TOP_N ? new ArrayList<>(garbage.subList(0, TOP_N)) : garbage);

        // 分类汇总转 DTO，按体积倒序并计算占比
        List<CategoryStat> cats = new ArrayList<>();
        for (Map.Entry<String, long[]> e : categoryMap.entrySet()) {
            CategoryStat c = new CategoryStat(e.getKey());
            c.setCount(e.getValue()[0]);
            c.setSize(e.getValue()[1]);
            c.setPercent(totalSize[0] > 0 ? Math.round(e.getValue()[1] * 10000.0 / totalSize[0]) / 100.0 : 0);
            cats.add(c);
        }
        cats.sort((a, b) -> Long.compare(b.getSize(), a.getSize()));
        report.setCategories(cats);

        report.setScannedFiles(files.get());
        report.setScannedDirs(dirs.get());
        report.setTotalSize(totalSize[0]);
        report.setElapsedMs(System.currentTimeMillis() - start);
        report.setTruncated(truncated[0]);
        return report;
    }

    private FileEntry toEntry(Path file, String name, long size, BasicFileAttributes attrs, String reason) {
        FileEntry e = new FileEntry();
        e.setPath(file.toString());
        e.setName(name);
        e.setExt(PathSafety.extOf(name).toLowerCase(Locale.ROOT));
        e.setSize(size);
        e.setModified(attrs.lastModifiedTime().toMillis());
        e.setCategory(PathSafety.categoryOf(name));
        e.setReason(reason);
        return e;
    }

    private boolean skipDir(Path dir) {
        String name = dir.getFileName() == null ? "" : dir.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.equals("$recycle.bin") || name.equals("system volume information")
                || name.equals("windows") || name.equals("programdata")) return true;
        String s = dir.toString().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (s.contains("/node_modules/") || s.contains("/.git/")) return true;
        return false;
    }

    private String shortMsg(Exception e) {
        String m = e.getMessage();
        return m == null ? e.getClass().getSimpleName() : (m.length() > 60 ? m.substring(0, 60) : m);
    }
}
