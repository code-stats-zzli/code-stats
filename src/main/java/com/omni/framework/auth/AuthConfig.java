package com.omni.framework.auth;

import com.omni.framework.spring.config.ConfigLoader;

import java.util.LinkedHashMap;
import java.util.Map;

/** 认证配置：统一放在 application.properties 中 */
public class AuthConfig {
    public boolean enabled = true;
    /** cookie | token */
    public String mode = "token";
    /** cookie 名称 / 请求头名称，默认 omniToken */
    public String tokenName = "omniToken";
    public int ttlSeconds = 7200;
    public String loginPath = "/login/index.html";
    /** 开发者角色允许空密码登录 */
    public boolean developerNoPassword = true;

    public static AuthConfig load() {
        AuthConfig c = new AuthConfig();
        c.enabled = Boolean.parseBoolean(ConfigLoader.getProperty("auth.enabled", "true"));
        String m = ConfigLoader.getProperty("auth.mode", "token");
        c.mode = "cookie".equalsIgnoreCase(m) ? "cookie" : "token";
        c.tokenName = ConfigLoader.getProperty("auth.token.name", "omniToken");
        if (c.tokenName == null || c.tokenName.trim().isEmpty()) c.tokenName = "omniToken";
        try {
            c.ttlSeconds = Integer.parseInt(ConfigLoader.getProperty("auth.token.ttl.seconds", "7200"));
        } catch (Exception ignored) {
            c.ttlSeconds = 7200;
        }
        if (c.ttlSeconds < 60) c.ttlSeconds = 60;
        c.loginPath = ConfigLoader.getProperty("auth.login.path", "/login/index.html");
        if (c.loginPath == null || !c.loginPath.startsWith("/")) c.loginPath = "/login/index.html";
        c.developerNoPassword = Boolean.parseBoolean(ConfigLoader.getProperty("auth.developer.noPassword", "true"));
        return c;
    }

    public void save() {
        String m = "cookie".equalsIgnoreCase(mode) ? "cookie" : "token";
        ConfigLoader.setProperties(new LinkedHashMap<String, String>() {{
            put("auth.enabled", String.valueOf(enabled));
            put("auth.mode", m);
            put("auth.token.name", tokenName == null || tokenName.trim().isEmpty() ? "omniToken" : tokenName.trim());
            put("auth.token.ttl.seconds", String.valueOf(ttlSeconds < 60 ? 60 : ttlSeconds));
            put("auth.login.path", loginPath == null || !loginPath.startsWith("/") ? "/login/index.html" : loginPath);
            put("auth.developer.noPassword", String.valueOf(developerNoPassword));
        }});
        mode = m;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", enabled);
        m.put("mode", mode);
        m.put("tokenName", tokenName);
        m.put("ttlSeconds", ttlSeconds);
        m.put("loginPath", loginPath);
        m.put("developerNoPassword", developerNoPassword);
        return m;
    }
}
