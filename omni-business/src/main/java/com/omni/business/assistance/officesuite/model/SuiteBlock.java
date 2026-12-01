package com.omni.business.assistance.officesuite.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 统一内容块——解析产物与导出输入共用的最小内容单元。
 * <p>type 取值：title / heading / paragraph / list / table / code / quote。
 * 前端构造元素数组、后端解析各格式文档，最终都归一到该结构。</p>
 */
public class SuiteBlock {
    private String type = "paragraph";
    private String text = "";
    private int level = 1;
    private List<String> items = new ArrayList<>();
    private List<List<String>> rows = new ArrayList<>();
    private boolean headerRow = true;

    public SuiteBlock() {}

    public static SuiteBlock title(String text) { return of("title", text); }
    public static SuiteBlock heading(int level, String text) {
        SuiteBlock b = of("heading", text);
        b.level = level;
        return b;
    }
    public static SuiteBlock paragraph(String text) { return of("paragraph", text); }
    public static SuiteBlock code(String text) { return of("code", text); }
    public static SuiteBlock quote(String text) { return of("quote", text); }
    public static SuiteBlock list(List<String> items) {
        SuiteBlock b = new SuiteBlock();
        b.type = "list";
        if (items != null) b.items = new ArrayList<>(items);
        return b;
    }
    public static SuiteBlock table(List<List<String>> rows, boolean headerRow) {
        SuiteBlock b = new SuiteBlock();
        b.type = "table";
        if (rows != null) b.rows = new ArrayList<>(rows);
        b.headerRow = headerRow;
        return b;
    }
    private static SuiteBlock of(String type, String text) {
        SuiteBlock b = new SuiteBlock();
        b.type = type;
        b.text = text == null ? "" : text;
        return b;
    }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public int getLevel() { return level; }
    public void setLevel(int level) { this.level = level; }
    public List<String> getItems() { return items; }
    public void setItems(List<String> items) { this.items = items == null ? new ArrayList<>() : items; }
    public List<List<String>> getRows() { return rows; }
    public void setRows(List<List<String>> rows) { this.rows = rows == null ? new ArrayList<>() : rows; }
    public boolean isHeaderRow() { return headerRow; }
    public void setHeaderRow(boolean headerRow) { this.headerRow = headerRow; }
}
