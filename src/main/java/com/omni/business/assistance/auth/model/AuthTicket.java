package com.omni.business.assistance.auth.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** 登录成功后返回的凭证：token / cookie 名称 / 有效期 / 当前用户 */
public class AuthTicket {
    public String token;
    public long expiresAt;
    public String mode;
    public String tokenName;
    public String runtimeMode;
    public Map<String, Object> user;

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("token", token);
        m.put("expiresAt", expiresAt);
        m.put("mode", mode);
        m.put("tokenName", tokenName);
        m.put("runtimeMode", runtimeMode);
        m.put("user", user);
        return m;
    }
}
