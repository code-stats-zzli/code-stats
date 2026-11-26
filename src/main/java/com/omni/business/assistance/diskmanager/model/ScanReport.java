package com.omni.business.assistance.diskmanager.model;

import java.util.ArrayList;
import java.util.List;

/** 磁盘扫描报告：只读分析结果，不含任何改动动作 */
public class ScanReport {
    private String scope;                    // 扫描范围
    private long scannedFiles;               // 扫描文件数
    private long scannedDirs;                // 扫描目录数
    private long totalSize;                  // 扫描到的总字节
    private long elapsedMs;                  // 耗时
    private boolean truncated;               // 是否因上限截断
    private List<FileEntry> largeFiles = new ArrayList<>();     // 大文件 TopN
    private List<FileEntry> garbageFiles = new ArrayList<>();   // 疑似垃圾文件
    private List<CategoryStat> categories = new ArrayList<>();  // 分类汇总
    private List<String> errors = new ArrayList<>();            // 跳过项/错误样本

    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public long getScannedFiles() { return scannedFiles; }
    public void setScannedFiles(long scannedFiles) { this.scannedFiles = scannedFiles; }
    public long getScannedDirs() { return scannedDirs; }
    public void setScannedDirs(long scannedDirs) { this.scannedDirs = scannedDirs; }
    public long getTotalSize() { return totalSize; }
    public void setTotalSize(long totalSize) { this.totalSize = totalSize; }
    public long getElapsedMs() { return elapsedMs; }
    public void setElapsedMs(long elapsedMs) { this.elapsedMs = elapsedMs; }
    public boolean isTruncated() { return truncated; }
    public void setTruncated(boolean truncated) { this.truncated = truncated; }
    public List<FileEntry> getLargeFiles() { return largeFiles; }
    public void setLargeFiles(List<FileEntry> largeFiles) { this.largeFiles = largeFiles; }
    public List<FileEntry> getGarbageFiles() { return garbageFiles; }
    public void setGarbageFiles(List<FileEntry> garbageFiles) { this.garbageFiles = garbageFiles; }
    public List<CategoryStat> getCategories() { return categories; }
    public void setCategories(List<CategoryStat> categories) { this.categories = categories; }
    public List<String> getErrors() { return errors; }
    public void setErrors(List<String> errors) { this.errors = errors; }
}
