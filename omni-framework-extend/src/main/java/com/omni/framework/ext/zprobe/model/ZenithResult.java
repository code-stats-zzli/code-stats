package com.omni.framework.ext.zprobe.model;

import java.time.Instant;
import java.util.List;

/** L5 总产出：一个目标的一次完整探测结论。 */
public record ZenithResult(
        String target,
        ServiceFingerprint service,
        AuthResult auth,
        boolean bestEffort,
        double overallConfidence,
        List<Evidence> evidence,
        Instant probedAt) {
}
