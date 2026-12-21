package com.omni.framework.ext.zprobe.model;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 登录接口探测详情：地址、HTTP 方法、来源、可信度、用户名/密码字段名、证据。
 * loginSourceDetail 区分 JS 真实交互 / form action / 登录链接 / 无 action 回退。
 */
public record LoginEndpoint(
        String url,
        String method,
        FindingSource source,
        int confidence,
        String usernameField,
        String passwordField,
        String evidence,
        boolean fromJs,
        boolean formFound,
        boolean noAction) {

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("url", url);
        m.put("method", method);
        m.put("source", source.name());
        m.put("sourceLabel", source.label());
        m.put("confidence", confidence);
        m.put("usernameField", usernameField);
        m.put("passwordField", passwordField);
        m.put("evidence", evidence);
        m.put("fromJs", fromJs);
        m.put("formFound", formFound);
        m.put("noAction", noAction);
        return m;
    }
}
