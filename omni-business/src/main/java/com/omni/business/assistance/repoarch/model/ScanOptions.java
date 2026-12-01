package com.omni.business.assistance.repoarch.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 扫描配置（值对象）：根目录、深度、文件上限、排除目录、分组深度。
 * 默认排除 .git / node_modules / venv / .venv / target / build / dist 等无关目录。
 */
public class ScanOptions {

    private String rootDir = ".";
    private int maxDepth = 12;
    private int maxFiles = 4000;
    private int groupDepth = 1;
    private final Set<String> excludeDirs = new LinkedHashSet<>();
    /** 允许的源码扩展名；空表示使用默认语言集合 */
    private final Set<String> includeExts = new LinkedHashSet<>();

    public ScanOptions() {
        excludeDirs.addAll(Arrays.asList(
                ".git", ".svn", ".hg", "node_modules", "venv", ".venv", "env",
                "target", "build", "dist", "out", "bin", "obj", "__pycache__",
                ".idea", ".vscode", ".workbuddy", "vendor", "lib", "third_party",
                "tessdata", "spider_output", "tmp", "logs"
        ));
    }

    public String getRootDir() { return rootDir; }
    public void setRootDir(String rootDir) { if (rootDir != null && !rootDir.trim().isEmpty()) this.rootDir = rootDir.trim(); }

    public int getMaxDepth() { return maxDepth; }
    public void setMaxDepth(int maxDepth) { this.maxDepth = maxDepth > 0 ? maxDepth : 12; }

    public int getMaxFiles() { return maxFiles; }
    public void setMaxFiles(int maxFiles) { this.maxFiles = maxFiles > 0 ? maxFiles : 4000; }

    public int getGroupDepth() { return groupDepth; }
    public void setGroupDepth(int groupDepth) { this.groupDepth = groupDepth > 0 ? groupDepth : 1; }

    public Set<String> getExcludeDirs() { return excludeDirs; }
    public Set<String> getIncludeExts() { return includeExts; }

    /** 追加逗号分隔的排除目录（覆盖式：先清空再加） */
    public void setExcludeDirsCsv(String csv) {
        excludeDirs.clear();
        if (csv != null && !csv.trim().isEmpty()) {
            for (String s : csv.split(",")) {
                if (!s.trim().isEmpty()) excludeDirs.add(s.trim());
            }
        }
    }

    public void setIncludeExtsCsv(String csv) {
        includeExts.clear();
        if (csv != null && !csv.trim().isEmpty()) {
            for (String s : csv.split(",")) {
                String e = s.trim().toLowerCase();
                if (e.isEmpty()) continue;
                if (!e.startsWith(".")) e = "." + e;
                includeExts.add(e);
            }
        }
    }

    public List<String> excludeList() { return new ArrayList<>(excludeDirs); }
}
