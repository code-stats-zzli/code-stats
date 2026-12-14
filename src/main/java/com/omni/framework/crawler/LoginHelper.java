package com.omni.framework.crawler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从登录页 / 登录接口建立会话：拿到 Cookie 与 token，供后续爬取复用。
 */
public final class LoginHelper {

    private static final Logger log = LoggerFactory.getLogger(LoginHelper.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern TOKEN_REGEX = Pattern.compile(
            "\"(?:token|access_token|accessToken|jwt|key|ticket)\"\\s*:\\s*\"([^\"]{4,500})\"");

    private LoginHelper() {}

    public static SessionState login(LoginSpec spec) {
        SessionState state = new SessionState();
        if (spec == null || !spec.usable()) {
            state.message = "未配置登录地址，按匿名会话抓取";
            return state;
        }
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .cookieHandler(cookies)
                .build();
        long begin = System.currentTimeMillis();
        try {
            String body;
            String contentType;
            String postUrl = spec.url;
            if ("form".equalsIgnoreCase(spec.type)) {
                // 先打开登录页，抓隐藏字段（CSRF）与账号/密码字段名，再提交表单
                FormLogin form = prepareFormLogin(client, spec);
                postUrl = form.action;
                body = form.body;
                contentType = "application/x-www-form-urlencoded; charset=utf-8";
            } else {
                body = "{\"username\":" + quote(spec.username) + ",\"password\":" + quote(spec.password) + "}";
                contentType = "application/json; charset=utf-8";
            }
            HttpRequest.Builder b = HttpRequest.newBuilder()
                    .uri(URI.create(postUrl))
                    .timeout(Duration.ofSeconds(Math.max(5, spec.timeoutSeconds)))
                    .setHeader("Accept", "application/json, text/html;q=0.9,*/*;q=0.8")
                    .setHeader("Content-Type", contentType)
                    .setHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            if (!postUrl.equals(spec.url)) b.setHeader("Referer", spec.url);
            applyHeaders(b, spec.headers);

            HttpResponse<String> resp = client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            for (HttpCookie c : cookies.getCookieStore().getCookies()) {
                state.cookies.put(c.getName(), c.getValue());
            }
            TokenHit hit = extractWithPath(resp.body(), spec.tokenField);
            String token = hit.value;
            if (token == null || token.isEmpty()) token = spec.presetToken;
            // 登录响应若自带 tokenName / mode（如 demo 返回 tokenName=omniToken, mode=token），
            // 以响应为准修正头名与放置方式，保证后续真实接口验证能正确携带凭证。
            String respTokenName = extractStringField(resp.body(), "tokenName");
            String respMode = extractStringField(resp.body(), "mode");
            if (!blank(respTokenName)) state.tokenName = respTokenName;
            if ("cookie".equalsIgnoreCase(respMode)) state.tokenPlacement = "cookie";

            // 业务成功校验：仅设置 businessSuccessField 时启用，避免 HTTP 200 + success:false 误判成功。
            String bizFailReason = "";
            if (resp.statusCode() / 100 == 2 && spec.businessSuccessField != null
                    && !spec.businessSuccessField.trim().isEmpty()) {
                bizFailReason = checkBusinessFailure(resp.body(), spec.businessSuccessField.trim());
            }
            boolean tokenNameFromResp = !blank(respTokenName);
            if (resp.statusCode() / 100 == 2 && bizFailReason.isEmpty()) {
                state.loggedIn = true;
                state.token = token == null ? "" : token;
                state.tokenField = hit.path == null ? "" : hit.path;
                if (!tokenNameFromResp) state.tokenName = spec.tokenName;
                if (!"cookie".equalsIgnoreCase(respMode)) state.tokenPlacement = spec.tokenPlacement;
                // 响应自带 tokenName 说明是站点自定义头（如 omniToken），token 通常裸传；
                // 只有沿用默认 Authorization 头时才用 Bearer 前缀。避免 "Bearer <token>" 被拒。
                state.tokenPrefix = tokenNameFromResp ? "" : spec.tokenPrefix;
                inferAuthMode(state);
                StringBuilder msg = new StringBuilder("登录接口 HTTP " + resp.statusCode() + " 业务成功");
                if (!state.cookies.isEmpty()) msg.append("，Cookie ").append(state.cookies.size()).append(" 个");
                if (state.hasToken()) msg.append("，已获取 token");
                else if (state.cookies.isEmpty()) msg.append("，但未获得 Cookie 或 Token（需真实接口验证确认）");
                state.message = msg.toString();
                // 真实接口验证：用登录后的会话请求一个只读接口，确认登录态真的可用。
                // 只有验证通过才算「登录有效」，避免「HTTP 200 却什么都没拿到」的假成功。
                if (spec.verifyUrl != null && !spec.verifyUrl.trim().isEmpty()) {
                    verifyAuthenticated(client, spec, state);
                }
            } else {
                state.loggedIn = false;
                state.token = spec.presetToken == null ? "" : spec.presetToken;
                state.tokenName = spec.tokenName;
                state.tokenPlacement = spec.tokenPlacement;
                state.tokenPrefix = spec.tokenPrefix;
                state.message = !bizFailReason.isEmpty()
                        ? ("登录业务失败（HTTP " + resp.statusCode() + "：" + bizFailReason + "）")
                        : ("登录接口返回 HTTP " + resp.statusCode() + "，改用匿名会话继续抓取");
            }
            state.extraHeaders.put("X-Login-Elapsed-Ms", String.valueOf(System.currentTimeMillis() - begin));
        } catch (Exception e) {
            log.warn("登录失败: " + e.getMessage());
            state.loggedIn = false;
            state.token = spec.presetToken == null ? "" : spec.presetToken;
            state.tokenName = spec.tokenName;
            state.tokenPlacement = spec.tokenPlacement;
            state.tokenPrefix = spec.tokenPrefix;
            state.message = "登录失败（" + brief(e) + "），改用匿名会话继续抓取";
        }
        return state;
    }

    /** 根据实际拿到的凭证推断认证方式：token / cookie / both / none。 */
    private static void inferAuthMode(SessionState state) {
        boolean hasToken = state.hasToken();
        boolean hasCookie = !state.cookies.isEmpty();
        if (hasToken && hasCookie) state.authMode = "both";
        else if (hasToken) state.authMode = "token";
        else if (hasCookie) state.authMode = "cookie";
        else state.authMode = "none";
    }

    /**
     * 用登录后的真实会话（同一个带 CookieManager 的 client + token 头）请求验证接口，
     * 确认登录态真的可用。验证结果写回 state.verify* 字段。
     *
     * <p>判定：HTTP 2xx 且（若要求登录态）响应未跳回登录页、且出现登录态特征
     * （用户名/登出/用户相关字段）才算通过。未设置 Token 且无 Cookie 时仍会尝试匿名请求，
     * 若匿名也能拿到登录态特征，说明接口本身不设防——此时不否定登录，但标注「未识别出凭证」。</p>
     */
    private static void verifyAuthenticated(HttpClient client, LoginSpec spec, SessionState state) {
        state.verifyAttempted = true;
        state.verifyUrl = spec.verifyUrl;
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(spec.verifyUrl))
                    .timeout(Duration.ofSeconds(Math.max(5, spec.timeoutSeconds)))
                    .setHeader("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                    .setHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36");
            // 带上登录拿到的 token（按指定放置方式与前缀）
            if (state.hasToken()) {
                String name = state.tokenName == null || state.tokenName.trim().isEmpty()
                        ? "Authorization" : state.tokenName;
                String val = state.tokenPrefix == null ? state.token : state.tokenPrefix + state.token;
                if ("cookie".equalsIgnoreCase(state.tokenPlacement)) {
                    b.setHeader("Cookie", name + "=" + state.token);
                } else {
                    b.setHeader(name, val);
                }
            }
            String method = spec.verifyMethod == null ? "GET" : spec.verifyMethod.trim().toUpperCase(Locale.ROOT);
            if ("POST".equals(method)) {
                b.POST(HttpRequest.BodyPublishers.noBody());
            } else {
                b.GET();
            }
            HttpResponse<String> resp = client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            state.verifyStatus = resp.statusCode();
            String body = resp.body() == null ? "" : resp.body();
            String finalUrl = resp.uri() == null ? spec.verifyUrl : resp.uri().toString();
            boolean httpOk = resp.statusCode() / 100 == 2;
            boolean jumpedToLogin = looksLikeLogin(finalUrl) || looksLikeLoginPage(body);
            boolean authenticated = false;
            if (spec.verifyExpectAuthenticated) {
                // 登录态证据：响应体出现用户名/登出等标志，或 JSON 里 authenticated=true，且未跳回登录页
                authenticated = !jumpedToLogin
                        && (containsAuthEvidence(body) || jsonAuthenticated(body));
            }
            state.verifyPassed = http2xx(httpOk, spec) && !jumpedToLogin
                    && (!spec.verifyExpectAuthenticated || authenticated);
            state.verifyDetail = "真实接口 " + spec.verifyUrl + " → HTTP " + resp.statusCode()
                    + (jumpedToLogin ? "（跳转登录页）" : "")
                    + (spec.verifyExpectAuthenticated
                        ? (authenticated ? "，响应含登录态证据" : "，响应未见登录态证据") : "")
                    + "，" + (state.verifyPassed ? "验证通过" : "验证未通过");
            // 用真实接口验证结果反向修正「登录成功」判定：没有凭证或验证没过，都算不可信
            if (state.verifyPassed) {
                state.message = state.message + "；" + state.verifyDetail;
            } else {
                state.loggedIn = false;
                state.message = "登录接口返回成功，但真实接口验证未通过（" + state.verifyDetail
                        + "），判定为不可信登录；请核对凭证与授权方式";
            }
        } catch (Exception e) {
            state.verifyAttempted = true;
            state.verifyDetail = "真实接口验证异常：" + brief(e);
            state.loggedIn = false;
            state.message = "登录接口返回成功，但真实接口验证异常（" + brief(e) + "），判定为不可信登录";
        }
    }

    private static boolean http2xx(boolean ok, LoginSpec spec) {
        return ok; // 保留扩展点：后续可加业务字段校验
    }

    private static boolean looksLikeLogin(String s) {
        if (s == null) return false;
        String v = s.toLowerCase(Locale.ROOT);
        return v.contains("/login") || v.contains("signin") || v.contains("sign-in");
    }

    private static boolean looksLikeLoginPage(String body) {
        if (body == null || body.length() > 400000) return false;
        String v = body.toLowerCase(Locale.ROOT);
        return v.contains("type=\"password\"") || v.contains("type='password'")
                || v.contains("name=\"password\"") || v.contains("name='password'");
    }

    private static boolean containsAuthEvidence(String body) {
        if (body == null) return false;
        String v = body.toLowerCase(Locale.ROOT);
        return v.contains("logout") || v.contains("log out") || v.contains("signout")
                || v.contains("退出登录") || v.contains("注销") || v.contains("welcome")
                || v.contains("\"authenticated\":true") || v.contains("\"loggedin\":true");
    }

    private static boolean jsonAuthenticated(String body) {
        if (body == null) return false;
        String t = body.trim();
        if (t.isEmpty() || t.charAt(0) != '{') return false;
        try {
            JsonNode n = MAPPER.readTree(t);
            JsonNode a = n.get("authenticated");
            if (a != null && a.isBoolean()) return a.asBoolean();
            JsonNode s = n.get("success");
            return s != null && s.isBoolean() && s.asBoolean();
        } catch (Exception ignored) {
            return false;
        }
    }

    /** 从 JSON 响应读取一个顶层字符串字段（如 tokenName / mode）。 */
    private static String extractStringField(String body, String field) {
        if (body == null || body.trim().isEmpty()) return "";
        try {
            JsonNode n = MAPPER.readTree(body.trim());
            if (n != null && n.isObject()) {
                JsonNode v = n.get(field);
                if (v != null && v.isValueNode()) return v.asText();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }

    // ==================== 表单登录 ====================

    private static class FormLogin {
        String action = "";
        String body = "";
    }

    /** 打开登录页，解析表单 action、隐藏字段（CSRF）与账号/密码字段名，拼出提交体 */
    private static FormLogin prepareFormLogin(HttpClient client, LoginSpec spec) {
        FormLogin out = new FormLogin();
        out.action = spec.url;
        Map<String, String> fields = new LinkedHashMap<>();
        String userField = "username";
        String passField = "password";
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(spec.url))
                    .timeout(Duration.ofSeconds(Math.max(5, spec.timeoutSeconds)))
                    .setHeader("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
                    .setHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36")
                    .GET().build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            Document doc = Jsoup.parse(resp.body(), spec.url);
            Element form = doc.selectFirst("form");
            if (form != null) {
                String action = form.absUrl("action");
                if (action != null && !action.isEmpty()) out.action = action;
                for (Element input : form.select("input[name]")) {
                    String name = input.attr("name");
                    if (name == null || name.isEmpty()) continue;
                    String type = input.attr("type").toLowerCase(Locale.ROOT);
                    if (type.equals("hidden")) {
                        fields.put(name, input.attr("value"));
                    } else if (type.equals("password")) {
                        passField = name;
                    } else if (type.equals("text") || type.equals("email") || type.equals("tel")) {
                        userField = name;
                    }
                }
            }
            if ("username".equals(userField)) {
                for (Element input : doc.select("input[type=text][name], input[type=email][name]")) {
                    if (input.attr("name").matches("(?i).*(user|account|email|login|mobile|phone).*")) {
                        userField = input.attr("name");
                        break;
                    }
                }
            }
        } catch (Exception e) {
            log.debug("读取登录页失败，按默认字段提交: " + e.getMessage());
        }
        fields.put(userField, spec.username == null ? "" : spec.username);
        fields.put(passField, spec.password == null ? "" : spec.password);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
        out.body = sb.toString();
        return out;
    }

    private static void applyHeaders(HttpRequest.Builder b, java.util.List<CrawlOptions.Header> headers) {
        if (headers == null) return;
        for (CrawlOptions.Header h : headers) {
            if (h == null || !h.enabled || h.name == null || h.name.trim().isEmpty()) continue;
            String lower = h.name.trim().toLowerCase(Locale.ROOT);
            if (lower.equals("content-length") || lower.equals("host") || lower.equals("connection")
                    || lower.equals("accept-encoding") || lower.equals("content-type")) continue;
            try {
                b.setHeader(h.name.trim(), h.value == null ? "" : h.value);
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * 校验响应 JSON 的业务成功标志。返回空串=成功；非空=失败原因。
     * 规则：指定字段为布尔 false / 数值非 0 / 字符串 error|fail|false 均判失败；
     * 同时兼容顶层 success/ok=false 与 error/msg 错误字段。
     */
    static String checkBusinessFailure(String body, String successField) {
        if (body == null || body.trim().isEmpty()) return "";
        String trimmed = body.trim();
        if (trimmed.charAt(0) != '{') return ""; // 非 JSON（HTML）不校验，沿用 HTTP 判定
        try {
            JsonNode node = MAPPER.readTree(trimmed);
            if (node == null || !node.isObject()) return "";
            // 1) 指定字段（支持 a.b 路径）
            JsonNode flag = node;
            for (String seg : successField.split("\\.")) {
                if (flag == null) break;
                flag = flag.get(seg);
            }
            String fail = judgeFlag(successField, flag);
            if (!fail.isEmpty()) {
                // 带上服务端返回的具体原因（如「登录失败：账号不可用或凭证错误」），
                // 否则只剩 success=false，无法判断是账号错、密码错还是被禁用。
                String why = firstErrorText(node);
                return fail + (why.isEmpty() ? "" : "（" + why + "）");
            }
            // 2) 兼容常见业务失败字段
            String[] aliases = {"success", "ok"};
            for (String a : aliases) {
                if (a.equals(successField)) continue;
                JsonNode f = node.get(a);
                String r = judgeFlag(a, f);
                if (!r.isEmpty()) return r;
            }
            JsonNode err = node.get("error");
            if (err != null && !err.isNull() && !err.asText().trim().isEmpty()) {
                return "error=" + abbreviate(err.asText(), 80);
            }
        } catch (Exception e) {
            return ""; // 解析失败不阻断（无业务校验能力）
        }
        return "";
    }

    /** 从响应 JSON 里取服务端的错误说明，供失败提示展示具体原因。 */
    private static String firstErrorText(JsonNode node) {
        if (node == null || !node.isObject()) return "";
        String[] keys = {"error", "msg", "message", "errorMsg", "error_message", "reason"};
        for (String k : keys) {
            JsonNode v = node.get(k);
            if (v != null && !v.isNull() && v.isValueNode()) {
                String s = v.asText().trim();
                if (!s.isEmpty() && !"false".equalsIgnoreCase(s) && !"true".equalsIgnoreCase(s)) {
                    return abbreviate(s, 120);
                }
            }
        }
        return "";
    }

    private static String judgeFlag(String name, JsonNode flag) {
        if (flag == null || flag.isNull()) return ""; // 字段缺失不判失败
        if (flag.isBoolean()) return flag.asBoolean() ? "" : (name + "=false");
        if (flag.isNumber()) return flag.asInt() == 0 ? "" : (name + "=" + flag.asText());
        if (flag.isValueNode()) {
            String v = flag.asText().trim().toLowerCase(Locale.ROOT);
            if (v.equals("false") || v.equals("error") || v.equals("fail") || v.equals("failed")) {
                return name + "=" + v;
            }
            if (v.equals("true") || v.equals("ok") || v.equals("success") || v.equals("0")) return "";
        }
        return "";
    }

    private static String abbreviate(String s, int max) {
        String v = s.replaceAll("\\s+", " ").trim();
        return v.length() <= max ? v : v.substring(0, max) + "…";
    }

    static String extractToken(String body, String field) {
        return extractWithPath(body, field).value;
    }

    /** token 命中结果：值 + 实际字段路径（供连接器自动回填） */
    public static class TokenHit {
        public String value = "";
        public String path = "";
    }

    /** 按配置路径提取 token；路径未命中时扫描常见字段并回报实际路径 */
    static TokenHit extractWithPath(String body, String field) {
        TokenHit hit = new TokenHit();
        if (body == null || body.isEmpty()) return hit;
        String path = field == null || field.trim().isEmpty() ? "token" : field.trim();
        try {
            JsonNode node = MAPPER.readTree(body);
            if (node != null && node.isObject()) {
                String[] candidates = path.equals("token")
                        ? new String[]{"token", "access_token", "accessToken", "jwt", "key",
                        "data.token", "data.access_token", "data.accessToken",
                        "result.token", "result.accessToken"}
                        : new String[]{path};
                for (String candidate : candidates) {
                    JsonNode n = node;
                    for (String seg : candidate.split("\\.")) {
                        if (n == null) break;
                        n = n.get(seg);
                    }
                    if (n != null && !n.isNull() && n.isValueNode()) {
                        String v = n.asText();
                        if (v != null && !v.isEmpty()) {
                            hit.value = v;
                            hit.path = candidate;
                            return hit;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        Matcher m = TOKEN_REGEX.matcher(body);
        if (m.find()) {
            hit.value = m.group(1);
            hit.path = "auto";
        }
        return hit;
    }

    private static String quote(String s) {
        if (s == null) return "\"\"";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String enc(String s) {
        return s == null ? "" : URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String brief(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }
}
