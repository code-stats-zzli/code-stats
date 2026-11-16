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
    /** ★ 新增：选中的模块（绝对路径或相对 rootDir 的路径），逗号分隔 */
    private String modules;
    /**
     * ★ 新增：分析/合并粒度
     *   line   - 行级（完整代码，默认原行为）
     *   method - 方法级（默认）：文件路径 + 类头 + 每个方法完整代码
     *   class  - 类级：文件路径 + 每个类声明（仅一行）
     */
    private String granularity = "method";

    // ========== 前端不传，默认true ==========
    private Boolean mergeSkeletonTrimEnabled = true;
    private Boolean removeJavaImports = true;
    private Boolean removePojoGetterSetter = true;
    private Boolean removeJavaComments;
    private Boolean stripJsTemplateStyle = true;
    private Boolean trimBlankLine;
    private Boolean compactFileMarker;

    // 对应的getter setter
    public Boolean getMergeSkeletonTrimEnabled() { return mergeSkeletonTrimEnabled; }
    public void setMergeSkeletonTrimEnabled(Boolean mergeSkeletonTrimEnabled) { this.mergeSkeletonTrimEnabled = mergeSkeletonTrimEnabled; }
    public Boolean getRemoveJavaImports() { return removeJavaImports; }
    public void setRemoveJavaImports(Boolean removeJavaImports) { this.removeJavaImports = removeJavaImports; }
    public Boolean getRemovePojoGetterSetter() { return removePojoGetterSetter; }
    public void setRemovePojoGetterSetter(Boolean removePojoGetterSetter) { this.removePojoGetterSetter = removePojoGetterSetter; }
    public Boolean getRemoveJavaComments() { return removeJavaComments; }
    public void setRemoveJavaComments(Boolean removeJavaComments) { this.removeJavaComments = removeJavaComments; }
    public Boolean getStripJsTemplateStyle() { return stripJsTemplateStyle; }
    public void setStripJsTemplateStyle(Boolean stripJsTemplateStyle) { this.stripJsTemplateStyle = stripJsTemplateStyle; }
    public Boolean getTrimBlankLine() { return trimBlankLine; }
    public void setTrimBlankLine(Boolean trimBlankLine) { this.trimBlankLine = trimBlankLine; }
    public Boolean getCompactFileMarker() { return compactFileMarker; }
    public void setCompactFileMarker(Boolean compactFileMarker) { this.compactFileMarker = compactFileMarker; }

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
    public String getGranularity() { return granularity; }
    public void setGranularity(String granularity) { this.granularity = granularity; }
}
