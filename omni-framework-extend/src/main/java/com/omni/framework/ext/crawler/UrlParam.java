package com.omni.framework.ext.crawler;

/**
 * 接口/地址参数：名称、位置（query/body/path/header）、示例值与推断类型。
 */
public class UrlParam {

    public String name = "";
    /** query / body / path / header */
    public String location = "query";
    public String sample = "";
    public String type = "string";

    public UrlParam() {}

    public UrlParam(String name, String location, String sample) {
        this.name = name;
        this.location = location;
        this.sample = sample == null ? "" : sample;
        this.type = inferType(this.sample);
    }

    public static String inferType(String v) {
        if (v == null || v.isEmpty()) return "string";
        String s = v.trim();
        if (s.matches("-?\\d+")) return "integer";
        if (s.matches("-?\\d+\\.\\d+")) return "number";
        if ("true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s)) return "boolean";
        if (s.matches("\\d{4}-\\d{2}-\\d{2}.*")) return "datetime";
        if (s.startsWith("{") || s.startsWith("[")) return "object";
        return "string";
    }
}
