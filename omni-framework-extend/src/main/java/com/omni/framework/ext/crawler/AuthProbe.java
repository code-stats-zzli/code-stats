package com.omni.framework.ext.crawler;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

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
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 认证探测：给一个站点地址，自动发现「登录页 / 登录接口 / 认证方式」。
 *
 * <p>探测路径：</p>
 * <ol>
 *   <li>请求目标地址并手工跟踪跳转，记录完整跳转链（兼容 CAS / OAuth / SAML 统一认证）；</li>
 *   <li>若落到登录页，用 Jsoup 解析表单：action / method / 账号密码字段 / CSRF 隐藏字段；</li>
 *   <li>解析内联与外链 JS，提取 fetch / axios / ajax / url 中的登录接口候选；</li>
 *   <li>用明显无效的凭据对候选接口做一次「失败登录」验证，确认接口真实性与响应格式。</li>
 * </ol>
 *
 * <p>本类只做只读探测，不会保存任何数据；失败登录使用固定占位凭据，避免触发真实账号锁定。</p>
 */
public final class AuthProbe {

    private static final Pattern API_QUOTED = Pattern.compile(
            "['\"]([^'\"\\s]*(?:login|signin|sign-in|auth|token|session|sso|cas|passport|oauth)[^'\"\\s]*)['\"]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FETCH_CALL = Pattern.compile(
            "fetch\\s*\\(\\s*['\"]([^'\"]+)['\"]", Pattern.CASE_INSENSITIVE);
    private static final Pattern AXIOS_CALL = Pattern.compile(
            "axios\\s*\\.\\s*(?:post|get|request)\\s*\\(\\s*['\"]([^'\"]+)['\"]", Pattern.CASE_INSENSITIVE);
    private static final Pattern URL_FIELD = Pattern.compile(
            "url\\s*:\\s*['\"]([^'\"]+)['\"]", Pattern.CASE_INSENSITIVE);
    private static final Pattern TOKEN_JSON = Pattern.compile(
            "\"(?:token|access_token|accessToken|jwt|key|ticket|code|data|success|msg|message)\"\\s*:",
            Pattern.CASE_INSENSITIVE);
    private static final Set<String> SSO_KEYS = new HashSet<>(Arrays.asList(
            "ticket", "service", "redirect_uri", "client_id", "code", "samlrequest", "samlresponse", "state"));

    private AuthProbe() {}

