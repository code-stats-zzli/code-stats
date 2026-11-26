package com.omni.business.assistance.officesuite.export;

import com.omni.business.assistance.officesuite.model.SuiteBlock;
import com.omni.business.assistance.officesuite.model.SuiteDoc;

/** 块渲染公共工具：判断类型、归一化文本、表格列宽对齐。 */
public final class BlockSupport {
    private BlockSupport() {}

    public static boolean is(SuiteBlock b, String type) {
        return b != null && type.equalsIgnoreCase(b.getType());
    }

    public static String text(SuiteBlock b) { return b == null || b.getText() == null ? "" : b.getText(); }

    /** 表格列数（取最宽一行） */
    public static int columns(SuiteBlock b) {
        int n = 0;
        for (java.util.List<String> row : b.getRows()) n = Math.max(n, row.size());
        return n;
    }

    /** 单元格安全取值 */
    public static String cell(java.util.List<String> row, int i) {
        return row != null && i < row.size() && row.get(i) != null ? row.get(i) : "";
    }

    /** 把 ExportRequest 转成 SuiteDoc（导出元素数组时） */
    public static SuiteDoc toDoc(String title, java.util.List<SuiteBlock> blocks) {
        SuiteDoc doc = new SuiteDoc();
        doc.setTitle(title);
        if (blocks != null) doc.setBlocks(blocks);
        return doc;
    }
}
