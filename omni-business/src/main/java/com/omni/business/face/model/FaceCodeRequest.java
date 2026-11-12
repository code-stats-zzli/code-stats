package com.omni.business.face.model;

public class FaceCodeRequest {
    private String rootDir;
    private String extensions;
    private String excludePaths;
    private String extraPaths;
    private boolean excludeComments = true;
    private int threadCount = 4;
    private String sortBy = "lines";
    private boolean mergeEnabled = false;
    private String mergeOutputFile;
    private boolean useGitIgnore = false;

    /**
     * ★ 新增：选中的模块（绝对路径或相对 rootDir 的路径），逗号分隔。
     * 为空 = 扫描 rootDir 全部；非空 = 仅扫描这些模块目录。
     */
    private String modules;

    public String getRootDir() { return rootDir; }
    public void setRootDir(String rootDir) { this.rootDir = rootDir; }
    public String getExtensions() { return extensions; }
    public void setExtensions(String extensions) { this.extensions = extensions; }
    public String getExcludePaths() { return excludePaths; }
    public void setExcludePaths(String excludePaths) { this.excludePaths = excludePaths; }
    public String getExtraPaths() { return extraPaths; }
    public void setExtraPaths(String extraPaths) { this.extraPaths = extraPaths; }
    public boolean isExcludeComments() { return excludeComments; }
    public void setExcludeComments(boolean excludeComments) { this.excludeComments = excludeComments; }
    public int getThreadCount() { return threadCount; }
    public void setThreadCount(int threadCount) { this.threadCount = threadCount; }
    public String getSortBy() { return sortBy; }
    public void setSortBy(String sortBy) { this.sortBy = sortBy; }
    public boolean isMergeEnabled() { return mergeEnabled; }
    public void setMergeEnabled(boolean mergeEnabled) { this.mergeEnabled = mergeEnabled; }
    public String getMergeOutputFile() { return mergeOutputFile; }
    public void setMergeOutputFile(String mergeOutputFile) { this.mergeOutputFile = mergeOutputFile; }
    public boolean isUseGitIgnore() { return useGitIgnore; }
    public void setUseGitIgnore(boolean useGitIgnore) { this.useGitIgnore = useGitIgnore; }
    public String getModules() { return modules; }
    public void setModules(String modules) { this.modules = modules; }
}