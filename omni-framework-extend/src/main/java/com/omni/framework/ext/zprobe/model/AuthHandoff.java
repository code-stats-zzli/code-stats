package com.omni.framework.ext.zprobe.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 认证交接信息：探测结论 → MUCP 认证引擎可直接消费的关键输入。
 *
 * <p>zprobe 只做探测，不替代认证。但"知道是什么认证"还不够——要真正跑通后续认证
 * （尤其 CAS 六步流），必须同时交出一组关键字段。本模型与 MUCP auth 包同构，
 * 让调用方无需猜字段即可驱动 {@code AuthEngine.prepared/verifyDirect}：</p>
 * <ul>
 *   <li>{@code scheme} 对应 MUCP {@code AuthScheme.code()}（form-cookie/token-header/basic/api-key/password/none）；</li>
 *   <li>{@code flow} 对应 MUCP {@code AuthFlow.id()}（如 cas）；</li>
 *   <li>{@code challenge} 对应 MUCP {@code ChallengeType}（NONE/REDIRECT/IMAGE_CAPTCHA...）；</li>
 *   <li>{@code flowOptions} 对应 {@code FlowOptions}（如 cas 的 loginUrl/serviceUrl）；</li>
 *   <li>{@code attemptData} 对应 {@code attempt.data}（cas.loginUrl/cas.serviceUrl/hidden:* 等）；</li>
 *   <li>{@code missing} 列出运行认证仍缺的项，绝不把 bestEffort 结论伪装成可用凭据。</li>
 * </ul>
 *
 * <p>这是"探测 → 认证"的关键交接层，也是本次扩展相对原五种授权方式探测的核心增强。
 * 所有字段带来源与可信度，缺失项显式列出。</p>
 */
public record AuthHandoff(
        String scheme,
        String flow,
        String challenge,
        Map<String, String> flowOptions,
        Map<String, String> attemptData,
        String usernameField,
        String passwordField,
        boolean ready,
        String source,
        int confidence,
        String evidence,
        List<String> missing) {

    /** 旧调用点/无交接场景：显式标注未就绪，不伪造任何参数。 */
    public static AuthHandoff empty() {
        return new AuthHandoff("", "", "NONE", Map.of(), Map.of(), "", "", false,
                FindingSource.NONE.name(), 0, "无可交接的认证参数", List.of("认证交接信息缺失"));
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scheme", scheme);
        m.put("flow", flow);
        m.put("challenge", challenge);
        m.put("flowOptions", flowOptions);
        m.put("attemptData", attemptData);
        m.put("usernameField", usernameField);
        m.put("passwordField", passwordField);
        m.put("ready", ready);
        m.put("source", source);
        m.put("confidence", confidence);
        m.put("evidence", evidence);
        m.put("missing", missing);
        return m;
    }
}
