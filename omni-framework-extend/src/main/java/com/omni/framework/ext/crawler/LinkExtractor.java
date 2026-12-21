package com.omni.framework.ext.crawler;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从 HTML / 内联脚本中提取地址与接口。
 *
 * <p>覆盖：a/link/script/img/iframe/source/video 等标签、form 表单（含字段）、
 * meta refresh，以及 JS 中的 fetch / axios / jQuery / XHR / WebSocket / url 字面量。</p>
 */
public final class LinkExtractor {

    private static final Pattern P_FETCH = Pattern.compile(
            "\\bfetch\\s*\\(\\s*[`'\"]([^`'\"\\s]{1,500})[`'\"]");
    private static final Pattern P_AXIOS = Pattern.compile(
            "\\baxios\\s*\\.\\s*(get|post|put|delete|patch|head|options)\\s*\\(\\s*[`'\"]([^`'\"\\s]{1,500})[`'\"]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern P_JQUERY = Pattern.compile(
            "\\$\\.\\s*(ajax|get|post|getJSON)\\s*\\(\\s*(?:\\{[^}]{0,400}?url\\s*:\\s*)?[`'\"]([^`'\"\\s]{1,500})[`'\"]");
    private static final Pattern P_URL_FIELD = Pattern.compile(
            "\\burl\\s*:\\s*[`'\"]([^`'\"\\s]{1,500})[`'\"]");
    private static final Pattern P_XHR = Pattern.compile(
            "\\.open\\s*\\(\\s*[`'\"]([A-Za-z]+)[`'\"]\\s*,\\s*[`'\"]([^`'\"\\s]{1,500})[`'\"]");
    private static final Pattern P_WS = Pattern.compile(
            "\\bWebSocket\\s*\\(\\s*[`'\"]([^`'\"\\s]{1,500})[`'\"]");
    private static final Pattern P_API_LITERAL = Pattern.compile(
            "[`'\"](https?://[^`'\"\\s<>]{4,400}|/(?:[\\w\\-.~%]+/)*(?:api|rest|graphql|v1|v2|resources|files|download|upload|delete|mkdir|preview|list|count|tree|types)[\\w\\-.~%/]*(?:\\?[^`'\"\\s<>]*)?)[`'\"]",
            Pattern.CASE_INSENSITIVE);
    /** const API_BASE = window.apiUrl ? window.apiUrl('/files/api') : '/files/api' 等基址赋值 */
    private static final Pattern P_BASE_ASSIGN = Pattern.compile(
            "(?:const|let|var)\\s+([A-Za-z_$][\\w$]{0,40})\\s*=\\s*([^;\\n]{1,300});",
            Pattern.CASE_INSENSITIVE);
    /** 赋值右侧的绝对路径字面量 */
    private static final Pattern P_BASE_PATH = Pattern.compile("[`'\"](/[\\w\\-.~%/]{1,200})[`'\"]");
    private static final Pattern P_TEMPLATE = Pattern.compile("\\$\\{[^}]{1,40}}");

    private LinkExtractor() {}

    public static class Link {
        public String url = "";
        public String method = "GET";
        /** LINK / SCRIPT / FORM / NETWORK / REDIRECT */
        public String source = "LINK";
        public String note = "";
        public List<UrlParam> params = new ArrayList<>();
    }

    /** 解析整页：标签链接 + 表单 + 内联脚本 */
    public static List<Link> extractPage(String html, String baseUrl) {
        return extractPage(html, baseUrl, true);
    }

