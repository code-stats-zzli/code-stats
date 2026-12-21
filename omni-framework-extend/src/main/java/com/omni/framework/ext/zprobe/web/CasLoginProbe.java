package com.omni.framework.ext.zprobe.web;

import com.omni.framework.ext.zprobe.conn.HttpResponse;
import com.omni.framework.ext.zprobe.conn.ProbeConnection;
import com.omni.framework.ext.zprobe.model.AuthHandoff;
import com.omni.framework.ext.zprobe.model.CasDetail;
import com.omni.framework.ext.zprobe.model.FindingSource;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CAS 登录探测：从 302 重定向链 + CAS 登录页抽取六步握手的关键字段。
 *
 * <p>对照 MUCP {@code CasAuthFlow} 的输入逐项产出，且每项标注来源与可信度：</p>
 * <pre>
 *   GET login?service → 解析动态表单 → POST 用户名密码 → 捕获 302 ticket
 *     → serviceValidate 校验 → GET service?ticket 收业务 JSESSIONID
 * </pre>
 *
 * <p>解析分两段：</p>
 * <ol>
 *   <li>{@link #parse(String, String, List)} 从重定向 Location 提取 loginUrl / serviceUrl /
 *       validateUrl / ticketParam（纯字符串解析，零网络）；</li>
 *   <li>{@link #enrich(CasDetail, ProbeConnection)} 在同一连接上跟一次 CAS 登录页，
 *       抽取 formAction / hiddenFields（execution / lt / _eventId）/ 字段名 / Cookie 名。
 *       登录页抓取失败不致命——已解析的字段仍有效，缺的项进 missing，绝不臆造。</li>
 * </ol>
 *
 * <p>{@link #handoff(CasDetail)} 把详情映射成 MUCP 可直接消费的 FlowOptions / attempt.data，
 * 这是"探测 → 认证"的交接层。</p>
 */
public final class CasLoginProbe {

    private static final Pattern HIDDEN_INPUT = Pattern.compile(
            "<input\\b[^>]*type\\s*=\\s*['\"]?hidden['\"]?[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern NAME_ATTR = Pattern.compile(
            "\\bname\\s*=\\s*['\"]([^'\"]+)['\"]", Pattern.CASE_INSENSITIVE);
    private static final Pattern VALUE_ATTR = Pattern.compile(
            "\\bvalue\\s*=\\s*['\"]([^'\"]*)['\"]", Pattern.CASE_INSENSITIVE);
    private static final Pattern FORM_TAG = Pattern.compile(
            "<form\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern SET_COOKIE = Pattern.compile(
            "(?:Set-Cookie\\s*:\\s*)?([A-Za-z0-9_.-]+)\\s*=", Pattern.CASE_INSENSITIVE);

    private CasLoginProbe() {}

    /** 重定向地址是否命中 CAS 指纹（/cas/login、ticket=ST-/TGT-、cas 域 + login）。 */
    public static boolean looksLikeCas(String location) {
        if (location == null || location.trim().isEmpty()) {
            return false;
        }
        String low = location.toLowerCase(Locale.ROOT);
        if (low.contains("/cas/login") || low.contains("/cas/p3/")) {
            return true;
        }
        return (low.contains("ticket=st-") || low.contains("ticket=tgt-"))
                && (low.contains("cas") || low.contains("/login"));
    }

    /** 从重定向 Location 纯解析 CAS 关键字段，不联网。 */
    public static CasDetail parse(String location, String baseUrl, List<String> chain) {
        if (!looksLikeCas(location)) {
            return CasDetail.notDetected();
        }
        List<String> missing = new ArrayList<>();
        Map<String, String> query = parseQuery(location);
        String serviceRaw = query.get("service");
        String serviceUrl = decode(serviceRaw);
        String loginUrl = stripQuery(location);
        String validateUrl = deriveValidateUrl(loginUrl);
        String ticketParam = query.containsKey("ticket") ? "ticket" : "ticket";

        if (blank(serviceUrl)) {
            missing.add("serviceUrl 未出现在重定向 service 参数中：需提供业务回跳地址");
        }
        if (blank(validateUrl)) {
            hiddenMissing(missing, "validateUrl 无法从 CAS host 推导：需显式提供 serviceValidate 端点");
        }
        if (!blank(serviceRaw) && blank(decode(serviceRaw))) {
            missing.add("service 参数解码为空，请检查 URL 编码");
        }

        return new CasDetail(true, nullToEmpty(loginUrl), nullToEmpty(serviceUrl),
                nullToEmpty(validateUrl), ticketParam, "", "", Map.of(),
                "", "", "", List.of(),
                chain == null ? List.of() : List.copyOf(chain),
                FindingSource.PROBE, 88, List.copyOf(missing));
    }

    /**
     * 在同一连接上跟一次 CAS 登录页，补充 formAction / hidden / 字段名 / Cookie 名。
     * 失败只降可信度、写入 missing，不影响已解析字段（bestEffort）。
     */
    public static CasDetail enrich(CasDetail detail, ProbeConnection conn) {
        if (detail == null || !detail.detected() || conn == null || blank(detail.loginUrl())) {
            return detail;
        }
        List<String> missing = new ArrayList<>(detail.missing());
        Map<String, String> hidden = new LinkedHashMap<>();
        String formAction = detail.formAction();
        String formMethod = detail.formMethod();
        String userField = detail.usernameField();
        String passField = detail.passwordField();
        String captchaField = detail.captchaField();
        List<String> cookies = new ArrayList<>(detail.cookieNames());
        int confidence = detail.confidence();

        try {
            HttpResponse page = conn.httpGet(pathOf(detail.loginUrl()), Map.of());
            String html = page == null ? "" : page.body();
            if (page != null) {
                String setCookie = page.header("Set-Cookie");
                if (!blank(setCookie)) {
                    int semi = setCookie.indexOf(';');
                    String first = semi < 0 ? setCookie : setCookie.substring(0, semi);
                    int eq = first.indexOf('=');
                    if (eq > 0) {
                        addIfAbsent(cookies, first.substring(0, eq).trim());
                    }
                }
            }
            if (!blank(html)) {
                Matcher form = FORM_TAG.matcher(html);
                if (form.find()) {
                    String tag = form.group();
                    String action = attr(tag, "action");
                    String method = attr(tag, "method");
                    if (!blank(action)) {
                        formAction = absolute(action, detail.loginUrl());
                    } else {
                        formAction = detail.loginUrl();
                    }
                    formMethod = blank(method) ? "post" : method.toLowerCase(Locale.ROOT);
                }
                Matcher inputs = HIDDEN_INPUT.matcher(html);
                while (inputs.find()) {
                    String tag = inputs.group();
                    String name = attr(tag, "name");
                    if (!blank(name)) {
                        hidden.put(name, attr(tag, "value"));
                    }
                }
                userField = firstField(html, new String[]{"username", "user", "login", "uname", "account"},
                        false);
                passField = firstField(html, new String[]{"password", "passwd", "pwd"}, true);
                captchaField = firstFieldStrict(html, new String[]{"captcha", "verifycode", "vcode", "checkcode", "validcode"});
                confidence = Math.min(96, confidence + 6);
            } else {
                hiddenMissing(missing, "CAS 登录页未取得正文：formAction / hidden 动态字段需联机补探");
            }
        } catch (IOException | RuntimeException e) {
            hiddenMissing(missing, "CAS 登录页抓取失败（" + e.getClass().getSimpleName()
                    + "）：formAction / hidden 动态字段可联机补探");
        }

        if (blank(formAction)) {
            hiddenMissing(missing, "formAction 未识别：可用 loginUrl 作为回退提交地址");
        }
        if (blank(passField)) {
            hiddenMissing(missing, "passwordField 未识别：默认按 MUCP CasAuthFlow 的 password 字段");
        }
        if (blank(captchaField)) {
            captchaField = ""; // 无验证码是常态，不写 missing
        }

        return new CasDetail(true, detail.loginUrl(), detail.serviceUrl(), detail.validateUrl(),
                detail.ticketParam(), nullToEmpty(formAction), blank(formMethod) ? "post" : formMethod,
                Map.copyOf(hidden), nullToEmpty(userField), nullToEmpty(passField),
                nullToEmpty(captchaField), List.copyOf(cookies), detail.redirectChain(),
                detail.source(), confidence, List.copyOf(missing));
    }

    /** 把 CAS 详情映射成 MUCP AuthEngine 可直接消费的交接参数。 */
    public static AuthHandoff handoff(CasDetail cas) {
        if (cas == null || !cas.detected()) {
            return AuthHandoff.empty();
        }
        Map<String, String> flowOptions = new LinkedHashMap<>();
        flowOptions.put("loginUrl", cas.loginUrl());
        flowOptions.put("serviceUrl", cas.serviceUrl());

        Map<String, String> attemptData = new LinkedHashMap<>();
        attemptData.put("cas.loginUrl", cas.loginUrl());
        attemptData.put("cas.serviceUrl", cas.serviceUrl());
        attemptData.put("cas.ticketParam", cas.ticketParam());
        if (!blank(cas.validateUrl())) {
            attemptData.put("cas.validateUrl", cas.validateUrl());
        }
        if (!blank(cas.formAction())) {
            attemptData.put("cas.formAction", cas.formAction());
        }
        cas.hiddenFields().forEach((k, v) -> attemptData.put("hidden:" + k, v));

        List<String> missing = new ArrayList<>(cas.missing());
        if (blank(cas.loginUrl())) {
            missing.add("loginUrl 缺失：无法 prepare CAS 认证流");
        }
        if (blank(cas.serviceUrl())) {
            missing.add("serviceUrl 缺失：无法构造 service 回调");
        }
        boolean ready = !blank(cas.loginUrl()) && !blank(cas.serviceUrl());
        String challenge = blank(cas.captchaField()) ? "NONE" : "IMAGE_CAPTCHA";
        String evidence = "CAS 重定向 " + cas.loginUrl()
                + (blank(cas.serviceUrl()) ? "" : "，service=" + cas.serviceUrl())
                + "，票据参数 " + cas.ticketParam()
                + (cas.hiddenFields().isEmpty() ? "" : "，动态字段 " + cas.hiddenFields().keySet());

        return new AuthHandoff("form-cookie", "cas", challenge,
                Map.copyOf(flowOptions), Map.copyOf(attemptData),
                blank(cas.usernameField()) ? "username" : cas.usernameField(),
                blank(cas.passwordField()) ? "password" : cas.passwordField(),
                ready, cas.source().name(), cas.confidence(), evidence, List.copyOf(missing));
    }

    // ---------- 内部工具 ----------

    private static String deriveValidateUrl(String loginUrl) {
        if (blank(loginUrl)) {
            return "";
        }
        try {
            URI u = URI.create(loginUrl);
            String origin = u.getScheme() + "://" + u.getAuthority();
            String path = u.getPath() == null ? "" : u.getPath();
            String base = path.replaceAll("/login/?$", "");
            return origin + base + "/serviceValidate";
        } catch (Exception e) {
            return "";
        }
    }

    private static Map<String, String> parseQuery(String url) {
        Map<String, String> out = new LinkedHashMap<>();
        if (url == null) {
            return out;
        }
        int q = url.indexOf('?');
        if (q < 0) {
            return out;
        }
        String query = url.substring(q + 1);
        int hash = query.indexOf('#');
        if (hash >= 0) {
            query = query.substring(0, hash);
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                out.put(pair.substring(0, eq), pair.substring(eq + 1));
            }
        }
        return out;
    }

    private static String stripQuery(String url) {
        if (url == null) {
            return "";
        }
        int q = url.indexOf('?');
        return (q < 0 ? url : url.substring(0, q)).trim();
    }

    private static String decode(String value) {
        if (value == null) {
            return "";
        }
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return value;
        }
    }

    /** 验证码字段严格匹配：无明确命中返回空，绝不用普通输入框回退（否则误判 challenge）。 */
    private static String firstFieldStrict(String html, String[] names) {
        Matcher inputs = Pattern.compile("<input\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(html);
        while (inputs.find()) {
            String tag = inputs.group();
            String name = attr(tag, "name");
            if (blank(name)) {
                continue;
            }
            for (String expect : names) {
                if (name.toLowerCase(Locale.ROOT).contains(expect)) {
                    return name;
                }
            }
        }
        return "";
    }

    private static String firstField(String html, String[] names, boolean password) {
        Matcher inputs = Pattern.compile("<input\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(html);
        String fallback = "";
        while (inputs.find()) {
            String tag = inputs.group();
            boolean isPassword = tag.toLowerCase(Locale.ROOT).contains("type=password")
                    || tag.toLowerCase(Locale.ROOT).contains("type=\"password\"")
                    || tag.toLowerCase(Locale.ROOT).contains("type='password'");
            if (password != isPassword) {
                continue;
            }
            String name = attr(tag, "name");
            if (blank(name)) {
                continue;
            }
            for (String expect : names) {
                if (name.toLowerCase(Locale.ROOT).contains(expect)) {
                    return name;
                }
            }
            if (fallback.isEmpty()) {
                fallback = name;
            }
        }
        return fallback;
    }

    private static String attr(String tag, String name) {
        Matcher m = NAME_ATTR.matcher(tag);
        if ("name".equalsIgnoreCase(name)) {
            return m.find() ? m.group(1) : "";
        }
        Matcher v = VALUE_ATTR.matcher(tag);
        return v.find() ? v.group(1) : "";
    }

    private static String absolute(String url, String base) {
        if (blank(url)) {
            return "";
        }
        if (url.startsWith("http://") || url.startsWith("https://")) {
            return url;
        }
        try {
            URI b = URI.create(base);
            return b.resolve(url).toString();
        } catch (Exception e) {
            return url;
        }
    }

    private static String pathOf(String url) {
        try {
            URI u = URI.create(url);
            String p = u.getPath();
            return (p == null || p.isEmpty() ? "/" : p)
                    + (u.getQuery() == null ? "" : "?" + u.getQuery());
        } catch (Exception e) {
            return url;
        }
    }

    private static void addIfAbsent(List<String> list, String value) {
        for (String s : list) {
            if (s.equalsIgnoreCase(value)) {
                return;
            }
        }
        list.add(value);
    }

    private static void hiddenMissing(List<String> missing, String msg) {
        // 保持 missing 简洁：同类只留一条
        for (String m : missing) {
            if (m.equalsIgnoreCase(msg)) {
                return;
            }
        }
        missing.add(msg);
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
