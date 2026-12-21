package com.omni.framework.ext.zprobe.web;

import com.omni.framework.ext.zprobe.model.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * L4.2 浏览器回放：录制好的「渲染后观测」结果，与 Playwright 实现同模型输出。
 * 让 CAS / SAML / MFA 这类只有交互后才显现的信号在离线 demo 中也可复现。
 */
public final class ReplayBrowserProbe implements BrowserProbe {

    private final Map<String, WebFingerprint> recorded = new LinkedHashMap<>();

    public ReplayBrowserProbe() {
        recorded.put("10.0.1.13:8080", web(AuthMode.CAS,
                "回跳 ticket=ST-12345，终点 /cas/login", "https://sso.example.com/cas/login?ticket=ST-12345", "自建CAS", 0.92));
        recorded.put("10.0.1.15:8080", web(AuthMode.SAML,
                "网络 POST 含 SAMLRequest", "POST https://idp.example.com/sso SAMLRequest=...", "Keycloak", 0.9));
        recorded.put("10.0.1.17:8080", web(AuthMode.MFA_REQUIRED,
                "密码框 + 验证码/MFA 文案", "input[type=password] + text=验证码", null, 0.9));
    }

    @Override public boolean available() { return true; }

    @Override
    public WebFingerprint probe(String url) {
        String key = url.replace("http://", "").replace("https://", "");
        int slash = key.indexOf('/');
        if (slash > 0) {
            key = key.substring(0, slash);
        }
        return recorded.getOrDefault(key,
                WebFingerprint.unknown("浏览器回放样本中无该端点的交互记录"));
    }

    private static WebFingerprint web(AuthMode mode, String summary, String raw,
                                      String sso, double confidence) {
        return new WebFingerprint(mode,
                mode == AuthMode.OAUTH2 ? CredentialType.EMAIL : CredentialType.USERNAME_PASSWORD,
                sso, List.of(mode.name()), confidence, true,
                List.of(Evidence.of("L4.2", "replay:dom", summary, raw)));
    }
}
