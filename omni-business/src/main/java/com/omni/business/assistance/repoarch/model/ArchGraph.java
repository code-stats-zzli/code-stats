package com.omni.business.assistance.repoarch.model;

import java.util.*;

/**
 * 架构图结果：扫描元信息 + 组件节点 + 依赖边 + 语言分布。
 * 这是导出层与前端消费的统一数据结构。
 */
public class ArchGraph {
    private String rootDir = "";
    private String generatedAt = "";
    private int fileCount = 0;
    private int totalImports = 0;
    private int skippedFiles = 0;

    private final List<Map<String, Object>> components = new ArrayList<>();
    private final List<Map<String, Object>> edges = new ArrayList<>();
    private final Map<String, Integer> languageStats = new LinkedHashMap<>();

    public String getRootDir() { return rootDir; }
    public void setRootDir(String rootDir) { this.rootDir = rootDir; }
    public String getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(String generatedAt) { this.generatedAt = generatedAt; }

    public int getFileCount() { return fileCount; }
    public void setFileCount(int fileCount) { this.fileCount = fileCount; }
    public int getTotalImports() { return totalImports; }
    public void setTotalImports(int totalImports) { this.totalImports = totalImports; }
    public int getSkippedFiles() { return skippedFiles; }
    public void setSkippedFiles(int skippedFiles) { this.skippedFiles = skippedFiles; }

    public List<Map<String, Object>> getComponents() { return components; }
    public List<Map<String, Object>> getEdges() { return edges; }
    public Map<String, Integer> getLanguageStats() { return languageStats; }

    public void addLanguage(String lang, int n) {
        languageStats.put(lang, languageStats.getOrDefault(lang, 0) + n);
    }
}
