package com.omni.framework.zprobe.model;

import java.util.List;

/** L4 Web 探测结果：Web 路径恒 bestEffort=true。 */
public record WebFingerprint(
        AuthMode mode,
        CredentialType credentialType,
        String ssoProvider,
        List<String> authSteps,
        double confidence,
        boolean bestEffort,
        List<Evidence> evidence) {

    public static WebFingerprint unknown(String reason) {
        return new WebFingerprint(AuthMode.UNKNOWN, CredentialType.UNKNOWN, null, List.of(),
                0.2, true, List.of(Evidence.of("L4", "web", reason, "")));
    }
}
