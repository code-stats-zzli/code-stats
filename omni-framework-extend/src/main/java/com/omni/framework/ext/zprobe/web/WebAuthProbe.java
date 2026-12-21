package com.omni.framework.ext.zprobe.web;

import com.omni.framework.ext.zprobe.conn.HttpResponse;
import com.omni.framework.ext.zprobe.conn.ProbeConnection;
import com.omni.framework.ext.zprobe.fingerprint.ProbeConnectionFactory;
import com.omni.framework.ext.zprobe.model.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * L4 编排：静态 → 交互（可选浏览器）→ 深度，能停即停，全部 bestEffort=true。
 *
 * <p>在认证结论之外，额外执行 {@link InteractiveDetectService} 产出交互式探测详情
 * （首页 / 登录接口 / 授权方式 / 来源可信度 / 缺失项 / 步骤链），附加到 WebFingerprint.detail。</p>
 */
public final class WebAuthProbe {

    private final BrowserProbe browser;
    private final InteractiveDetectService interactive = new InteractiveDetectService();

    public WebAuthProbe(BrowserProbe browser) {
        this.browser = browser;
    }

    public WebFingerprint probe(ServiceFingerprint fp, String host, int port,
                                ProbeConnectionFactory factory, boolean deepEnabled) {
        WebFingerprint core = coreProbe(fp, host, port, factory, deepEnabled);
        // 交互式探测详情：与认证结论正交，任何分叉路径都采集（bestEffort）
        try {
            InteractiveDetectResult detail = interactive.detect(
                    "http://" + host + ":" + port + "/", host, port, factory, null, null);
            return core.withDetail(detail);
        } catch (Exception e) {
            InteractiveDetectResult fail = new InteractiveDetectResult(true,
                    "交互探测失败：" + e.getMessage(), List.of(), Map.of(), null, null, null,
                    Map.of("attempted", false, "result", "error"),
                    List.of("交互探测异常：" + e.getMessage()), 0);
            return core.withDetail(fail);
        }
    }

    /** 原有的静态 → 浏览器 → 深度编排，产出认证结论。 */
    private WebFingerprint coreProbe(ServiceFingerprint fp, String host, int port,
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
            WebFingerprint interactiveResult = browser.probe("http://" + host + ":" + port + "/");
            if (interactiveResult != null && interactiveResult.confidence() > result.confidence()) {
                trace.addAll(interactiveResult.evidence());
                return withTrace(interactiveResult, trace);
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
                source.authSteps(), source.confidence(), true, trace, source.detail());
    }
}
