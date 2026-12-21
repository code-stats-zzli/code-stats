package com.omni.framework.ext.zprobe.model;

import java.util.List;

/**
 * L4 Web 探测结果：Web 路径恒 bestEffort=true。
 *
 * <p>在原有认证结论字段之外，携带 {@link InteractiveDetectResult} 详情
 * （首页 / 登录接口 / 授权方式 / 来源可信度 / 缺失项 / 步骤链）。
 * 7 参构造器保留，历史构造点无需改动，详情默认 null。</p>
 */
public record WebFingerprint(
        AuthMode mode,
        CredentialType credentialType,
        String ssoProvider,
        List<String> authSteps,
        double confidence,
        boolean bestEffort,
        List<Evidence> evidence,
        InteractiveDetectResult detail) {

    /** 兼容旧构造点：不带交互式探测详情。 */
    public WebFingerprint(AuthMode mode, CredentialType credentialType, String ssoProvider,
                          List<String> authSteps, double confidence, boolean bestEffort,
                          List<Evidence> evidence) {
        this(mode, credentialType, ssoProvider, authSteps, confidence, bestEffort, evidence, null);
    }

    /** 基于已有结果附加交互式探测详情。 */
    public WebFingerprint withDetail(InteractiveDetectResult d) {
        return new WebFingerprint(mode, credentialType, ssoProvider, authSteps,
                confidence, bestEffort, evidence, d);
    }

    public static WebFingerprint unknown(String reason) {
        return new WebFingerprint(AuthMode.UNKNOWN, CredentialType.UNKNOWN, null, List.of(),
                0.2, true, List.of(Evidence.of("L4", "web", reason, "")));
    }
}
