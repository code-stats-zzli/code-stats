package com.omni.business.assistance.pageanalysis.model;

/**
 * 页面分析中的单个参数明细。
 */
public class ParamDetail {

    /** 参数名 */
    public String name = "";
    /** query / path / body / header / cookie / form / multipart */
    public String location = "query";
    /** 示例值（敏感字段已脱敏，长文本已截断） */
    public String sample = "";
    /** 多次调用观察到的全部不同示例值（首个与 sample 相同） */
    public java.util.List<String> samples = new java.util.ArrayList<>();
    /** integer / number / boolean / datetime / object / array / string / file */
    public String type = "string";
    /** 参数来源：URL / JSON / FORM / MULTIPART / HEADER / PATH_GUESS */
    public String source = "URL";
    /** HIGH / MEDIUM / LOW */
    public String confidence = "MEDIUM";
    /** YES / NO / UNKNOWN */
    public String required = "UNKNOWN";
    /** multipart 文件名 */
    public String fileName = "";
    /** multipart part 的 Content-Type */
    public String contentType = "";
    /** multipart 第几个 part（从 1 开始） */
    public int partIndex;

    public ParamDetail() {}

    public ParamDetail(String name, String location, String sample, String source, String confidence) {
        this.name = name == null ? "" : name;
        this.location = location == null ? "query" : location;
        this.sample = sample == null ? "" : sample;
        this.source = source == null ? "URL" : source;
        this.confidence = confidence == null ? "MEDIUM" : confidence;
        this.type = inferType(this.sample);
    }

    public static String inferType(String value) {
        String s = value == null ? "" : value.trim();
        if (s.matches("[+-]?\\d+")) return "integer";
        if (s.matches("[+-]?\\d+\\.\\d+")) return "number";
        if ("true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s)) return "boolean";
        if (s.matches("\\d{4}-\\d{2}-\\d{2}.*")) return "datetime";
        if (s.startsWith("{") || s.startsWith("[")) return "object";
        return "string";
    }
}