    /** 登录接口候选 */
    public static class ApiCandidate {
        public String url = "";
        public String method = "POST";
        public String params = "";
        public String evidence = "";
        public boolean verified;
        public int status;
        public String responseSample = "";

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("url", url);
            m.put("method", method);
            m.put("params", params);
            m.put("evidence", evidence);
            m.put("verified", verified);
            m.put("status", status);
            m.put("responseSample", responseSample);
            return m;
        }
    }

    /** 探测结果 */
    public static class Result {
        public boolean ok;
        public String requestedUrl = "";
        public String finalUrl = "";
        public String homeUrl = "";
        public String loginUrl = "";
        public int status;
        /** FORM / JSON_API / BASIC / SSO_CAS / SSO_OAUTH / SSO_SAML / NONE / UNKNOWN */
        public String authType = "UNKNOWN";
        /** json / form */
        public String loginType = "json";
        public String actionUrl = "";
        public String method = "POST";
        public String userField = "username";
        public String passField = "password";
        public Map<String, String> hiddenFields = new LinkedHashMap<>();
        public List<ApiCandidate> apiCandidates = new ArrayList<>();
        public List<Map<String, Object>> redirectChain = new ArrayList<>();
        public List<String> cookieNames = new ArrayList<>();
        public List<String> suggestions = new ArrayList<>();
        public String message = "";

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", ok);
            m.put("requestedUrl", requestedUrl);
            m.put("finalUrl", finalUrl);
            m.put("homeUrl", homeUrl);
            m.put("loginUrl", loginUrl);
            m.put("status", status);
            m.put("authType", authType);
            m.put("loginType", loginType);
            m.put("actionUrl", actionUrl);
            m.put("method", method);
            m.put("userField", userField);
            m.put("passField", passField);
            m.put("hiddenFields", hiddenFields);
            List<Map<String, Object>> apis = new ArrayList<>();
            for (ApiCandidate a : apiCandidates) apis.add(a.toMap());
            m.put("apiCandidates", apis);
            m.put("redirectChain", redirectChain);
            m.put("cookieNames", cookieNames);
            m.put("suggestions", suggestions);
            m.put("message", message);
            return m;
        }
    }

    /**
     * 执行探测。
     *
     * @param url             站点地址（可省略协议）
     * @param headers         临时请求头（来自连接器或分析页）
     * @param timeoutSeconds  单次请求超时
     * @param verifyApi       是否用失败登录验证候选接口
     */
    public static Result probe(String url, List<CrawlOptions.Header> headers,
                               int timeoutSeconds, boolean verifyApi) {
        Result out = new Result();
        out.requestedUrl = normalize(url);
        if (out.requestedUrl.isEmpty()) {
            out.message = "请填写站点地址";
            return out;
        }
        int timeout = Math.max(3, Math.min(30, timeoutSeconds <= 0 ? 12 : timeoutSeconds));
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(timeout))
                .followRedirects(HttpClient.Redirect.NEVER)
                .cookieHandler(cookies)
                .build();

        String current = out.requestedUrl;
        String html = "";
        String contentType = "";
        try {
            for (int hop = 0; hop < 8; hop++) {
                HttpRequest.Builder b = HttpRequest.newBuilder()
                        .uri(URI.create(current))
                        .timeout(Duration.ofSeconds(timeout))
                        .setHeader("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                        .setHeader("User-Agent", browserAgent())
                        .GET();
                applyHeaders(b, headers);
                HttpResponse<String> r = client.send(b.build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                out.status = r.statusCode();
                contentType = r.headers().firstValue("content-type").orElse("");
                Map<String, Object> hopInfo = new LinkedHashMap<>();
                hopInfo.put("url", current);
                hopInfo.put("status", r.statusCode());
                String location = r.headers().firstValue("location").orElse("");
                if (!location.isEmpty()) {
                    try {
                        location = URI.create(current).resolve(location).toString();
                    } catch (Exception ignored) {
                        // 保留原始 Location
                    }
                }
                hopInfo.put("location", location);
                out.redirectChain.add(hopInfo);
                if (r.statusCode() == 401
                        && String.join(" ", r.headers().allValues("www-authenticate"))
                        .toLowerCase(Locale.ROOT).contains("basic")) {
                    out.authType = "BASIC";
                    out.loginUrl = current;
                    out.message = "检测到 HTTP Basic 认证";
                    out.ok = true;
                    break;
                }
                if (r.statusCode() >= 300 && r.statusCode() < 400 && !location.isEmpty()) {
                    detectSso(out, current, location);
                    current = location;
                    continue;
                }
                html = r.body() == null ? "" : r.body();
                out.finalUrl = current;
                break;
            }
        } catch (Exception e) {
            out.message = "探测失败：" + brief(e);
            return out;
        }

        for (HttpCookie c : cookies.getCookieStore().getCookies()) {
            if (!out.cookieNames.contains(c.getName())) out.cookieNames.add(c.getName());
        }
        if (out.finalUrl.isEmpty()) out.finalUrl = current;
        out.homeUrl = out.requestedUrl;

        boolean htmlPage = contentType.toLowerCase(Locale.ROOT).contains("html")
                || (html.contains("<html") || html.contains("<form"));
        boolean looksLogin = looksLogin(out.finalUrl, html) || looksLogin(current, html);
        if (looksLogin) {
            out.loginUrl = out.finalUrl;
            parseForm(out, html, client, headers, timeout);
        }

        // JS 里的接口候选（登录页或普通页面都解析）
        collectApiCandidates(out, html, client, headers, timeout, looksLogin);

        // 跳转链本身就是统一认证的特征
        // 跨站跳转且没有其他特征时，按统一认证处理（CAS/OAuth 常跨域名）
        if ("UNKNOWN".equals(out.authType) && !sameSite(out.finalUrl, out.requestedUrl)) {
            out.authType = "SSO";
            out.suggestions.add("检测到跨站跳转，可能经过统一认证网关：" + out.finalUrl);
        }
        if ("FORM".equals(out.authType)) out.loginType = "form";
        if ("JSON_API".equals(out.authType)) out.loginType = "json";

        if (verifyApi && !out.apiCandidates.isEmpty()) {
            verifyCandidates(out, headers, timeout);
        }

        if ("UNKNOWN".equals(out.authType)) {
            if (looksLogin) out.authType = "FORM";
            else if (!out.apiCandidates.isEmpty()) out.authType = "JSON_API";
            else out.authType = "NONE";
        }
        out.ok = true;
        if (out.message.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            sb.append("探测完成：认证方式 ").append(out.authType);
            if (!out.loginUrl.isEmpty()) sb.append("，登录地址 ").append(out.loginUrl);
            if (!out.apiCandidates.isEmpty()) sb.append("，发现 ").append(out.apiCandidates.size()).append(" 个接口候选");
            if (!out.cookieNames.isEmpty()) sb.append("，Cookie ").append(out.cookieNames.size()).append(" 个");
            out.message = sb.toString();
        }
        return out;
    }

    // ==================== 表单解析 ====================

    private static void parseForm(Result out, String html, HttpClient client,
                                  List<CrawlOptions.Header> headers, int timeout) {
        try {
            Document doc = Jsoup.parse(html, out.finalUrl);
            Element best = null;
            int bestScore = 0;
            for (Element form : doc.select("form")) {
                int score = 0;
                if (!form.select("input[type=password]").isEmpty()) score += 10;
                String action = form.attr("action");
                if (action.matches("(?i).*(login|signin|auth|passport|sso|cas).*")) score += 6;
                if ("post".equalsIgnoreCase(form.attr("method"))) score += 2;
                if (!form.select("input[type=hidden][name]").isEmpty()) score += 2;
                if (score > bestScore) { bestScore = score; best = form; }
            }
            if (best == null) best = doc.selectFirst("form");
            if (best == null) return;

            out.authType = "FORM";
            out.loginType = "form";
            String action = best.absUrl("action");
            if (action == null || action.isEmpty()) action = out.finalUrl;
            out.actionUrl = action;
            String m = best.attr("method");
            out.method = m == null || m.trim().isEmpty() ? "POST" : m.toUpperCase(Locale.ROOT);

            for (Element input : best.select("input[name]")) {
                String name = input.attr("name");
                String type = input.attr("type").toLowerCase(Locale.ROOT);
                if (type.equals("hidden")) {
                    out.hiddenFields.put(name, input.attr("value"));
                } else if (type.equals("password")) {
                    if ("password".equals(out.passField)
                            || name.matches("(?i).*(pwd|pass|password).*")) out.passField = name;
                } else if (type.equals("text") || type.equals("email") || type.equals("tel")) {
                    if ("username".equals(out.userField)
                            || name.matches("(?i).*(user|account|email|login|mobile|phone).*")) out.userField = name;
                }
            }
            // 兼容 id 命名而非 name 的表单
            if ("username".equals(out.userField)) {
                Element u = best.selectFirst("input[type=text][id], input[type=email][id]");
                if (u != null && u.attr("id").matches("(?i).*(user|account|email|login|phone).*")) {
                    out.userField = u.attr("name").isEmpty() ? u.attr("id") : u.attr("name");
                }
            }
            if (!out.hiddenFields.isEmpty()) {
                out.suggestions.add("已解析 " + out.hiddenFields.size() + " 个隐藏字段（含 CSRF），登录时将自动带上");
            }
            out.suggestions.add("表单提交地址：" + out.actionUrl + "（" + out.method + "）");
        } catch (Exception e) {
            out.suggestions.add("表单解析异常：" + brief(e));
        }
    }

    // ==================== JS 接口提取 ====================

    private static void collectApiCandidates(Result out, String html, HttpClient client,
                                             List<CrawlOptions.Header> headers, int timeout,
                                             boolean looksLogin) {
        if (html == null || html.isEmpty()) return;
        try {
            Document doc = Jsoup.parse(html, out.finalUrl);
            List<String> scripts = new ArrayList<>();
            for (Element s : doc.select("script")) {
                String raw = s.html();
                if (raw != null && !raw.trim().isEmpty()) scripts.add(raw);
                String src = s.absUrl("src");
                if (src != null && !src.isEmpty()
                        && sameSite(src, out.finalUrl) && scripts.size() < 12) {
                    String body = fetchText(client, src, headers, timeout, 400_000);
                    if (body != null && !body.isEmpty()) scripts.add(body);
                }
            }
            // 页面自身的 data-url / action 属性
            for (Element e : doc.select("[data-url],[data-action],[action]")) {
                String v = e.attr("data-url");
                if (v.isEmpty()) v = e.attr("data-action");
                if (v.isEmpty()) v = e.attr("action");
                if (!v.isEmpty() && looksLoginPath(v)) scripts.add("'" + v + "'");
            }

            Map<String, ApiCandidate> found = new LinkedHashMap<>();
            for (String js : scripts) {
                addCandidates(found, js, out.finalUrl, "JS");
            }
            if (found.isEmpty() && looksLogin) {
                addCandidates(found, html, out.finalUrl, "HTML");
            }
            List<ApiCandidate> sorted = new ArrayList<>(found.values());
            sorted.sort(Comparator.comparingInt((ApiCandidate a) -> score(a.url)).reversed());
            out.apiCandidates = sorted.size() > 12 ? new ArrayList<>(sorted.subList(0, 12)) : sorted;
            if (!out.apiCandidates.isEmpty()) {
                out.suggestions.add("从页面脚本发现登录接口候选：" + out.apiCandidates.get(0).url);
            }
        } catch (Exception e) {
            out.suggestions.add("JS 接口提取异常：" + brief(e));
        }
    }

    private static void addCandidates(Map<String, ApiCandidate> out, String text, String base, String evidence) {
        if (text == null || text.isEmpty()) return;
        addByPattern(out, text, base, FETCH_CALL, evidence, "GET");
        addByPattern(out, text, base, AXIOS_CALL, evidence, "POST");
        addByPattern(out, text, base, URL_FIELD, evidence, "POST");
        addByPattern(out, text, base, API_QUOTED, evidence, "POST");
    }

    private static void addByPattern(Map<String, ApiCandidate> out, String text, String base,
                                     Pattern p, String evidence, String defaultMethod) {
        Matcher m = p.matcher(text);
        while (m.find()) {
            String raw = m.group(1);
            if (raw == null || raw.length() < 3 || raw.length() > 300) continue;
            if (raw.startsWith("http://") || raw.startsWith("https://")) {
                if (!sameSite(raw, base)) continue;
            }
            if (!looksLoginPath(raw)) continue;
            String url;
            try {
                url = URI.create(base).resolve(raw).toString();
            } catch (Exception e) {
                continue;
            }
            String key = url.split("\\?")[0];
            if (out.containsKey(key)) continue;
            ApiCandidate c = new ApiCandidate();
            c.url = url;
            c.method = defaultMethod;
            c.evidence = evidence;
            int q = url.indexOf('?');
            if (q > 0) c.params = url.substring(q + 1);
            out.put(key, c);
        }
    }

    private static void verifyCandidates(Result out, List<CrawlOptions.Header> headers, int timeout) {
        int limit = Math.min(3, out.apiCandidates.size());
        for (int i = 0; i < limit; i++) {
            ApiCandidate c = out.apiCandidates.get(i);
            try {
                HttpClient client = HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(3))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
                String body = "{\"username\":\"__omni_probe__\",\"password\":\"__omni_probe__\"}";
                HttpRequest.Builder b = HttpRequest.newBuilder()
                        .uri(URI.create(c.url))
                        .timeout(Duration.ofSeconds(Math.min(5, timeout)))
                        .setHeader("Content-Type", "application/json; charset=utf-8")
                        .setHeader("Accept", "application/json, text/plain, */*")
                        .setHeader("User-Agent", browserAgent())
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
                applyHeaders(b, headers);
                HttpResponse<String> r = client.send(b.build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                c.status = r.statusCode();
                String sample = snippet(r.body());
                c.responseSample = sample;
                boolean authJson = TOKEN_JSON.matcher(sample).find();
                boolean setCookie = !r.headers().allValues("set-cookie").isEmpty();
                String ctype = r.headers().firstValue("content-type").orElse("").toLowerCase(Locale.ROOT);
                // 只有返回认证字段 / 下发 Cookie / JSON 响应才算验证有效；
                // 单纯 200 且返回一个登录页属于误判。
                c.verified = (r.statusCode() != 404 && r.statusCode() != 405)
                        && (authJson || setCookie || ctype.contains("json"));
                if (c.verified) {
                    out.suggestions.add("接口 " + c.url + " 验证有效（HTTP " + c.status
                            + (authJson ? "，响应含认证字段" : "") + (setCookie ? "，下发 Cookie" : "") + "）");
                }
            } catch (Exception e) {
                c.status = 0;
                c.responseSample = brief(e);
            }
        }
    }

    // ==================== 工具 ====================

    private static void detectSso(Result out, String from, String to) {
        String q = (from + " " + to).toLowerCase(Locale.ROOT);
        boolean cas = q.contains("/cas/") || q.contains("cas/login") || q.contains("ticket=");
        boolean oauth = q.contains("/oauth") || q.contains("/authorize") || q.contains("redirect_uri=")
                || q.contains("client_id=");
        boolean saml = q.contains("samlrequest") || q.contains("samlresponse") || q.contains("/saml");
        // 普通 302 到 /login 不是统一认证，不能误标；只有明确的 SSO 特征才算
        if (!cas && !oauth && !saml) return;
        if (cas) out.authType = "SSO_CAS";
        else if (oauth) out.authType = "SSO_OAUTH";
        else if (saml) out.authType = "SSO_SAML";
        out.suggestions.add("检测到统一认证跳转（" + out.authType + "）：" + from + " → " + to);
    }

    private static boolean looksLogin(String url, String html) {
        if (url != null && url.matches("(?i).*(login|signin|sign-in|auth|passport|sso|cas).*")) return true;
        if (html == null) return false;
        String h = html.toLowerCase(Locale.ROOT);
        return h.contains("type=\"password\"") || h.contains("type='password'")
                || h.contains("name=\"password\"") || h.contains("name='password'");
    }

    private static boolean looksLoginPath(String s) {
        return s != null && s.matches("(?i).*(login|signin|sign-in|auth|token|session|sso|cas|passport|oauth).*");
    }

    private static int score(String url) {
        if (url == null) return 0;
        String s = url.toLowerCase(Locale.ROOT);
        int n = 0;
        if (s.contains("/login") || s.contains("signin")) n += 8;
        if (s.contains("/auth")) n += 6;
        if (s.contains("token")) n += 5;
        if (s.contains("/api/")) n += 3;
        if (s.contains("oauth") || s.contains("sso") || s.contains("cas")) n += 4;
        return n;
    }

    private static boolean sameSite(String a, String b) {
        try {
            return URI.create(a).getHost().equalsIgnoreCase(URI.create(b).getHost());
        } catch (Exception e) {
            return false;
        }
    }

    private static String fetchText(HttpClient client, String url, List<CrawlOptions.Header> headers,
                                    int timeout, int maxBytes) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.min(8, timeout)))
                    .setHeader("User-Agent", browserAgent())
                    .GET();
            applyHeaders(b, headers);
            HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String body = r.body();
            return body == null ? "" : (body.length() > maxBytes ? body.substring(0, maxBytes) : body);
        } catch (Exception e) {
            return "";
        }
    }

    private static void applyHeaders(HttpRequest.Builder b, List<CrawlOptions.Header> headers) {
        if (headers == null) return;
        Set<String> seen = new HashSet<>();
        for (CrawlOptions.Header h : headers) {
            if (h == null || !h.enabled || h.name == null || h.name.trim().isEmpty()) continue;
            String n = h.name.trim();
            String l = n.toLowerCase(Locale.ROOT);
            if (l.equals("host") || l.equals("content-length") || l.equals("connection")
                    || l.equals("transfer-encoding") || l.equals("expect")) continue;
            if (!seen.add(l)) continue;
            try { b.setHeader(n, h.value == null ? "" : h.value); } catch (Exception ignored) {}
        }
    }

    private static String normalize(String url) {
        if (url == null) return "";
        String s = url.trim();
        if (s.isEmpty()) return "";
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://" + s;
        return s;
    }

    private static String browserAgent() {
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36";
    }

    private static String snippet(String s) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 240 ? t.substring(0, 240) : t;
    }

    private static String brief(Exception e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) m = e.getClass().getSimpleName();
        return m.length() > 200 ? m.substring(0, 200) : m;
    }
}
