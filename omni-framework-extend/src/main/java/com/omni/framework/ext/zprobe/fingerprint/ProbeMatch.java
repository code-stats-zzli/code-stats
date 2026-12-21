package com.omni.framework.ext.zprobe.fingerprint;

import java.util.Map;

/** 探针命中结果：only 命中时才有实现/版本/握手字段。 */
public record ProbeMatch(
        boolean matched,
        String implementation,
        String version,
        Map<String, Object> raw,
        String evidence) {

    public static ProbeMatch no() {
        return new ProbeMatch(false, null, null, Map.of(), "");
    }

    public static ProbeMatch of(boolean matched, String implementation, String version,
                                Map<String, Object> raw, String evidence) {
        return new ProbeMatch(matched, implementation, version, raw, evidence);
    }
}
