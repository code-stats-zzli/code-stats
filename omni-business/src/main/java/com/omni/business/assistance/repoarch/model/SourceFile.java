package com.omni.business.assistance.repoarch.model;

import java.util.ArrayList;
import java.util.List;

/** 源文件：相对路径 + 语言 + 提取到的原始导入目标。 */
public class SourceFile {
    private final String path;          // 相对根目录的规范化路径（/ 分隔）
    private final String language;      // java / js / ts / py / go / c / cpp / cs / php / rb ...
    private final List<String> imports = new ArrayList<>();
    private String component = "";      // 分组后的顶层组件名（Group 阶段填充）

    public SourceFile(String path, String language) {
        this.path = path;
        this.language = language;
    }

    public String getPath() { return path; }
    public String getLanguage() { return language; }
    public List<String> getImports() { return imports; }
    public void addImport(String imp) { if (imp != null && !imp.trim().isEmpty()) imports.add(imp.trim()); }

    public String getComponent() { return component; }
    public void setComponent(String component) { this.component = component; }

    /** 文件名（不含目录） */
    public String fileName() {
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(i + 1) : path;
    }
}
