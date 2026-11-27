package com.omni.business.assistance.webpreview.service;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 网关 URL 编解码。
 *
 * <p>iframe 内页面所有资源请求都要走网关：/webpreview/api/gw?u=<目标URL的Base64URL>&p=<配置ID>。
 * 目标 URL 含 : / ? & = 等字符，直接放 query 会破坏解析，故用 Base64URL 编码。</p>
 */
public final class GatewayUrls {

    public static final String GW_PATH = "/webpreview/api/gw";

    private GatewayUrls() {}

    public static String to(String targetUrl, String profileId) {
        String u = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(targetUrl.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(GW_PATH).append("?u=").append(u);
        if (profileId != null && !profileId.isEmpty()) sb.append("&p=").append(enc(profileId));
        return sb.toString();
    }

    public static String decodeTarget(String encoded) {
        if (encoded == null || encoded.isEmpty()) return "";
        try {
            byte[] b = Base64.getUrlDecoder().decode(encoded);
            return new String(b, StandardCharsets.UTF_8);
        } catch (Exception e) {
            // 兼容未编码的直接 URL
            return encoded;
        }
    }

    private static String enc(String s) {
        return s.replace("%", "%25").replace("&", "%26").replace("=", "%3D")
                .replace("?", "%3F").replace("#", "%23").replace(" ", "%20");
    }
}