    /** 解析整页，可选择是否解析内联脚本 */
    public static List<Link> extractPage(String html, String baseUrl, boolean parseJs) {
        List<Link> out = new ArrayList<>();
        if (html == null || html.isEmpty()) return out;
        Document doc;
        try {
            doc = Jsoup.parse(html, baseUrl == null ? "" : baseUrl);
        } catch (Exception e) {
            return out;
        }
        Set<String> seen = new LinkedHashSet<>();

        String[] attrs = {
                "a[href]", "area[href]", "link[href]", "script[src]", "img[src]", "iframe[src]",
                "frame[src]", "source[src]", "video[src]", "audio[src]", "embed[src]", "object[data]"
        };
        for (String sel : attrs) {
            for (Element el : doc.select(sel)) {
                String href = el.hasAttr("href") ? el.attr("href") : el.hasAttr("src") ? el.attr("src") : el.attr("data");
                String abs = el.hasAttr("href") ? el.absUrl("href")
                        : el.hasAttr("src") ? el.absUrl("src") : el.absUrl("data");
                String url = abs != null && !abs.isEmpty() ? abs : href;
                if (url == null || url.isEmpty()) continue;
                String norm = UrlClassifier.normalize(url);
                if (norm.isEmpty() || !seen.add("LINK|" + norm)) continue;
                Link l = new Link();
                l.url = norm;
                l.source = el.tagName().equals("script") ? "SCRIPT" : "LINK";
                if (el.tagName().equals("script")) l.note = "外链脚本";
                out.add(l);
            }
        }

        // 表单：action + method + 字段
        for (Element form : doc.select("form")) {
            String action = form.absUrl("action");
            if (action == null || action.isEmpty()) action = baseUrl;
            String norm = UrlClassifier.normalize(action);
            if (norm.isEmpty()) continue;
            String method = form.attr("method");
            method = method == null || method.isEmpty() ? "GET" : method.toUpperCase(Locale.ROOT);
            Link l = new Link();
            l.url = norm;
            l.method = method;
            l.source = "FORM";
            l.note = "表单";
            for (Element input : form.select("input[name], textarea[name], select[name]")) {
                String name = input.attr("name");
                if (name == null || name.isEmpty()) continue;
                String type = input.attr("type");
                String value = input.attr("value");
                l.params.add(new UrlParam(name, "GET".equals(method) ? "query" : "body",
                        "password".equalsIgnoreCase(type) ? "***" : value));
            }
            if (seen.add("FORM|" + method + "|" + norm)) out.add(l);
        }

        // meta refresh
        for (Element meta : doc.select("meta[http-equiv=refresh]")) {
            String content = meta.attr("content");
            int idx = content.toLowerCase(Locale.ROOT).indexOf("url=");
            if (idx >= 0) {
                String target = content.substring(idx + 4).trim();
                String norm = UrlClassifier.normalize(target);
                if (!norm.isEmpty() && seen.add("META|" + norm)) {
                    Link l = new Link();
                    l.url = norm;
                    l.source = "REDIRECT";
                    l.note = "meta 跳转";
                    out.add(l);
                }
            }
        }

        // 内联脚本
        if (!parseJs) return out;
        Elements scripts = doc.select("script:not([src])");
        for (Element s : scripts) {
            String js = s.data();
            if (js == null || js.isEmpty()) continue;
            for (Link l : extractFromJs(js, baseUrl)) {
                if (seen.add("JS|" + l.method + "|" + l.url)) out.add(l);
            }
        }
        return out;
    }

    /** 从 JS 文本中提取接口地址 */
    public static List<Link> extractFromJs(String js, String baseUrl) {
        List<Link> out = new ArrayList<>();
        if (js == null || js.length() < 8) return out;
        Set<String> seen = new LinkedHashSet<>();
        String text = js.length() > 1_500_000 ? js.substring(0, 1_500_000) : js;

        // 还原运行时拼接的 API 基址：${API_BASE}/resources/types → /files/api/resources/types
        text = restoreApiBases(text);

        collect(out, seen, text, P_FETCH, baseUrl, "GET", "fetch");
        collectMethod(out, seen, text, P_AXIOS, baseUrl, 1, 2, "axios");
        collectMethod(out, seen, text, P_JQUERY, baseUrl, 1, 2, "jQuery");
        collect(out, seen, text, P_URL_FIELD, baseUrl, "GET", "url 字段");
        collectMethod(out, seen, text, P_XHR, baseUrl, 1, 2, "XMLHttpRequest");
        collect(out, seen, text, P_WS, baseUrl, "GET", "WebSocket");

        // 通用 API 字面量放最后，且跳过已被精确规则识别过的地址，避免同一接口出现重复的 GET 记录
        Set<String> known = new java.util.HashSet<>();
        for (Link l : out) known.add(l.url);
        Matcher m = P_API_LITERAL.matcher(text);
        int guard = 0;
        while (m.find() && guard++ < 800) {
            String abs = resolve(baseUrl, m.group(1));
            String norm = UrlClassifier.normalize(abs);
            if (norm.isEmpty() || known.contains(norm)) continue;
            add(out, seen, m.group(1), "GET", baseUrl, "脚本字面量");
        }
        return out;
    }

