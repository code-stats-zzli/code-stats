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
    /** 真实接口验证：是否已用登录后的会话请求过验证接口 */
    public boolean verifyAttempted = false;
    /** 真实接口验证：验证接口地址 */
    public String verifyUrl = "";
    /** 真实接口验证：HTTP 状态（0=未发起/异常） */
    public int verifyStatus = 0;
    /** 真实接口验证：验证是否通过（HTTP 2xx 且体现登录态） */
    public boolean verifyPassed = false;
    /** 真实接口验证：说明 */
    public String verifyDetail = "";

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
