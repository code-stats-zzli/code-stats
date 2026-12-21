package com.omni.framework.ext.zprobe.model;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 交互式探测的单条发现：值 + 来源 + 可信度(0-100) + 证据。
 * 与 omni-dev 交互式探测的 finding 结构对齐，便于 MUCP 侧复用。
 */
public record Finding(
        String value,
        FindingSource source,
        int confidence,
        String evidence) {

    public static Finding of(String value, FindingSource source, int confidence, String evidence) {
        return new Finding(value == null ? "" : value, source,
                Math.max(0, Math.min(100, confidence)), evidence == null ? "" : evidence);
    }

    public static Finding empty(String evidence) {
        return of("", FindingSource.NONE, 0, evidence);
    }

    public boolean present() {
        return value != null && !value.isBlank();
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("value", value);
        m.put("source", source.name());
        m.put("sourceLabel", source.label());
        m.put("confidence", confidence);
        m.put("evidence", evidence);
        return m;
    }
}
