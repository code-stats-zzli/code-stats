package com.omni.framework.ext.zprobe.web;

import com.omni.framework.ext.zprobe.conn.HttpResponse;
import com.omni.framework.ext.zprobe.model.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** L4.1 静态指纹：响应头 / 状态码 / HTML 静态内容，零浏览器依赖。 */
public final class StaticFingerprinter {

    private StaticFingerprinter() {}

    public static WebFingerprint fingerprint(HttpResponse resp) {
        List<Evidence> ev = new ArrayList<>();
        String wwwAuth = resp.header("WWW-Authenticate");
        String loc = resp.header("Location");
        String body = resp.body();

        if (wwwAuth != null && wwwAuth.toLowerCase().startsWith("basic")) {
            return web(AuthMode.BASIC, CredentialType.USERNAME_PASSWORD, null, 0.95,
                    List.of(Evidence.of("L4.1", "header", "WWW-Authenticate: Basic", wwwAuth)));
        }
        if (wwwAuth != null && (wwwAuth.toUpperCase().contains("NTLM")
                || wwwAuth.toUpperCase().contains("NEGOTIATE"))) {
            return web(AuthMode.NTLM, CredentialType.USERNAME_PASSWORD, null, 0.95,
                    List.of(Evidence.of("L4.1", "header", "WWW-Authenticate: NTLM/Negotiate", wwwAuth)));
        }

        if (loc != null) {
            String lower = loc.toLowerCase();
            if (lower.contains("accounts.google.com") || lower.contains("oauth2/authorize")
                    || (lower.contains("authorize") && lower.contains("client_id"))) {
                return web(AuthMode.OAUTH2, CredentialType.EMAIL, "Google/IdP", 0.9,
                        List.of(Evidence.of("L4.1", "redirect", "302 → OAuth authorize", loc)));
            }
            if (lower.contains("/cas/login") || (lower.contains("cas") && lower.contains("login"))) {
                return web(AuthMode.CAS, CredentialType.USERNAME_PASSWORD, "自建CAS", 0.85,
                        List.of(Evidence.of("L4.1", "redirect", "302 → CAS 登录页", loc)));
            }
        }

        String setCookie = resp.header("Set-Cookie");
        if (setCookie != null && setCookie.toUpperCase().contains("JSESSIONID")) {
            ev.add(Evidence.of("L4.1", "header", "JSESSIONID 暗示 Java 表单会话", setCookie));
        }
        if (body.toLowerCase().contains("samlrequest")) {
            ev.add(Evidence.of("L4.1", "html", "存在 SAMLRequest", "SAMLRequest"));
        }
        if (body.contains("type=\"password\"") || body.contains("type='password'")) {
            ev.add(Evidence.of("L4.1", "html", "存在密码输入框", "input[type=password]"));
        }
        if (!ev.isEmpty()) {
            AuthMode mode = body.toLowerCase().contains("samlrequest") ? AuthMode.SAML
                    : AuthMode.FORM_LOGIN;
            return web(mode, CredentialType.USERNAME_PASSWORD, null, 0.6, ev);
        }
        return WebFingerprint.unknown("L4.1 静态扫描未命中明确认证信号");
    }

    private static WebFingerprint web(AuthMode mode, CredentialType cred, String sso,
                                      double confidence, List<Evidence> ev) {
        return new WebFingerprint(mode, cred, sso, List.of(mode.name()), confidence, true, ev);
    }
}