    /**
     * 把 JS 中形如 const API_BASE = window.apiUrl ? window.apiUrl('/files/api') : '/files/api'
     * 的变量赋值还原成字面量，使 fetch(`${API_BASE}/resources/list`) 可被后续正则识别。
     */
    private static String restoreApiBases(String text) {
        if (text == null || text.isEmpty()) return text;
        Map<String, String> bases = new LinkedHashMap<>();
        Matcher assign = P_BASE_ASSIGN.matcher(text);
        int guard = 0;
        while (assign.find() && guard++ < 60) {
            String name = assign.group(1);
            String rhs = assign.group(2);
            Matcher path = P_BASE_PATH.matcher(rhs);
            if (!path.find()) continue;
            String value = path.group(1);
            // 只接受看起来像接口基址的路径，避免把普通 UI 路径当基址
            if (value.length() < 4 || value.length() > 160) continue;
            if (!value.contains("api") && !value.contains("rest") && !value.contains("/resources")) continue;
            bases.put(name, value);
        }
        for (Map.Entry<String, String> e : bases.entrySet()) {
            text = text.replace("${" + e.getKey() + "}", e.getValue());
        }
        return text;
    }

    private static void collect(List<Link> out, Set<String> seen, String text, Pattern p,
                                String baseUrl, String method, String note) {
        Matcher m = p.matcher(text);
        int guard = 0;
        while (m.find() && guard++ < 800) {
            String candidate = m.group(1);
            add(out, seen, candidate, method, baseUrl, note);
        }
    }

    private static void collectMethod(List<Link> out, Set<String> seen, String text, Pattern p,
                                      String baseUrl, int methodGroup, int urlGroup, String note) {
        Matcher m = p.matcher(text);
        int guard = 0;
        while (m.find() && guard++ < 800) {
            String method = m.group(methodGroup);
            if ("ajax".equalsIgnoreCase(method) || "getjson".equalsIgnoreCase(method)) method = "GET";
            String candidate = m.group(urlGroup);
            add(out, seen, candidate, method.toUpperCase(Locale.ROOT), baseUrl, note);
        }
    }

    private static void add(List<Link> out, Set<String> seen, String candidate,
                            String method, String baseUrl, String note) {
        String raw = candidate == null ? "" : candidate.trim();
        if (raw.isEmpty() || raw.length() > 500) return;
        if (raw.startsWith("#") || raw.startsWith("data:") || raw.startsWith("javascript:")
                || raw.startsWith("mailto:") || raw.startsWith("blob:")) return;
        if (raw.contains(" ") || raw.contains("\n")) return;
        raw = P_TEMPLATE.matcher(raw).replaceAll("{param}");
        String abs = resolve(baseUrl, raw);
        String norm = UrlClassifier.normalize(abs);
        if (norm.isEmpty()) return;
        if (!seen.add(method + "|" + norm)) return;
        Link l = new Link();
        l.url = norm;
        l.method = method;
        l.source = "SCRIPT";
        l.note = note;
        out.add(l);
    }

    /** 相对路径解析：优先按 base 的目录解析，失败时按 origin 解析 */
    public static String resolve(String baseUrl, String candidate) {
        if (candidate == null || candidate.isEmpty()) return "";
        if (candidate.startsWith("http://") || candidate.startsWith("https://")
                || candidate.startsWith("ws://") || candidate.startsWith("wss://")) return candidate;
        try {
            if (baseUrl != null && !baseUrl.isEmpty()) {
                URI base = URI.create(baseUrl);
                URI resolved = base.resolve(candidate);
                return resolved.toString();
            }
        } catch (Exception ignored) {
        }
        return candidate;
    }

    /** 页面标题（取不到返回空串） */
    public static String title(String html) {
        if (html == null || html.isEmpty()) return "";
        try {
            Document doc = Jsoup.parse(html);
            String t = doc.title();
            return t == null ? "" : (t.length() > 120 ? t.substring(0, 120) : t);
        } catch (Exception e) {
            return "";
        }
    }

    /** 从 Cookie 字符串解析键值对 */
    public static Map<String, String> parseCookies(String cookieHeader) {
        Map<String, String> map = new LinkedHashMap<>();
        if (cookieHeader == null) return map;
        for (String part : cookieHeader.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            map.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
        }
        return map;
    }
}
