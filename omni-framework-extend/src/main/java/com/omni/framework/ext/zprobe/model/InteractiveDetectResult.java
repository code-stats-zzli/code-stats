package com.omni.framework.ext.zprobe.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * L4 Web 交互式探测的聚合结果，与 omni-dev MucpInteractiveDetectService 出参同构：
 * summary / steps / findings / home / loginEndpoint / authScheme / loginAttempt / missing / confidence。
 *
 * <p>每项发现都带来源与可信度；findings 与详情对象互补——findings 便于程序消费，
 * 详情对象便于 UI 展示。综合可信度由首页 / 登录接口 / 授权方式三项加权平均得到。</p>
 *
 * <p>在原有维度之上扩展两项"为后续认证提供关键信息"的产出（均向后兼容）：
 * {@link #cas} 是 CAS 登录链路的六步握手字段，{@link #handoff} 是可直接喂给
 * MUCP AuthEngine 的认证交接参数。原 10 参构造器保留，旧调用点无需改动。</p>
 */
public record InteractiveDetectResult(
        boolean enabled,
        String summary,
        List<DetectStep> steps,
        Map<String, Finding> findings,
        HomePageInfo home,
        LoginEndpoint loginEndpoint,
        AuthScheme authScheme,
        Map<String, Object> loginAttempt,
        List<String> missing,
        int confidence,
        CasDetail cas,
        AuthHandoff handoff) {

    /** 兼容旧调用点：不带 CAS / 交接信息，默认 null 与 empty。 */
    public InteractiveDetectResult(boolean enabled, String summary, List<DetectStep> steps,
                                   Map<String, Finding> findings, HomePageInfo home,
                                   LoginEndpoint loginEndpoint, AuthScheme authScheme,
                                   Map<String, Object> loginAttempt, List<String> missing,
                                   int confidence) {
        this(enabled, summary, steps, findings, home, loginEndpoint, authScheme,
                loginAttempt, missing, confidence, null, AuthHandoff.empty());
    }

    public static InteractiveDetectResult disabled() {
        return new InteractiveDetectResult(false,
                "未开启交互探测，结果仅来自静态指纹与目录配置。",
                List.of(), Map.of(), null, null, null, Map.of("attempted", false, "result", "skip"),
                List.of("交互探测未启用"), 0, null, AuthHandoff.empty());
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", enabled);
        m.put("summary", summary);
        m.put("confidence", confidence);

        List<Map<String, Object>> stepMaps = new ArrayList<>();
        for (DetectStep s : steps) {
            stepMaps.add(s.toMap());
        }
        m.put("steps", stepMaps);

        Map<String, Map<String, Object>> findingMaps = new LinkedHashMap<>();
        findings.forEach((k, v) -> findingMaps.put(k, v.toMap()));
        m.put("findings", findingMaps);

        m.put("home", home == null ? Map.of() : home.toMap());
        m.put("loginEndpoint", loginEndpoint == null ? Map.of() : loginEndpoint.toMap());
        m.put("authScheme", authScheme == null ? Map.of() : authScheme.toMap());
        m.put("loginAttempt", loginAttempt == null ? Map.of() : loginAttempt);
        m.put("missing", missing == null ? List.of() : missing);
        m.put("cas", cas == null ? Map.of() : cas.toMap());
        m.put("handoff", handoff == null ? AuthHandoff.empty().toMap() : handoff.toMap());
        return m;
    }
}
