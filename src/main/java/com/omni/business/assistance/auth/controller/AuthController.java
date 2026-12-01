package com.omni.business.assistance.auth.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.auth.filter.AuthFilter;
import com.omni.business.assistance.auth.model.AuthConfig;
import com.omni.business.assistance.auth.model.AuthTicket;
import com.omni.business.assistance.auth.model.AuthUser;
import com.omni.business.assistance.auth.service.AuthProvider;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.tomcat.connector.Request;
import com.omni.framework.tomcat.servlet.HttpServletRequest;
import com.omni.framework.tomcat.servlet.HttpServletResponse;
import com.omni.framework.util.JsonUtil;

import java.util.LinkedHashMap;
import java.util.Map;

/** 平台认证与用户管理 API（业务功能） */
@Controller
@RequestMapping("/auth/api")
public class AuthController {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Autowired
    private AuthProvider authProvider;

    /** 登录：成功返回 token，并按配置写入 cookie */
    @RequestMapping("/login")
    @ResponseBody
    public String login(@RequestBody Map<String, Object> body, HttpServletRequest request, HttpServletResponse response) {
        String username = str(body, "username");
        String password = str(body, "password");
        AuthTicket ticket = authProvider.login(username, password);
        if (ticket == null) {
            return err("登录失败：账号不可用或凭证错误");
        }
        AuthConfig cfg = authProvider.config();
        String context = request == null ? "" : request.getContextPath();
        String path = context == null ? "" : context;
        if (path.isEmpty()) path = "/";
        StringBuilder cookie = new StringBuilder();
        cookie.append(cfg.tokenName).append('=').append(ticket.token)
                .append("; Path=").append(path)
                .append("; Max-Age=").append(Math.max(60, cfg.ttlSeconds))
                .append("; SameSite=Lax");
        if ("cookie".equalsIgnoreCase(cfg.mode)) cookie.append("; HttpOnly");
        if (response != null) response.setHeader("Set-Cookie", cookie.toString());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.putAll(ticket.toMap());
        return JsonUtil.toJson(out);
    }

    /** 当前会话信息（未登录也返回 authenticated=false，供前端探测） */
    @RequestMapping("/current")
    @ResponseBody
    public String current(HttpServletRequest request, HttpServletResponse response) {
        AuthConfig cfg = authProvider.config();
        AuthUser user = authProvider.current(AuthFilter.extractToken((Request) request, cfg));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.put("authenticated", user != null);
        out.put("user", user == null ? null : user.toPublicMap());
        out.put("mode", cfg.mode);
        out.put("runtimeMode", cfg.runtimeMode);
        out.put("tokenName", cfg.tokenName);
        out.put("enabled", cfg.enabled);
        if (response != null) response.setHeader("Cache-Control", "no-store");
        return JsonUtil.toJson(out);
    }

    /** 注销：清除服务端 token 与浏览器 cookie */
    @RequestMapping("/logout")
    @ResponseBody
    public String logout(HttpServletRequest request, HttpServletResponse response) {
        AuthConfig cfg = authProvider.config();
        String token = AuthFilter.extractToken((Request) request, cfg);
        authProvider.logout(token);
        if (response != null) {
            String context = request.getContextPath();
            if (context == null || context.isEmpty()) context = "/";
            response.setHeader("Set-Cookie", cfg.tokenName
                    + "=; Path=" + context + "; Max-Age=0; SameSite=Lax");
            response.setHeader("Cache-Control", "no-store");
        }
        return JsonUtil.toJson(ok());
    }

    @RequestMapping("/users")
    @ResponseBody
    public String users() {
        Map<String, Object> out = ok();
        out.put("users", authProvider.listUsers());
        return JsonUtil.toJson(out);
    }

    @RequestMapping("/roles")
    @ResponseBody
    public String roles() {
        Map<String, Object> out = ok();
        out.put("roles", authProvider.roles());
        return JsonUtil.toJson(out);
    }

    @RequestMapping("/user/save")
    @ResponseBody
    public String saveUser(@RequestBody Map<String, Object> body) {
        AuthUser u = MAPPER.convertValue(body, AuthUser.class);
        String password = str(body, "newPassword");
        return JsonUtil.toJson(authProvider.saveUser(u, password));
    }

    @RequestMapping("/user/delete")
    @ResponseBody
    public String deleteUser(@RequestBody Map<String, Object> body) {
        String id = str(body, "id");
        boolean removed = authProvider.deleteUser(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", removed);
        if (!removed) out.put("error", "删除失败：用户不存在，或不允许删除最后一个超级管理员");
        return JsonUtil.toJson(out);
    }

    @RequestMapping("/config")
    @ResponseBody
    public String config() {
        Map<String, Object> out = ok();
        out.put("config", authProvider.config().toMap());
        return JsonUtil.toJson(out);
    }

    @RequestMapping("/config/save")
    @ResponseBody
    public String saveConfig(@RequestBody Map<String, Object> body) {
        AuthConfig cfg = MAPPER.convertValue(body, AuthConfig.class);
        authProvider.saveConfig(cfg);
        Map<String, Object> out = ok();
        out.put("config", authProvider.config().toMap());
        return JsonUtil.toJson(out);
    }

    private static String str(Map<String, Object> m, String key) {
        if (m == null) return null;
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static Map<String, Object> ok() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        return m;
    }

    private static String err(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return JsonUtil.toJson(m);
    }
}
