package com.omni.framework.ext.zprobe.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** 交互式探测的步骤记录：名称 / 状态(ok|warn|fail|skip) / 来源 / 可信度 / 说明 / 值。 */
public record DetectStep(
        String name,
        String status,
        FindingSource source,
        int confidence,
        String detail,
        String value) {

    public static DetectStep of(String name, String status, FindingSource source,
                                int confidence, String detail, String value) {
        return new DetectStep(name, status, source, confidence,
                detail == null ? "" : detail, value == null ? "" : value);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("status", status);
        m.put("source", source.name());
        m.put("sourceLabel", source.label());
        m.put("confidence", confidence);
        m.put("detail", detail);
        m.put("value", value);
        return m;
    }
}
