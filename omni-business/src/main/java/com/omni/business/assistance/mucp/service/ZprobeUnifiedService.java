package com.omni.business.assistance.mucp.service;

import com.omni.framework.ext.mucp.probe.ProbeEngine;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.ext.zprobe.config.ZprobeConfig;
import com.omni.framework.ext.zprobe.conn.ProbeConnection;
import com.omni.framework.ext.zprobe.conn.SocketProbeConnection;
import com.omni.framework.ext.zprobe.fingerprint.ProbeConnectionFactory;
import com.omni.framework.ext.zprobe.guard.ScopeGuard;
import com.omni.framework.ext.zprobe.model.AuthMode;
import com.omni.framework.ext.zprobe.model.AuthResult;
import com.omni.framework.ext.zprobe.model.Evidence;
import com.omni.framework.ext.zprobe.model.ServiceFingerprint;
import com.omni.framework.ext.zprobe.model.ZenithResult;
import com.omni.framework.ext.zprobe.mucp.ZprobeProbeEngine;
import com.omni.framework.ext.zprobe.pipeline.ZenithPipeline;
import com.omni.framework.ext.zprobe.web.ReplayBrowserProbe;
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

            // ===== 最新 zprobe 交互式探测详情（首页 / 登录接口 / 授权方式 / 来源可信度 / 认证交接）=====
            // L4 Executor 已把 InteractiveDetectResult.toMap() 放入 auth.details().interactive。
            Map<String, Object> details = auth == null ? null : auth.details();
            Object interactiveObj = details == null ? null : details.get("interactive");
            Map<String, Object> interactive = interactiveObj instanceof Map
                    ? (Map<String, Object>) interactiveObj : new LinkedHashMap<String, Object>();
            out.put("interactive", interactive);
            out.put("authSteps", details == null ? java.util.Collections.emptyList() : details.get("authSteps"));

            out.put("success", true);
            out.put("trace", traceOf(result.evidence()));
            // 完整探测流程：L1~L5 五层 + 交互式探测步骤链，统一成可逐步展示的有序列表
            out.put("flow", flowOf(result, interactive));
            // 人类可读结论：一句话总结"看到了什么 + 是什么认证 + 可信度 + 缺什么"
            out.put("conclusion", conclusionOf(out, interactive));
        } catch (Exception e) {
            LOG.warn("zprobe 统一探测失败 {}:{} -> {}", host, port, e.getMessage());
            out.put("success", false);
            out.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            out.put("trace", traceOf(List.of()));
        }
        out.put("elapsedMs", System.currentTimeMillis() - start);
        return out;
    }

    /**
     * 把最新 zprobe 探测结果合并进任意一份既有探测结果（MUCP 指纹探测 / 连接器只读探测）。
     * best-effort：zprobe 失败不影响原有字段，只在 result 上补充 zprobe / flow / conclusion。
     *
     * @param result  既有的探测结果 Map（原地补充）
     * @param endpoint host:port 形式的目标端点
     * @param preferred 首选协议（WEB=http；数据库=mysql 等；可空跑全量）
     */
    public void mergeInto(Map<String, Object> result, String endpoint, String preferred) {
        if (result == null || endpoint == null || endpoint.trim().isEmpty()) return;
        try {
            String host = endpoint;
            int port = 80;
            int colon = endpoint.lastIndexOf(':');
            if (colon > 0) {
                host = endpoint.substring(0, colon);
                String ps = endpoint.substring(colon + 1).replaceAll("[^0-9].*$", "");
                if (!ps.isEmpty()) port = Integer.parseInt(ps);
            }
            Map<String, Object> z = probe(host, port, preferred);
            result.put("zprobe", z);
            result.put("flow", z.get("flow"));
            result.put("conclusion", z.get("conclusion"));
        } catch (Exception e) {
            Map<String, Object> zerr = new LinkedHashMap<String, Object>();
            zerr.put("success", false);
            zerr.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            zerr.put("flow", new ArrayList<Map<String, Object>>());
            result.put("zprobe", zerr);
        }
    }

    /** 按连接器大类/系统推断 zprobe 首选协议（收窄探针范围，加速）。 */
    public static String preferredOf(String type, String system) {
        if (type == null) return null;
        String t = type.toLowerCase();
        // 既接受大类（WEB/DATABASE/...），也接受连接器 id（web-connector/database-connector/...）
        if (t.contains("web")) return "http";
        if (t.contains("ssh")) return "ssh";
        if (t.contains("mail")) {
            if (system != null && system.toLowerCase().contains("pop")) return "pop3";
            if (system != null && system.toLowerCase().contains("smtp")) return "smtp";
            return "imap";
        }
        if (t.contains("database") && system != null) {
            String s = system.toLowerCase();
            if (s.contains("postgres")) return "postgresql";
            if (s.contains("mongo")) return "mongodb";
            if (s.contains("redis")) return "redis";
            if (s.contains("oracle")) return "http";
            return "mysql";
        }
        // 只有 system 线索时也能推断（如 mysql / postgresql / ssh）
        if (system != null) {
            String s = system.toLowerCase();
            if (s.contains("mysql") || s.contains("mariadb")) return "mysql";
            if (s.contains("postgres")) return "postgresql";
            if (s.contains("mongo")) return "mongodb";
            if (s.contains("redis")) return "redis";
            if (s.contains("ssh") || s.contains("linux")) return "ssh";
        }
        return null;
    }

    /** 只取探测过程（供智能探测步骤合并展示）。 */
    public List<Map<String, Object>> trace(String host, int port) {
        Map<String, Object> r = probe(host, port);
        Object t = r.get("trace");
        return t instanceof List ? (List<Map<String, Object>>) t : new ArrayList<Map<String, Object>>();
    }

    /**
     * 完整探测流程：把五层证据链与交互式探测步骤链合并为一条有序、可逐步展示的 flow。
     * 每一项含 layer / source / status / summary / raw，前端按序渲染即"完整探测流程"。
     */
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> flowOf(ZenithResult result, Map<String, Object> interactive) {
        List<Map<String, Object>> flow = new ArrayList<Map<String, Object>>();
        // L1~L5 主动探针证据链
        for (Map<String, Object> s : traceOf(result.evidence())) {
            Map<String, Object> step = new LinkedHashMap<String, Object>(s);
            step.put("phase", "device");   // 设备/协议层
            flow.add(step);
        }
        // L4 交互式探测步骤链（首页 → 登录接口 → 授权方式 → 认证交接 → 登录尝试）
        if (interactive != null && interactive.get("steps") instanceof List) {
            for (Object o : (List<Object>) interactive.get("steps")) {
                if (!(o instanceof Map)) continue;
                Map<String, Object> src = (Map<String, Object>) o;
                Map<String, Object> step = new LinkedHashMap<String, Object>();
                step.put("phase", "interactive");
                step.put("layer", "L4");
                step.put("source", str(src.get("sourceLabel"), str(src.get("source"), "")));
                step.put("summary", str(src.get("detail"), ""));
                step.put("raw", str(src.get("value"), ""));
                step.put("status", str(src.get("status"), "info"));
                step.put("confidence", src.get("confidence"));
                flow.add(step);
            }
        }
        return flow;
    }

    /** 人类可读结论：服务是什么 + 认证是什么 + 凭据要求 + 可信度 + 关键缺失。 */
    @SuppressWarnings("unchecked")
    private static String conclusionOf(Map<String, Object> out, Map<String, Object> interactive) {
        StringBuilder sb = new StringBuilder();
        String service = str(out.get("serviceType"), "");
        String impl = str(out.get("implementation"), "");
        if (!service.isEmpty()) {
            sb.append("探测到服务类型 ").append(service)
                    .append(impl.isEmpty() || impl.equals(service) ? "" : "（" + impl + "）");
        } else {
            sb.append("未能识别明确的服务类型");
        }
        String authMode = str(out.get("authMode"), "UNKNOWN");
        String strategy = str(out.get("authStrategy"), "none");
        sb.append("；认证方式 ").append(authMode)
                .append("，映射授权策略 ").append(strategy);
        if (Boolean.TRUE.equals(out.get("needsCredential"))) {
            sb.append("（需要凭证）");
        } else {
            sb.append("（无需凭证）");
        }
        Object conf = out.get("overallConfidence");
        if (conf instanceof Number) {
            sb.append("；综合可信度 ").append(Math.round(((Number) conf).doubleValue() * 100)).append("%");
        }
        // 交互式探测补一句登录接口与首页结论：仅对 Web 类服务有意义，
        // 数据库/SSH/邮箱等端口落入 L4 Web 探测产生的"首页不可访问"属噪声，不拼入结论。
        if (interactive != null && isWebService(service)) {
            String summary = str(interactive.get("summary"), "");
            if (!summary.isEmpty()) sb.append("；").append(summary);
            Object missing = interactive.get("missing");
            if (missing instanceof List && !((List<?>) missing).isEmpty()) {
                sb.append("；待补：").append(((List<?>) missing).size()).append(" 项（详见流程说明）");
            }
        }
        if (Boolean.TRUE.equals(out.get("bestEffort"))) {
            sb.append("。该结论为尽力推断，建议用连接测试进一步验证。");
        } else {
            sb.append("。");
        }
        return sb.toString();
    }

    private static String str(Object v, String def) {
        return v == null ? def : String.valueOf(v);
    }

    /** 服务类型是否属于 Web 类（交互式探测只对 Web 有意义）。 */
    private static boolean isWebService(String service) {
        if (service == null || service.isEmpty()) return true; // 未识别时保留交互信息供参考
        String s = service.toLowerCase();
        return s.contains("http") || s.contains("web") || s.contains("elasticsearch");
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

    /** zprobe serviceType → omni-dev 连接器大类（供 detect 从单次 zprobe 结果综合分类）。 */
    public static String connectorOf(String serviceType) {
        return connectorIdOf(serviceType) == null ? "" : connectorIdOf(serviceType)
                .replace("-connector", "").toUpperCase(java.util.Locale.ROOT);
    }

    /** zprobe serviceType → MUCP connector id。 */
    public static String connectorIdOf(String serviceType) {
        if (serviceType == null) return null;
        String s = serviceType.toLowerCase(java.util.Locale.ROOT);
        if (s.startsWith("http") || "elasticsearch".equals(s)) return "web-connector";
        if ("ssh".equals(s)) return "ssh-connector";
        if ("smtp".equals(s) || "imap".equals(s) || "pop3".equals(s)) return "mail-connector";
        if ("mysql".equals(s) || "mariadb".equals(s) || "postgresql".equals(s)
                || "mongodb".equals(s) || "redis".equals(s) || "memcached".equals(s)
                || "oracle".equals(s)) return "database-connector";
        return null;
    }

    /**
     * 把一次 zprobe 探测结果转成 detect 分类逻辑可消费的「轻量 probe map」：
     * 提供 connector / system / protocol / probeId / confidence / recognized / evidence / sources，
     * 让分类只依赖这一次探测，不再额外跑 MUCP 指纹探测。
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> toProbeMap(Map<String, Object> z) {
        Map<String, Object> p = new LinkedHashMap<String, Object>();
        if (z == null || !Boolean.TRUE.equals(z.get("success"))) {
            p.put("recognized", false);
            p.put("sources", new LinkedHashMap<String, Object>());
            return p;
        }
        String serviceType = str(z.get("serviceType"), "");
        String implementation = str(z.get("implementation"), "");
        String connector = connectorIdOf(serviceType);
        String system = systemKeyOf(serviceType, implementation);
        double conf = z.get("overallConfidence") instanceof Number
                ? ((Number) z.get("overallConfidence")).doubleValue() : 0;
        p.put("connector", connector == null ? "" : connector);
        p.put("system", system);
        p.put("verdictSystem", system);
        p.put("protocol", serviceType);
        p.put("probeId", "zprobe");
        p.put("confidence", conf);
        p.put("recognized", !serviceType.isEmpty() && !"unknown".equalsIgnoreCase(serviceType));
        p.put("evidence", "zprobe 五层管线：" + (implementation.isEmpty() ? serviceType : implementation));
        Object trace = z.get("trace");
        Map<String, Object> sources = new LinkedHashMap<String, Object>();
        if (trace instanceof List) {
            for (Object o : (List<Object>) trace) {
                if (o instanceof Map) {
                    Object src = ((Map<String, Object>) o).get("source");
                    if (src != null) sources.put(String.valueOf(src), "probe");
                }
            }
        }
        p.put("sources", sources);
        return p;
    }

    /** zprobe serviceType + implementation → MUCP system key。 */
    public static String systemKeyOf(String serviceType, String implementation) {
        String s = (serviceType == null ? "" : serviceType).toLowerCase(java.util.Locale.ROOT);
        String impl = (implementation == null ? "" : implementation).toLowerCase(java.util.Locale.ROOT);
        if (s.startsWith("http") || s.contains("web") || "elasticsearch".equals(s)) {
            if (impl.contains("github")) return "github";
            return "generic-http";
        }
        if (s.contains("ssh")) return "linux";
        if (s.contains("smtp") || s.contains("imap") || s.contains("pop3")) return "mail";
        if (s.contains("postgres")) return "postgresql";
        if (s.contains("mongo")) return "mongodb";
        if (s.contains("redis")) return "redis";
        if (s.contains("mysql") || s.contains("mariadb")) return "mysql";
        if (s.contains("oracle")) return "oracle";
        return s.isEmpty() ? "" : s;
    }

    private static String nullToEmpty(String s) { return s == null ? "" : s; }
}
