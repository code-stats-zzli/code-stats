package com.omni.business.assistance.officesuite.model;

/**
 * OfficeSuite 支持的文档格式。
 * <p>parse 能力指可解析为 SuiteDoc；export 能力指可由 SuiteDoc/元素生成。</p>
 */
public enum SuiteFormat {
    DOCX("docx", "Word 文档", true, true),
    XLSX("xlsx", "Excel 表格", true, true),
    PPTX("pptx", "PPT 演示", true, true),
    PDF("pdf", "PDF 文档", true, true),
    HTML("html", "网页", false, true),
    MARKDOWN("md", "Markdown", false, true),
    TXT("txt", "纯文本", false, true);

    public final String ext;
    public final String label;
    public final boolean parseable;
    public final boolean exportable;

    SuiteFormat(String ext, String label, boolean parseable, boolean exportable) {
        this.ext = ext;
        this.label = label;
        this.parseable = parseable;
        this.exportable = exportable;
    }

    public static SuiteFormat ofExt(String ext) {
        if (ext == null) return null;
        String e = ext.toLowerCase().replaceFirst("^\\.", "");
        for (SuiteFormat f : values()) if (f.ext.equals(e)) return f;
        return null;
    }
}
