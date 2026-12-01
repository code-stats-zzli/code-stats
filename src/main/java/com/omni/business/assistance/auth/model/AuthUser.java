package com.omni.business.assistance.auth.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** 平台用户（不含明文密码；passwordHash 存 MD5 十六进制） */
public class AuthUser {
    public static final String ROLE_SUPER_ADMIN = "SUPER_ADMIN";
    public static final String ROLE_BUSINESS_ADMIN = "BUSINESS_ADMIN";
    public static final String ROLE_USER = "USER";
    public static final String ROLE_DEVELOPER = "DEVELOPER";

    public String id;
    public String username;
    public String displayName;
    public String passwordHash = "";
    public String role = ROLE_USER;
    public String description = "";
    public boolean enabled = true;
    public long createdAt;
    public long updatedAt;

    public static String roleName(String role) {
        if (ROLE_SUPER_ADMIN.equals(role)) return "超级管理员";
        if (ROLE_BUSINESS_ADMIN.equals(role)) return "业务管理员";
        if (ROLE_DEVELOPER.equals(role)) return "开发者";
        return "普通用户";
    }

    public String roleName() { return roleName(role); }

    /** 对外输出，绝不返回密码摘要 */
    public Map<String, Object> toPublicMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("username", username);
        m.put("displayName", displayName == null || displayName.isEmpty() ? username : displayName);
        m.put("role", role);
        m.put("roleName", roleName());
        m.put("description", description == null ? "" : description);
        m.put("enabled", enabled);
        m.put("createdAt", createdAt);
        m.put("updatedAt", updatedAt);
        m.put("noPassword", ROLE_DEVELOPER.equals(role));
        return m;
    }
}
