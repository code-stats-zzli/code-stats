package com.omni.framework.ext.zprobe.model;

import java.util.List;
import java.util.Map;

/** L2/L3/L4 产出：认证机制 + 边界标注。 */
public record AuthResult(
        AuthMode mode,
        CredentialType credentialType,
        String mechanism,
        Map<String, Object> details,
        double confidence,
        boolean bestEffort,
        Clarity clarity,
        List<Evidence> evidence) {

    public static AuthResult unknown(String reason) {
        return new AuthResult(AuthMode.UNKNOWN, CredentialType.UNKNOWN, null, Map.of(),
                0.2, true, Clarity.UNKNOWN,
                List.of(Evidence.of("L4", "web", reason, "")));
    }
}
