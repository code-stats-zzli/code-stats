package com.omni.business.assistance.mucp.service;

import com.omni.framework.mucp.probe.ProbeEngine;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.zprobe.config.ZprobeConfig;
import com.omni.framework.zprobe.conn.ProbeConnection;
import com.omni.framework.zprobe.conn.SocketProbeConnection;
import com.omni.framework.zprobe.fingerprint.ProbeConnectionFactory;
import com.omni.framework.zprobe.guard.ScopeGuard;
import com.omni.framework.zprobe.model.AuthMode;
import com.omni.framework.zprobe.model.AuthResult;
import com.omni.framework.zprobe.model.Evidence;
import com.omni.framework.zprobe.model.ServiceFingerprint;
import com.omni.framework.zprobe.model.ZenithResult;
import com.omni.framework.zprobe.mucp.ZprobeProbeEngine;
import com.omni.framework.zprobe.pipeline.ZenithPipeline;
import com.omni.framework.zprobe.web.ReplayBrowserProbe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一底层探测服务：以 zprobe 五层管线（照形→照性→补照→尽力照→归明）作为 omni-dev
 * 连接器的唯一底层探测内核，合并旧探测能力，输出可解释的「探测过程」与认证结论。
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li>live 模式跑真实主动探针（不引入任何驱动，手写最小 Socket 字节）；</li>
 *   <li>ScopeGuard 放行（目标合法性由连接器 UI/调用方约束），保留每目标限速；</li>
 *   <li>把 zprobe 的 Evidence 证据链转成前端可逐步展示的 trace；</li>
 *   <li>认证机制映射到 omni-dev Web 授权策略 id（含 CAS / 5 种内置）；</li>
 *   <li>对外暴露 {@link ProbeEngine}（ZprobeProbeEngine），可替换 MUCP 默认引擎。</li>
 * </ul>
 */
@Service
public class ZprobeUnifiedService {

    private static final Logger LOG = LoggerFactory.getLogger(ZprobeUnifiedService.class);

    private final ZenithPipeline pipeline;
    private final ZprobeProbeEngine probeEngine;

    public ZprobeUnifiedService() {
        ZprobeConfig config = new ZprobeConfig();
        config.setLive(true);
        config.setAllow(List.of());          // 放行：域名/内网均由调用方约束
        config.setBrowserEnabled(false);     // 无 Playwright，使用回放浏览器兜底
        config.setDeepEnabled(false);
        config.setMinIntervalMs(0);          // 连接器按需调用，不做跨调用限速
        config.setTimeoutMs(600);            // 主动探针建连超时：本地/内网 600ms 足够，避免 18 探针串行过慢
        ProbeConnectionFactory factory = new ProbeConnectionFactory() {
            @Override
            public ProbeConnection open(String host, int port) throws java.io.IOException {
                return new SocketProbeConnection(host, port, config.getTimeoutMs());
            }
        };
        this.pipeline = new ZenithPipeline(factory, new ReplayBrowserProbe(),
                new ScopeGuard(List.of()), config);
        this.probeEngine = new ZprobeProbeEngine(pipeline);
    }

    /** 供 MUCP Runtime 替换 DefaultProbeEngine 使用。 */
    public ProbeEngine probeEngine() {
        return probeEngine;
    }

