package com.omni.business.assistance.auth.filter;

import com.omni.business.assistance.auth.model.AuthConfig;
import com.omni.business.assistance.auth.model.AuthUser;
import com.omni.business.assistance.auth.service.AuthProvider;
import com.omni.business.assistance.auth.service.LocalJsonAuthProvider;
import com.omni.framework.tomcat.connector.Request;
import com.omni.framework.tomcat.connector.Response;
import com.omni.framework.tomcat.filter.Filter;
import com.omni.framework.tomcat.filter.FilterConfig;
import com.omni.framework.tomcat.filter.FilterChain;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 业务层认证过滤器：页面请求通过 token / cookie 校验，未登录跳转登录页；
 * 认证 API 未登录返回 401 JSON。静态资源与登录页放行。
 */
public class AuthFilter implements Filter {
    private static final String[] ASSET_SUFFIXES = {
            ".css", ".js", ".mjs", ".svg", ".png", ".jpg", ".jpeg", ".gif",
            ".webp", ".ico", ".woff", ".woff2", ".ttf", ".eot", ".map"
    };

    @Override
    public void init(FilterConfig config) { }

    @Override
    public void doFilter(Request request, Response response, FilterChain chain) throws Exception {
        AuthProvider provider = LocalJsonAuthProvider.current();
        if (provider == null) {
            chain.doFilter(request, response);
            return;
        }
        AuthConfig cfg = provider.config();
        if (cfg == null || !cfg.enabled) {
            chain.doFilter(request, response);
            return;
        }

        String uri = request.getUri() == null ? "/" : request.getUri();
        if (isPublic(uri, cfg)) {
            chain.doFilter(request, response);
            return;
        }

        AuthUser user = provider.current(extractToken(request, cfg));
        if (user != null) {
            request.setAttribute("authUser", user);
            response.setHeader("Cache-Control", "no-store");
            chain.doFilter(request, response);
            return;
        }

        if (isAuthApi(uri)) {
            response.setStatus(401, "Unauthorized");
            response.setContentType("application/json; charset=utf-8");
            response.setHeader("Cache-Control", "no-store");
            response.write("{\"success\":false,\"authenticated\":false,\"error\":\"未登录或凭证已过期\"}");
            response.send();
            return;
        }

        if (isPage(uri)) {
            String current = uri + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
            String location = request.getContextPath() + cfg.loginPath + "?redirect="
                    + URLEncoder.encode(current, StandardCharsets.UTF_8.name());
            response.sendRedirect(location);
            return;
        }

        // 非页面 API 保持原有行为，避免影响第三方工具与工作节点调用
        chain.doFilter(request, response);
    }

    @Override
    public void destroy() { }

    private boolean isPublic(String uri, AuthConfig cfg) {
        String u = uri.toLowerCase(Locale.ROOT);
        if (u.equals("/favicon.ico")) return true;
        if (u.startsWith("/assets/") || u.startsWith("/login/")) return true;
        if (cfg.loginPath != null && u.equals(cfg.loginPath.toLowerCase(Locale.ROOT))) return true;
        for (String s : ASSET_SUFFIXES) {
            if (u.endsWith(s)) return true;
        }
        if (u.equals("/auth/api/login") || u.equals("/auth/api/current")) return true;
        return false;
    }

    private boolean isAuthApi(String uri) {
        return uri.startsWith("/auth/api/");
    }

    private boolean isPage(String uri) {
        String u = uri.toLowerCase(Locale.ROOT);
        return u.endsWith(".html") || u.equals("/") || u.equals("/demo") || u.equals("/index");
    }

    public static String extractToken(Request req, AuthConfig cfg) {
        String name = cfg.tokenName == null || cfg.tokenName.isEmpty() ? "omniToken" : cfg.tokenName;
        String v = trimToNull(req.getHeader(name));
        if (v == null) {
            String auth = trimToNull(req.getHeader("Authorization"));
            if (auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
                v = trimToNull(auth.substring(7));
            }
        }
        if (v == null) {
            for (Request.Cookie c : req.getCookies()) {
                if (c != null && name.equalsIgnoreCase(c.getName())) {
                    v = trimToNull(c.getValue());
                    if (v != null) break;
                }
            }
        }
        if (v == null) v = trimToNull(req.getParameter(name));
        return v;
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
