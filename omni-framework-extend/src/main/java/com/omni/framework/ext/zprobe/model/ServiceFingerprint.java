package com.omni.framework.ext.zprobe.model;

import java.util.List;
import java.util.Map;

/** L1 产出：服务的真实身份（不靠端口猜）。 */
public record ServiceFingerprint(
        String serviceType,
        String implementation,
        String version,
        double confidence,
        ProbeKind probeKind,
        Map<String, Object> raw,
        List<Evidence> evidence) {

    public static ServiceFingerprint unknown(String host, int port) {
        return new ServiceFingerprint("unknown", "unknown(" + host + ":" + port + ")",
                null, 0.0, ProbeKind.PORT_PRIOR, Map.of(), List.of());
    }
}
