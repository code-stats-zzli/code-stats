package com.omni.business.face.model;

import java.util.List;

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
    private String modules;
    private String granularity = "method";
    private Boolean mergeSkeletonTrimEnabled = true;
    private Boolean removeJavaImports = true;
    private Boolean removePojoGetterSetter = true;
    private Boolean removeJavaComments;
    private Boolean stripJsTemplateStyle = true;
    private Boolean trimBlankLine;
    private Boolean compactFileMarker;
    private Boolean aiSkeletonCompact = true;
    private List<String> extraFullCodePaths;

    public List<String> getExtraFullCodePaths() {
        return extraFullCodePaths;
    }

    public void setExtraFullCodePaths(List<String> extraFullCodePaths) {
        this.extraFullCodePaths = extraFullCodePaths;
    }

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
    public Boolean getAiSkeletonCompact() { return aiSkeletonCompact; }
    public void setAiSkeletonCompact(Boolean aiSkeletonCompact) { this.aiSkeletonCompact = aiSkeletonCompact; }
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