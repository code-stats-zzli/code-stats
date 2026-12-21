package com.omni.framework.ext.zprobe.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 首页探测详情：请求地址、重定向终点、状态码、标题、挑战头、跳转链。 */
public record HomePageInfo(
        String requestedUrl,
        String finalUrl,
        int status,
        String title,
        String wwwAuthenticate,
        String server,
        boolean accessible,
        String error,
        List<String> redirectChain) {

    public static HomePageInfo failed(String url, String error) {
        return new HomePageInfo(url, url, 0, "", "", "", false,
                error == null ? "" : error, List.of());
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestedUrl", requestedUrl);
        m.put("finalUrl", finalUrl);
        m.put("status", status);
        m.put("title", title);
        m.put("wwwAuthenticate", wwwAuthenticate);
        m.put("server", server);
        m.put("accessible", accessible);
        m.put("error", error);
        m.put("redirectChain", redirectChain == null ? List.of() : redirectChain);
        return m;
    }
}
