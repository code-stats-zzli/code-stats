package com.omni.framework.ext.zprobe.model;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Web 授权方式探测详情：值取 basic / token-header / api-key / form-cookie / none / oauth2 / cas / saml ...
 * 每条带来源与可信度，避免把目录基线当成实证。
 */
public record AuthScheme(
        String value,
        FindingSource source,
        int confidence,
        String evidence) {

    public static AuthScheme of(String value, FindingSource source, int confidence, String evidence) {
        return new AuthScheme(value == null ? "" : value, source,
                Math.max(0, Math.min(100, confidence)), evidence == null ? "" : evidence);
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
