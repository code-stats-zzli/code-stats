package com.omni.framework.ext.zprobe.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CAS 登录探测详情：从重定向链和登录页抽取的六步握手关键字段。
 *
 * <p>对照 MUCP {@code CasAuthFlow} 的输入要求，逐项标注来源与可信度：</p>
 * <ol>
 *   <li>loginUrl：CAS 登录地址（含 service 参数模板）；</li>
 *   <li>serviceUrl：业务回跳地址（service 参数解码后）；</li>
 *   <li>validateUrl：票据校验端点（/serviceValidate 或 /p3/serviceValidate）；</li>
 *   <li>formAction / hiddenFields：登录表单动态字段（execution / lt / _eventId）；</li>
 *   <li>usernameField / passwordField / captchaField：可提交字段；</li>
 *   <li>ticketParam / cookieNames：票据参数名与会话 Cookie（CASTGC / JSESSIONID）。</li>
 * </ol>
 * <p>任何字段拿不到都进 missing，不臆造；detected 表示是否命中 CAS 指纹。</p>
 */
public record CasDetail(
        boolean detected,
        String loginUrl,
        String serviceUrl,
        String validateUrl,
        String ticketParam,
        String formAction,
        String formMethod,
        Map<String, String> hiddenFields,
        String usernameField,
        String passwordField,
        String captchaField,
        List<String> cookieNames,
        List<String> redirectChain,
        FindingSource source,
        int confidence,
        List<String> missing) {

    public static CasDetail notDetected() {
        return new CasDetail(false, "", "", "", "ticket", "", "", Map.of(),
                "", "", "", List.of(), List.of(), FindingSource.NONE, 0, List.of());
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("detected", detected);
        m.put("loginUrl", loginUrl);
        m.put("serviceUrl", serviceUrl);
        m.put("validateUrl", validateUrl);
        m.put("ticketParam", ticketParam);
        m.put("formAction", formAction);
        m.put("formMethod", formMethod);
        m.put("hiddenFields", hiddenFields);
        m.put("usernameField", usernameField);
        m.put("passwordField", passwordField);
        m.put("captchaField", captchaField);
        m.put("cookieNames", cookieNames);
        m.put("redirectChain", redirectChain);
        m.put("source", source.name());
        m.put("sourceLabel", source.label());
        m.put("confidence", confidence);
        m.put("missing", missing);
        return m;
    }
}
