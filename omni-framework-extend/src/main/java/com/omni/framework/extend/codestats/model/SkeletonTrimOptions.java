package com.omni.framework.extend.codestats.model;

/**
 * 骨架merge导出裁剪独立配置项，不和CodestatsRuntimeConfig耦合
 * 仅 granularity = method / class 骨架模式生效；line粒度完全忽略该配置
 */
public class SkeletonTrimOptions {

    private boolean mergeSkeletonTrimEnabled = true;
    private boolean removeJavaImports = true;
    private boolean removePojoGetterSetter = true;
    private boolean removeJavaComments = true;
    private boolean stripJsTemplateStyle = true;
    private boolean trimBlankLine = true;
    private boolean compactFileMarker = false;

    public SkeletonTrimOptions() {
    }

    // getter / setter
    public boolean isMergeSkeletonTrimEnabled() {
        return mergeSkeletonTrimEnabled;
    }

    public void setMergeSkeletonTrimEnabled(boolean mergeSkeletonTrimEnabled) {
        this.mergeSkeletonTrimEnabled = mergeSkeletonTrimEnabled;
    }

    public boolean isRemoveJavaImports() {
        return removeJavaImports;
    }

    public void setRemoveJavaImports(boolean removeJavaImports) {
        this.removeJavaImports = removeJavaImports;
    }

    public boolean isRemovePojoGetterSetter() {
        return removePojoGetterSetter;
    }

    public void setRemovePojoGetterSetter(boolean removePojoGetterSetter) {
        this.removePojoGetterSetter = removePojoGetterSetter;
    }

    public boolean isRemoveJavaComments() {
        return removeJavaComments;
    }

    public void setRemoveJavaComments(boolean removeJavaComments) {
        this.removeJavaComments = removeJavaComments;
    }

    public boolean isStripJsTemplateStyle() {
        return stripJsTemplateStyle;
    }

    public void setStripJsTemplateStyle(boolean stripJsTemplateStyle) {
        this.stripJsTemplateStyle = stripJsTemplateStyle;
    }

    public boolean isTrimBlankLine() {
        return trimBlankLine;
    }

    public void setTrimBlankLine(boolean trimBlankLine) {
        this.trimBlankLine = trimBlankLine;
    }

    public boolean isCompactFileMarker() {
        return compactFileMarker;
    }

    public void setCompactFileMarker(boolean compactFileMarker) {
        this.compactFileMarker = compactFileMarker;
    }
}
