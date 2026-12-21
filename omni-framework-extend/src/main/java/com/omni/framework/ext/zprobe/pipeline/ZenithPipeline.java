package com.omni.framework.ext.zprobe.pipeline;

import com.omni.framework.ext.zprobe.auth.AuthExtractor;
import com.omni.framework.ext.zprobe.auth.AuthExtractorRegistry;
import com.omni.framework.ext.zprobe.config.ZprobeConfig;
import com.omni.framework.ext.zprobe.fingerprint.ProbeConnectionFactory;
import com.omni.framework.ext.zprobe.fingerprint.ProtocolRegistry;
import com.omni.framework.ext.zprobe.guard.RateLimiter;
import com.omni.framework.ext.zprobe.guard.ScopeGuard;
import com.omni.framework.ext.zprobe.model.*;
import com.omni.framework.ext.zprobe.web.BrowserProbe;
import com.omni.framework.ext.zprobe.web.WebAuthProbe;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** L1→L5 主编排：照形 → 照性 → 补照 → 尽力照 → 归明。 */
public final class ZenithPipeline {

    private final ProtocolRegistry registry;
    private final AuthExtractorRegistry extractors;
    private final ClarityJudge judge = new ClarityJudge();
    private final ScopeGuard guard;
    private final RateLimiter limiter;
    private final ProbeConnectionFactory factory;
    private final ZprobeConfig config;
    private final FastPathExecutor fastPath;
    private final L3Executor l3;
    private final L4Executor l4;

    public ZenithPipeline(ProbeConnectionFactory factory, BrowserProbe browser,
                          ScopeGuard guard, ZprobeConfig config) {
        this.registry = new ProtocolRegistry();
        this.extractors = new AuthExtractorRegistry();
        this.factory = factory;
        this.guard = guard;
        this.config = config;
        this.limiter = new RateLimiter(config.getMinIntervalMs());
        this.fastPath = new FastPathExecutor(extractors);
        this.l3 = new L3Executor(fastPath);
        WebAuthProbe web = new WebAuthProbe(config.isBrowserEnabled() ? browser : null);
        this.l4 = new L4Executor(web, config.isDeepEnabled());
    }

    public ZenithResult run(String target) {
        return run(target, null);
    }

    /** 带首选协议的探测：preferred 会收窄 L1 探针范围（如 WEB 只跑 http），大幅加速。 */
    public ZenithResult run(String target, String preferred) {
        Target t = parseTarget(target);
        guard.verify(t.host, t.port);
        List<Evidence> trace = new ArrayList<>();
        if (!limiter.acquire(t.host + ":" + t.port)) {
            trace.add(Evidence.of("L0", "guard:rate", "触发限速（本次仍继续，已记录）",
                    "minIntervalMs=" + config.getMinIntervalMs()));
        }

        ServiceFingerprint fp;
        try {
            fp = registry.identify(t.host, t.port, factory, config.getTimeoutMs(), trace, preferred);
        } catch (IOException e) {
            fp = null;
            trace.add(Evidence.of("L1", "tcp", "连接或探针失败：" + e.getMessage(), ""));
        }
        if (fp == null) {
            String prior = config.getPortPrior().get(t.port);
            fp = prior == null
                    ? ServiceFingerprint.unknown(t.host, t.port)
                    : ProtocolRegistry.portPrior(t.host, t.port, prior, 0.5, trace);
        }

        Clarity clarity = judge.judgeSafe(fp);
        AuthResult auth = switch (clarity) {
            case EXPLICIT -> fastPath.execute(fp);
            case SEMI_EXPLICIT -> l3.execute(fp);
            default -> {
                // IMPLICIT/UNKNOWN：先看有没有专用提取器（如 ES 的 X-Pack 信号），
                // 没有明确结论才降级到 L4 Web 尽力照
                AuthExtractor extractor = extractors.find(fp.serviceType());
                AuthResult direct = extractor == null ? null : extractor.extract(fp);
                yield direct != null && direct.mode() != AuthMode.UNKNOWN
                        ? direct : l4.execute(fp, t.host, t.port, factory);
            }
        };

        double overall = fp.confidence() * (0.6 + 0.4 * Math.max(0, auth.confidence()));
        if (auth.bestEffort()) {
            overall *= 0.9;
        }
        overall = Math.max(0, Math.min(1, overall));

        return new ZenithResult(t.host + ":" + t.port, fp, auth, auth.bestEffort(),
                overall, mergeEvidence(fp, auth), Instant.now());
    }

    /** 两条证据链都带过 trace，按四元组去重后输出。 */
    private static List<Evidence> mergeEvidence(ServiceFingerprint fp, AuthResult auth) {
        Map<String, Evidence> unique = new LinkedHashMap<>();
        for (Evidence e : fp.evidence()) {
            unique.putIfAbsent(key(e), e);
        }
        for (Evidence e : auth.evidence()) {
            unique.putIfAbsent(key(e), e);
        }
        return List.copyOf(unique.values());
    }

    private static String key(Evidence e) {
        return e.layer() + "|" + e.source() + "|" + e.summary() + "|" + e.rawSnippet();
    }

    /** 探测引擎自身信息，供 REST 的 meta 展示。 */
    public Map<String, Object> descriptor() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("probeIds", registry.probes().stream().map(p -> p.protocol()).toList());
        out.put("extractors", extractors != null ? "registered" : "none");
        out.put("mode", config.isLive() ? "live" : "replay");
        out.put("timeoutMs", config.getTimeoutMs());
        out.put("maxProbeKind", config.getMaxProbeKind().name());
        return out;
    }

    private static Target parseTarget(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("目标不能为空");
        }
        String value = raw.trim();
        boolean https = value.toLowerCase().startsWith("https://");
        if (value.toLowerCase().startsWith("http://")) {
            value = value.substring(7);
        } else if (https) {
            value = value.substring(8);
        }
        int slash = value.indexOf('/');
        if (slash > 0) {
            value = value.substring(0, slash);
        }
        int colon = value.lastIndexOf(':');
        String host = colon > 0 ? value.substring(0, colon) : value;
        int port = colon > 0 ? Integer.parseInt(value.substring(colon + 1)) : (https ? 443 : 80);
        return new Target(host, port);
    }

    private record Target(String host, int port) {}
}