    /** 引擎描述：探针清单、模式等。 */
    public Map<String, Object> descriptor() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.putAll(pipeline.descriptor());
        out.put("unified", true);
        out.put("layers", List.of("L1 照形", "L2 照性", "L3 补照", "L4 尽力照", "L5 归明"));
        return out;
    }

    /**
     * 统一探测：跑五层管线，返回结构化结论 + 可展示的探测过程。
     */
    public Map<String, Object> probe(String host, int port) {
        return probe(host, port, null);
    }

    /** 带首选协议的统一探测：WEB 传 "http" 只跑 HTTP 探针，避免 18 探针串行超时。 */
    public Map<String, Object> probe(String host, int port, String preferred) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("endpoint", host + ":" + port);
        long start = System.currentTimeMillis();
        try {
            ZenithResult result = pipeline.run(host + ":" + port, preferred);
            ServiceFingerprint fp = result.service();
            AuthResult auth = result.auth();

            out.put("serviceType", fp == null ? "" : fp.serviceType());
            out.put("implementation", fp == null ? "" : fp.implementation());
            out.put("version", fp == null ? "" : fp.version());
            out.put("serviceConfidence", fp == null ? 0 : fp.confidence());
            out.put("authMode", auth == null ? AuthMode.UNKNOWN.name() : auth.mode().name());
            out.put("authMechanism", auth == null ? "" : nullToEmpty(auth.mechanism()));
            out.put("authConfidence", auth == null ? 0 : auth.confidence());
            out.put("credentialType", auth == null ? "" :
                    (auth.credentialType() == null ? "" : auth.credentialType().name()));
            out.put("clarity", auth == null ? "" :
                    (auth.clarity() == null ? "" : auth.clarity().name()));
            out.put("bestEffort", result.bestEffort());
            out.put("overallConfidence", result.overallConfidence());
            out.put("authStrategy", auth == null ? "none" : authStrategy(auth.mode()));
            out.put("needsCredential", auth != null && auth.mode() != AuthMode.NO_AUTH);
            out.put("connectorId", connectorOf(fp == null ? "" : fp.serviceType()));
            out.put("success", true);
            out.put("trace", traceOf(result.evidence()));
        } catch (Exception e) {
            LOG.warn("zprobe 统一探测失败 {}:{} -> {}", host, port, e.getMessage());
            out.put("success", false);
            out.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            out.put("trace", traceOf(List.of()));
        }
        out.put("elapsedMs", System.currentTimeMillis() - start);
        return out;
    }

    /** 只取探测过程（供智能探测步骤合并展示）。 */
    public List<Map<String, Object>> trace(String host, int port) {
        Map<String, Object> r = probe(host, port);
        Object t = r.get("trace");
        return t instanceof List ? (List<Map<String, Object>>) t : new ArrayList<Map<String, Object>>();
    }

    /** 把 Evidence 证据链转成前端可逐步展示的过程列表。 */
    private static List<Map<String, Object>> traceOf(List<Evidence> evidence) {
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        if (evidence == null) return steps;
        for (Evidence e : evidence) {
            Map<String, Object> s = new LinkedHashMap<String, Object>();
            s.put("layer", e.layer());
            s.put("source", e.source());
            s.put("summary", e.summary());
            s.put("raw", e.rawSnippet());
            s.put("status", statusOf(e.summary()));
            steps.add(s);
        }
        return steps;
    }

    private static String statusOf(String summary) {
        if (summary == null) return "info";
        String s = summary.toLowerCase();
        if (s.contains("失败") || s.contains("未找到") || s.contains("未命中") || s.contains("错误")) return "fail";
        if (s.contains("鉴权") || s.contains("authenticate") || s.contains("重定向") || s.contains("登录")) return "ok";
        if (s.contains("限速") || s.contains("兜底") || s.contains("推断") || s.contains("尽力")) return "warn";
        return "info";
    }

    /** zprobe AuthMode → omni-dev Web 授权策略 id（7 种内置 + CAS）。 */
    public static String authStrategy(AuthMode mode) {
        if (mode == null) return "none";
        switch (mode) {
            case BASIC:
            case NTLM: return "basic";
            case CAS: return "cas";
            case OAUTH2:
            case SAML:
            case MFA_REQUIRED:
            case FORM_LOGIN: return "form-cookie";
            case NO_AUTH: return "none";
            default: return "password";
        }
    }

    /** zprobe serviceType → omni-dev 连接器大类。 */
    private static String connectorOf(String serviceType) {
        if (serviceType == null) return "";
        if (serviceType.startsWith("http") || "elasticsearch".equals(serviceType)) return "WEB";
        if ("ssh".equals(serviceType)) return "SSH";
        if ("smtp".equals(serviceType) || "imap".equals(serviceType) || "pop3".equals(serviceType)) return "MAIL";
        if ("mysql".equals(serviceType) || "mariadb".equals(serviceType) || "postgresql".equals(serviceType)
                || "mongodb".equals(serviceType) || "redis".equals(serviceType)
                || "memcached".equals(serviceType)) return "DATABASE";
        return "";
    }

    private static String nullToEmpty(String s) { return s == null ? "" : s; }
}
