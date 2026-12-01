package com.omni.business.assistance.webpreview.service;

import com.omni.business.assistance.webpreview.model.PreviewProfile;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Service;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Entities;
import org.jsoup.select.Elements;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 网页预览代理核心。
 *
 * <p>职责：
 * <ol>
 *   <li>转发浏览器请求到目标地址（GET/POST/PUT/DELETE...），透传请求头与 body；</li>
 *   <li>按配置注入伪造来源 IP 头（X-Forwarded-For / X-Real-IP / Forwarded 等）；</li>
 *   <li>按替换规则改写目标 URL 中的 host:port（Host 头可保留原值）；</li>
 *   <li>把 HTML / CSS 里的资源 URL 改写成走网关，实现 iframe 嵌套访问时全部请求经代理。</li>
 * </ol>
 *
 * <p>注意：无法修改 TCP 层源 IP（操作系统内核行为）。伪造的是 HTTP 应用层请求头，
 * 只有当目标应用读取 X-Forwarded-For 等头时才生效。</p>
 */
@Service
public class WebProxyService {

    private static final Logger log = LoggerFactory.getLogger(WebProxyService.class);

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NEVER) // 自己处理重定向，便于保留网关 URL
            .build();

    private static final Pattern CSS_URL = Pattern.compile("url\\(\\s*(['\"]?)([^'\")]+)\\1\\s*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CSS_IMPORT = Pattern.compile("@import\\s+(['\"])([^'\"]+)\\1", Pattern.CASE_INSENSITIVE);

    /** 网关响应 */
    public static class ProxyResult {
        public int status;
        public Map<String, List<String>> headers = new LinkedHashMap<>();
        public byte[] body = new byte[0];
        public String finalUrl = "";
        public String redirectTo = "";
        public boolean binary;
        public String error;

        public String header(String name) {
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)) {
                    return e.getValue().isEmpty() ? "" : e.getValue().get(0);
                }
            }
            return "";
        }
    }

    /** 转发请求描述 */
    public static class FetchRequest {
        public String url;
        public String method = "GET";
        public Map<String, String> headers = new LinkedHashMap<>();
        public byte[] body;
        public PreviewProfile profile;
        /** 是否对响应做 HTML/CSS 改写 */
        public boolean rewrite = true;
    }

    /** 主入口：转发请求并返回待写回浏览器的结果 */
    public ProxyResult fetch(FetchRequest req) {
        ProxyResult out = new ProxyResult();
        PreviewProfile p = req.profile;
        try {
            String target = applyReplace(req.url, p);
            out.finalUrl = target;

            URI uri = URI.create(target);
            HttpRequest.Builder b = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(Math.max(1, p != null ? p.timeoutSeconds : 20)));

            // 透传浏览器请求头（去掉 hop-by-hop 与由 HttpClient 管理的头）
            Set<String> skip = new HashSet<>(Arrays.asList(
                    "host", "connection", "content-length", "transfer-encoding", "upgrade",
                    "proxy-connection", "keep-alive", "te", "trailer"));
            for (Map.Entry<String, String> e : req.headers.entrySet()) {
                String k = e.getKey();
                if (k == null || skip.contains(k.toLowerCase(Locale.ROOT))) continue;
                String v = e.getValue();
                if (v == null || v.isEmpty()) continue;
                // 伪造 IP 头由配置接管，避免浏览器带来的真实头干扰
                if (isSpoofHeader(k, p)) continue;
                try { b.header(k, v); } catch (Exception ignored) {}
            }

            // 自定义请求头（配置）
            if (p != null && p.headers != null) {
                for (Map.Entry<String, String> e : p.headers.entrySet()) {
                    if (e.getKey() == null || e.getValue() == null) continue;
                    try { b.setHeader(e.getKey(), e.getValue()); } catch (Exception ignored) {}
                }
            }

            // 伪造来源 IP 头
            applySpoofHeaders(b, p, target);

            // 目标 IP 替换后保留原 Host
            String originalHost = hostOf(req.url);
            String replacedHost = hostOf(target);
            if (p != null && p.replaceRules != null && !originalHost.equalsIgnoreCase(replacedHost)
                    && anyKeepHost(p)) {
                try { b.setHeader("Host", originalHost); } catch (Exception ignored) {}
            }

            String method = req.method == null ? "GET" : req.method.toUpperCase(Locale.ROOT);
            HttpRequest.BodyPublisher publisher = (req.body == null || req.body.length == 0)
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(req.body);
            b.method(method, publisher);

            HttpResponse<byte[]> resp = CLIENT.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
            out.status = resp.statusCode();
            for (Map.Entry<String, List<String>> e : resp.headers().map().entrySet()) {
                out.headers.put(e.getKey(), new ArrayList<>(e.getValue()));
            }
            byte[] body = resp.body() == null ? new byte[0] : resp.body();

            // 3xx 重定向：转成网关 URL 交给 iframe 再请求
            if (out.status >= 300 && out.status < 400) {
                String loc = out.header("Location");
                if (loc != null && !loc.isEmpty()) {
                    String abs = resolve(target, loc);
                    out.redirectTo = GatewayUrls.to(abs, p == null ? "" : p.id);
                }
                out.body = new byte[0];
                return out;
            }

            String ct = out.header("Content-Type");
            String ctype = ct == null ? "" : ct.toLowerCase(Locale.ROOT);
            boolean text = ctype.contains("text/html") || ctype.contains("text/css")
                    || ctype.contains("application/xhtml") || ctype.contains("text/plain")
                    || ctype.contains("javascript") || ctype.contains("json") || ctype.contains("xml");

            if (req.rewrite && p != null && p.rewrite && text) {
                if (ctype.contains("html") || ctype.contains("xhtml")) {
                    String html = new String(body, charsetOf(ct));
                    html = rewriteHtml(html, target, p);
                    body = html.getBytes(StandardCharsets.UTF_8);
                    safeSetHeader(out.headers, "Content-Type", "text/html; charset=utf-8");
                } else if (ctype.contains("css")) {
                    String css = new String(body, charsetOf(ct));
                    css = rewriteCss(css, target, p);
                    body = css.getBytes(StandardCharsets.UTF_8);
                    safeSetHeader(out.headers, "Content-Type", "text/css; charset=utf-8");
                }
            }

            // 体积上限
            int maxBytes = Math.max(1, p != null ? p.maxBodyMb : 20) * 1024 * 1024;
            if (body.length > maxBytes) {
                body = Arrays.copyOf(body, maxBytes);
                log.warn("网页预览响应截断: {} -> {} bytes", out.finalUrl, maxBytes);
            }
            out.body = body;
            out.binary = !text;
            // 去掉 hop-by-hop 响应头与 Content-Length（由控制器按实际 body 重设）
            removeHopHeaders(out.headers);
            return out;
        } catch (Exception e) {
            out.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            out.status = 502;
            log.warn("网页预览代理失败 {} : {}", req.url, out.error);
            return out;
        }
    }

    /** 伪造 IP 头注入 */
    private void applySpoofHeaders(HttpRequest.Builder b, PreviewProfile p, String target) {
        if (p == null || !p.spoofEnabled || p.fakeIp == null || p.fakeIp.trim().isEmpty()) return;
        String ip = p.fakeIp.trim();
        String names = p.spoofHeaders == null || p.spoofHeaders.trim().isEmpty()
                ? "X-Forwarded-For,X-Real-IP" : p.spoofHeaders;
        String ff = (p.forwardedFor == null || p.forwardedFor.trim().isEmpty()) ? ip : p.forwardedFor.trim();
        for (String raw : names.split(",")) {
            String name = raw.trim();
            if (name.isEmpty()) continue;
            String value;
            if ("Forwarded".equalsIgnoreCase(name)) {
                value = "for=" + (ip.contains(":") ? "\"" + ip + "\"" : ip) + ";proto=" + schemeOf(target);
            } else {
                value = ip;
            }
            try { b.setHeader(name, value); } catch (Exception ignored) {}
        }
    }

    private boolean isSpoofHeader(String name, PreviewProfile p) {
        if (p == null || !p.spoofEnabled || p.spoofHeaders == null) return false;
        for (String raw : p.spoofHeaders.split(",")) {
            if (raw.trim().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    private boolean anyKeepHost(PreviewProfile p) {
        if (p == null || p.replaceRules == null) return false;
        for (PreviewProfile.IpReplaceRule r : p.replaceRules) if (r.enabled && r.keepHost) return true;
        return false;
    }

    /** URL 中的 host:port 按规则替换 */
    public String applyReplace(String url, PreviewProfile p) {
        if (url == null || p == null || p.replaceRules == null) return url;
        String cur = url;
        for (PreviewProfile.IpReplaceRule r : p.replaceRules) {
            if (r == null || !r.enabled || r.from == null || r.to == null
                    || r.from.trim().isEmpty() || r.to.trim().isEmpty()) continue;
            cur = replaceHost(cur, r.from.trim(), r.to.trim());
        }
        return cur;
    }

    /** 支持 from/to 为：完整 URL 前缀、host:port、host；只替换 URL 的 authority 部分 */
    private static String replaceHost(String url, String from, String to) {
        try {
            URI u = URI.create(url);
            String h = u.getHost();
            if (h == null) return url;
            String authority = h + (u.getPort() > 0 ? ":" + u.getPort() : "");
            String fromNorm = stripScheme(from);
            boolean hit = authority.equalsIgnoreCase(fromNorm)
                    || h.equalsIgnoreCase(fromNorm)
                    || url.contains(from);
            if (!hit) return url;
            String toNorm = stripScheme(to);
            StringBuilder sb = new StringBuilder();
            if (u.getScheme() != null) sb.append(u.getScheme()).append("://");
            if (u.getUserInfo() != null) sb.append(u.getUserInfo()).append('@');
            sb.append(toNorm);
            if (u.getRawPath() != null) sb.append(u.getRawPath());
            if (u.getRawQuery() != null) sb.append('?').append(u.getRawQuery());
            if (u.getRawFragment() != null) sb.append('#').append(u.getRawFragment());
            return sb.toString();
        } catch (Exception e) {
            return url.contains(from) ? url.replace(from, to) : url;
        }
    }

    private static String stripScheme(String s) {
        int i = s.indexOf("://");
        if (i >= 0) {
            String rest = s.substring(i + 3);
            int slash = rest.indexOf('/');
            return slash >= 0 ? rest.substring(0, slash) : rest;
        }
        int slash = s.indexOf('/');
        return slash >= 0 ? s.substring(0, slash) : s;
    }

    /** 改写 HTML：所有资源 URL → 网关 URL；注入 base 标签 */
    public String rewriteHtml(String html, String baseUrl, PreviewProfile p) {
        try {
            Document doc = Jsoup.parse(html, baseUrl);
            doc.outputSettings().syntax(Document.OutputSettings.Syntax.html)
                    .escapeMode(Entities.EscapeMode.base)
                    .charset(StandardCharsets.UTF_8);

            String[][] attrs = {
                    {"a", "href"}, {"area", "href"}, {"link", "href"}, {"base", "href"},
                    {"img", "src"}, {"img", "srcset"}, {"script", "src"}, {"iframe", "src"},
                    {"frame", "src"}, {"source", "src"}, {"source", "srcset"},
                    {"video", "src"}, {"audio", "src"}, {"embed", "src"}, {"object", "data"},
                    {"form", "action"}, {"input", "src"}, {"track", "src"}
            };
            for (String[] pair : attrs) {
                Elements els = doc.select(pair[0] + "[" + pair[1] + "]");
                for (Element el : els) {
                    String v = el.attr(pair[1]);
                    if (v == null || v.trim().isEmpty() || v.startsWith("data:") || v.startsWith("javascript:")
                            || v.startsWith("#") || v.startsWith("mailto:")) continue;
                    if ("srcset".equals(pair[1])) {
                        el.attr(pair[1], rewriteSrcset(v, baseUrl, p));
                    } else {
                        String abs = resolve(baseUrl, v);
                        el.attr(pair[1], GatewayUrls.to(abs, p.id));
                    }
                }
            }

            // <style> 内的 CSS
            Elements styles = doc.select("style");
            for (Element s : styles) s.text(rewriteCss(s.data(), baseUrl, p));

            // 元素 style 属性里的 url()
            for (Element el : doc.select("[style]")) {
                String st = el.attr("style");
                if (st.contains("url(")) el.attr("style", rewriteCss(st, baseUrl, p));
            }

            // 注入 <base> 指向网关包装后的目录，保证 JS 里相对请求也走代理
            String baseGateway = GatewayUrls.to(baseUrl, p.id);
            Elements existing = doc.select("base[href]");
            if (!existing.isEmpty()) existing.first().attr("href", baseGateway + "&");
            else doc.head().prepend("<base href=\"" + baseGateway + "&amp;\">");

            return doc.outerHtml();
        } catch (Exception e) {
            log.warn("HTML 改写失败: {}", e.getMessage());
            return html;
        }
    }

    private String rewriteSrcset(String v, String baseUrl, PreviewProfile p) {
        String[] parts = v.split(",");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            String t = part.trim();
            if (t.isEmpty()) continue;
            int sp = t.lastIndexOf(' ');
            String url = sp > 0 ? t.substring(0, sp) : t;
            String desc = sp > 0 ? t.substring(sp) : "";
            if (url.startsWith("data:")) { sb.append(part).append(','); continue; }
            sb.append(GatewayUrls.to(resolve(baseUrl, url), p.id)).append(desc).append(',');
        }
        return sb.toString();
    }

    /** 改写 CSS：url() 与 @import */
    public String rewriteCss(String css, String baseUrl, PreviewProfile p) {
        if (css == null || css.isEmpty()) return css;
        String out = CSS_URL.matcher(css).replaceAll(m -> {
            String u = m.group(2).trim();
            if (u.startsWith("data:") || u.startsWith("javascript:")) return m.group(0);
            return "url(" + m.group(1) + GatewayUrls.to(resolve(baseUrl, u), p.id) + m.group(1) + ")";
        });
        out = CSS_IMPORT.matcher(out).replaceAll(m -> {
            String u = m.group(2).trim();
            if (u.startsWith("data:")) return m.group(0);
            return "@import " + m.group(1) + GatewayUrls.to(resolve(baseUrl, u), p.id) + m.group(1);
        });
        return out;
    }

    /** URL 解析：把 ref 基于 base 解析为绝对 URL */
    public static String resolve(String base, String ref) {
        try { return URI.create(base).resolve(ref).normalize().toString(); }
        catch (Exception e) { return ref; }
    }

    public static String hostOf(String url) {
        try {
            URI u = URI.create(url);
            String h = u.getHost();
            if (h == null) return "";
            return h + (u.getPort() > 0 ? ":" + u.getPort() : "");
        } catch (Exception e) { return ""; }
    }

    private static String schemeOf(String url) {
        try { return URI.create(url).getScheme(); } catch (Exception e) { return "http"; }
    }

    private static Charset charsetOf(String contentType) {
        if (contentType != null) {
            Matcher m = Pattern.compile("charset\\s*=\\s*([^;\\s]+)", Pattern.CASE_INSENSITIVE).matcher(contentType);
            if (m.find()) {
                try { return Charset.forName(m.group(1).replace("\"", "")); } catch (Exception ignored) {}
            }
        }
        return StandardCharsets.UTF_8;
    }

    private static void safeSetHeader(Map<String, List<String>> headers, String name, String value) {
        for (Iterator<Map.Entry<String, List<String>>> it = headers.entrySet().iterator(); it.hasNext();) {
            Map.Entry<String, List<String>> e = it.next();
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)) { it.remove(); break; }
        }
        headers.put(name, Collections.singletonList(value));
    }

    private static void removeHopHeaders(Map<String, List<String>> headers) {
        Set<String> hop = new HashSet<>(Arrays.asList(
                "connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
                "te", "trailer", "transfer-encoding", "upgrade", "content-length", "content-encoding"));
        headers.keySet().removeIf(k -> k != null && hop.contains(k.toLowerCase(Locale.ROOT)));
    }
}
