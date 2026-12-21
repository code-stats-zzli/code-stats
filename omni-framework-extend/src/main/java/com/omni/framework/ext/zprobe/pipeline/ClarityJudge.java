package com.omni.framework.ext.zprobe.pipeline;

import com.omni.framework.ext.zprobe.model.Clarity;
import com.omni.framework.ext.zprobe.model.ServiceFingerprint;

import java.util.List;
import java.util.Map;

/** L2 明确性快判：决定服务走 L2 直出 / L3 补照 / L4 尽力照。 */
public final class ClarityJudge {

    private static final List<String> EXPLICIT = List.of(
            "redis", "mysql", "mariadb", "postgresql", "mongodb", "ssh", "memcached",
            "mqtt", "amqp", "kafka", "rdp");
    private static final List<String> SEMI = List.of(
            "ldap", "smtp", "imap", "pop3", "ftp", "telnet");
    private static final List<String> IMPLICIT = List.of("http", "https", "elasticsearch");

    public Clarity judge(ServiceFingerprint fp) {
        String type = fp == null ? null : fp.serviceType();
        if (type == null) {
            return Clarity.UNKNOWN;
        }
        type = type.toLowerCase();
        if (EXPLICIT.contains(type)) {
            return Clarity.EXPLICIT;
        }
        if (SEMI.contains(type)) {
            return Clarity.SEMI_EXPLICIT;
        }
        if (IMPLICIT.contains(type)) {
            return Clarity.IMPLICIT;
        }
        return Clarity.UNKNOWN;
    }

    /** 端口先验弱结论不允许走 L2 快路径（置信度 0.3~0.55）。 */
    public Clarity judgeSafe(ServiceFingerprint fp) {
        if (fp != null && fp.confidence() < 0.6 && fp.probeKind().name().equals("PORT_PRIOR")) {
            return Clarity.UNKNOWN;
        }
        return judge(fp);
    }

    public static Map<String, String> defaults() {
        return Map.of("EXPLICIT", "L2 直出", "SEMI_EXPLICIT", "L3 补照",
                "IMPLICIT", "L4 尽力照", "UNKNOWN", "L4 兜底");
    }
}
