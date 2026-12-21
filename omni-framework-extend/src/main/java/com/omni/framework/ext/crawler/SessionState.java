package com.omni.framework.ext.crawler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 会话状态：登录后得到的 Cookie 与 token，供后续抓取请求复用。
 */
public class SessionState {

    public boolean loggedIn;
    public String message = "";
    /** 登录接口返回的 token / key */
    public String token = "";
    public String tokenName = "Authorization";
    /** header 或 cookie */
    public String tokenPlacement = "header";
    public String tokenPrefix = "Bearer ";
    /** 实际命中的 token 字段路径，如 data.token */
    public String tokenField = "";
    /** 自动识别出的认证方式：cookie / token / both / basic / none */
    public String authMode = "";
    /** 使用的连接器名称，供分析页提示 */
    public String connectorName = "";
    /** 凭据来源说明（cookie / token / header 数量等），供界面提示 */
    public String credentialHint = "";
    /** Cookie 名值对 */
    public Map<String, String> cookies = new LinkedHashMap<>();
    /** 登录后需要附加的其它请求头 */
    public Map<String, String> extraHeaders = new LinkedHashMap<>();

    public boolean hasToken() {
        return token != null && !token.trim().isEmpty();
    }

    public String cookieHeader() {
        if (cookies.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }
}
