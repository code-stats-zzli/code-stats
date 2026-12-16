package com.omni.framework.zprobe.web;

import com.omni.framework.zprobe.conn.HttpResponse;
import com.omni.framework.zprobe.conn.ProbeConnection;
import com.omni.framework.zprobe.fingerprint.ProbeConnectionFactory;
import com.omni.framework.zprobe.model.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** L4 编排：静态 → 交互（可选浏览器）→ 深度，能停即停，全部 bestEffort=true。 */
public final class WebAuthProbe {

    private final BrowserProbe browser;

    public WebAuthProbe(BrowserProbe browser) {
        this.browser = browser;
    }

    public WebFingerprint probe(ServiceFingerprint fp, String host, int port,
                                ProbeConnectionFactory factory, boolean deepEnabled) {
        List<Evidence> trace = new ArrayList<>(fp == null ? List.of() : fp.evidence());
        HttpResponse resp = httpOf(fp, host, port, factory, trace);
        WebFingerprint result = StaticFingerprinter.fingerprint(resp);
        trace.addAll(result.evidence());

        // L4.1 已拿到高置信结论（Basic/NTLM/CAS/OAuth 重定向），能停即停
        if (result.confidence() >= 0.85) {
            return withTrace(result, trace);
        }

        // L4.2 交互探测（可选，无头浏览器）
        if (browser != null && browser.available()) {
            WebFingerprint interactive = browser.probe("http://" + host + ":" + port + "/");
            if (interactive != null && interactive.confidence() > result.confidence()) {
                trace.addAll(interactive.evidence());
                return withTrace(interactive, trace);
            }
        }

        // L4.3 深度：单次无效凭证，只在明确有表单时启用
        if (deepEnabled && result.mode() == AuthMode.FORM_LOGIN) {
            String body = resp.body();
            String userField = body.contains("name=\"username\"") ? "username" : "user";
            String passField = body.contains("name=\"password\"") ? "password" : "passwd";
            try (ProbeConnection conn = factory.open(host, port)) {
                WebFingerprint deep = ErrorDiffProbe.probe(conn, "/login", userField, passField);
                trace.addAll(deep.evidence());
                return withTrace(deep, trace);
            } catch (IOException e) {
                trace.add(Evidence.of("L4.3", "http:post", "深度探测失败：" + e.getMessage(), ""));
            }
        }
        return withTrace(result, trace);
    }

    private HttpResponse httpOf(ServiceFingerprint fp, String host, int port,
                                ProbeConnectionFactory factory, List<Evidence> trace) {
        if (fp != null && fp.raw().get("status") instanceof Integer status) {
            @SuppressWarnings("unchecked")
            Map<String, String> headers = (Map<String, String>) fp.raw().getOrDefault("headers", Map.of());
            return new HttpResponse(status, headers, String.valueOf(fp.raw().getOrDefault("body", "")));
        }
        try (ProbeConnection conn = factory.open(host, port)) {
            HttpResponse resp = conn.httpGet("/", Map.of());
            trace.add(Evidence.of("L4.1", "http:get", "主动 GET / 采集响应", "status=" + resp.status()));
            return resp;
        } catch (IOException e) {
            trace.add(Evidence.of("L4.1", "http:get", "HTTP 采集失败：" + e.getMessage(), ""));
            return HttpResponse.of(0, "");
        }
    }

    private static WebFingerprint withTrace(WebFingerprint source, List<Evidence> trace) {
        return new WebFingerprint(source.mode(), source.credentialType(), source.ssoProvider(),
                source.authSteps(), source.confidence(), true, trace);
    }
}
