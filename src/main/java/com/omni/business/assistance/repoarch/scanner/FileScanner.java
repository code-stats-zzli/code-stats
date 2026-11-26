package com.omni.business.assistance.repoarch.scanner;

import com.omni.business.assistance.repoarch.extractor.ExtractorRegistry;
import com.omni.business.assistance.repoarch.model.ScanOptions;
import com.omni.business.assistance.repoarch.model.SourceFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Scan 阶段：遍历目录树，跳过 .git / node_modules / venv 等无关目录，
 * 按扩展名识别源码语言。使用 Files.walkFileTree 控制深度与体积，不依赖第三方库。
 */
public class FileScanner {

    private final ScanOptions options;
    private int skipped = 0;

    public FileScanner(ScanOptions options) { this.options = options; }

    public int getSkipped() { return skipped; }

    /** 扫描并返回源文件列表（最多 maxFiles 个） */
    public List<SourceFile> scan() throws IOException {
        Path root = Paths.get(options.getRootDir()).toAbsolutePath().normalize();
        if (!Files.exists(root) || !Files.isDirectory(root)) {
            throw new IOException("目录不存在或不是文件夹：" + root);
        }
        final List<SourceFile> files = new ArrayList<>();
        final Path rootRef = root;

        Files.walkFileTree(root, new java.nio.file.SimpleFileVisitor<Path>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(Path dir, java.nio.file.attribute.BasicFileAttributes attrs) {
                if (dir.equals(rootRef)) return java.nio.file.FileVisitResult.CONTINUE;
                int depth = rootRef.relativize(dir).getNameCount();
                String dirName = dir.getFileName().toString();
                if (depth > options.getMaxDepth()) return java.nio.file.FileVisitResult.SKIP_SUBTREE;
                if (isExcluded(dirName)) return java.nio.file.FileVisitResult.SKIP_SUBTREE;
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(Path file, java.nio.file.attribute.BasicFileAttributes attrs) {
                if (files.size() >= options.getMaxFiles()) return java.nio.file.FileVisitResult.TERMINATE;
                String name = file.getFileName().toString();
                String lang = ExtractorRegistry.languageOf(name);
                if (lang == null) return java.nio.file.FileVisitResult.CONTINUE;
                Set<String> exts = options.getIncludeExts();
                if (!exts.isEmpty()) {
                    String ext = ExtractorRegistry.extensionOf(name);
                    if (!exts.contains(ext)) return java.nio.file.FileVisitResult.CONTINUE;
                }
                if (attrs.size() > 2L * 1024 * 1024) { skipped++; return java.nio.file.FileVisitResult.CONTINUE; }
                String rel = rootRef.relativize(file).toString().replace('\\', '/');
                files.add(new SourceFile(rel, lang));
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });

        // 稳定排序，保证输出可复现
        Collections.sort(files, (a, b) -> a.getPath().compareTo(b.getPath()));
        return files;
    }

    private boolean isExcluded(String dirName) {
        Set<String> ex = options.getExcludeDirs();
        if (ex.contains(dirName)) return true;
        // 常见隐藏目录（配置未显式包含时一并跳过）
        return dirName.startsWith(".") && !ex.contains(dirName);
    }

    /** 读取文件内容（容错：读取失败返回空串，由调用方统计 skipped） */
    public static String readContent(Path root, SourceFile f) {
        try {
            return new String(Files.readAllBytes(root.resolve(f.getPath())), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
