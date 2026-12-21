package com.omni.framework.ext.zprobe.conn;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** 极简 HTTP 响应：状态行 + 头 + 正文，够 L4 静态指纹使用。 */
public record HttpResponse(int status, Map<String, String> headers, String body) {

    public String header(String name) {
        if (name == null || headers == null) {
            return null;
        }
        String target = name.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().toLowerCase(Locale.ROOT).equals(target)) {
                return e.getValue();
            }
        }
        return null;
    }

    public static HttpResponse of(int status, String body) {
        return new HttpResponse(status, new LinkedHashMap<>(), body == null ? "" : body);
    }
}
