package com.omni.framework.ext.crawler;

import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * 基于 JDK HttpClient 的抓取器：自动维护 Cookie、支持 gzip、自动识别编码。
 *
 * <p>适合静态页面与接口分析；遇到纯 JS 渲染站点可切换浏览器抓取器。</p>
 */
public class HttpPageFetcher implements PageFetcher {

    private static final Logger log = LoggerFactory.getLogger(HttpPageFetcher.class);
    private static final Pattern CHARSET = Pattern.compile("charset\\s*=\\s*['\"]?([\\w\\-]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern META_CHARSET = Pattern.compile(
            "<meta[^>]+charset\\s*=\\s*['\"]?([\\w\\-]+)", Pattern.CASE_INSENSITIVE);

    private final CrawlOptions options;
    private final SessionState session;
    private final CookieManager cookieManager;
    private final HttpClient client;

    public HttpPageFetcher(CrawlOptions options, SessionState session, String seedUrl) {
        this.options = options;
        this.session = session == null ? new SessionState() : session;
        this.cookieManager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        if (seedUrl != null) {
            try {
                URI uri = URI.create(seedUrl);
                if (session != null) {
                    for (Map.Entry<String, String> e : session.cookies.entrySet()) {
                        addCookie(uri, e.getKey(), e.getValue());
                    }
                    // token 落在 Cookie 时，作为会话 Cookie 注入（自动随每次请求发送）
                    if (session.hasToken() && "cookie".equalsIgnoreCase(session.tokenPlacement)) {
                        String name = session.tokenName == null || session.tokenName.trim().isEmpty()
                                ? "token" : session.tokenName.trim();
                        addCookie(uri, name, session.token);
                    }
                }
                // 临时 Cookie 头：解析进 CookieStore，避免 setHeader 覆盖会话 Cookie
                if (options != null && options.headers != null) {
                    for (CrawlOptions.Header h : options.headers) {
                        if (h == null || !h.enabled || h.name == null
                                || !"cookie".equalsIgnoreCase(h.name.trim())) continue;
                        for (String part : String.valueOf(h.value == null ? "" : h.value).split(";")) {
                            String s = part.trim();
                            int i = s.indexOf('=');
                            if (i > 0) addCookie(uri, s.substring(0, i).trim(), s.substring(i + 1).trim());
                        }
                    }
                }
            } catch (Exception ex) {
                log.warn("初始化会话 Cookie 失败: " + ex.getMessage());
            }
        }
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .cookieHandler(cookieManager)
                .build();
    }

    @Override
    public FetchedPage fetch(String url, String referer, int depth) {
        FetchedPage page = new FetchedPage();
        page.url = url;
        long begin = System.currentTimeMillis();
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.max(5, options.timeoutSeconds)))
                    .GET();
            b.setHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36");
            b.setHeader("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,"
                    + "application/json;q=0.8,*/*;q=0.7");
            b.setHeader("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
            b.setHeader("Accept-Encoding", "gzip, deflate");
            if (referer != null && !referer.isEmpty()) b.setHeader("Referer", referer);
            applySessionToken(b);
            applyHeaders(b);

            HttpResponse<byte[]> resp = client.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
            page.status = resp.statusCode();
            page.url = resp.uri() == null ? url : resp.uri().toString();
            page.contentType = resp.headers().firstValue("content-type").orElse("");
            byte[] bytes = decodeBody(resp.body(), resp.headers().firstValue("content-encoding").orElse(""));

            String type = page.contentType.toLowerCase(Locale.ROOT);
            page.textual = isTextual(type);
            if (page.textual) {
                page.body = toText(bytes, page.contentType);
            } else {
                page.body = "";
            }
        } catch (Exception e) {
            page.error = brief(e);
            page.status = 0;
        } finally {
            page.elapsedMs = System.currentTimeMillis() - begin;
        }
        return page;
    }

    private void addCookie(URI uri, String name, String value) {
        try {
            HttpCookie c = new HttpCookie(name, value == null ? "" : value);
            c.setPath("/");
            c.setVersion(0);
            cookieManager.getCookieStore().add(uri, c);
        } catch (Exception e) {
            log.warn("注入 Cookie " + name + " 失败: " + e.getMessage());
        }
    }

    private void applySessionToken(HttpRequest.Builder b) {
        if (session == null || !session.hasToken()) return;
        if (!"header".equalsIgnoreCase(session.tokenPlacement)) return;
        String name = session.tokenName == null || session.tokenName.isEmpty() ? "Authorization" : session.tokenName;
        if (options.hasHeader(name)) return;
        String prefix = session.tokenPrefix == null ? "" : session.tokenPrefix;
        try {
            b.setHeader(name, prefix + session.token);
        } catch (Exception ignored) {
        }
    }

    private void applyHeaders(HttpRequest.Builder b) {
        for (CrawlOptions.Header h : options.headers) {
            if (h == null || !h.enabled || h.name == null || h.name.trim().isEmpty()) continue;
            String n = h.name.trim();
            String lower = n.toLowerCase(Locale.ROOT);
            if (lower.equals("content-length") || lower.equals("host") || lower.equals("connection")
                    || lower.equals("accept-encoding") || lower.equals("cookie")) continue;
            try {
                b.setHeader(n, h.value == null ? "" : h.value);
            } catch (Exception ignored) {
            }
        }
    }

    private static boolean isTextual(String type) {
        if (type.isEmpty()) return true;
        return type.contains("text/") || type.contains("json") || type.contains("xml")
                || type.contains("javascript") || type.contains("ecmascript")
                || type.contains("x-www-form-urlencoded") || type.contains("graphql")
                || type.contains("yaml") || type.contains("csv");
    }

    private static byte[] decodeBody(byte[] body, String encoding) throws Exception {
        if (body == null || body.length == 0) return new byte[0];
        String enc = encoding == null ? "" : encoding.toLowerCase(Locale.ROOT).trim();
        InputStream in;
        if (enc.contains("gzip")) {
            in = new GZIPInputStream(new ByteArrayInputStream(body));
        } else if (enc.contains("deflate")) {
            in = new InflaterInputStream(new ByteArrayInputStream(body));
        } else {
            return body;
        }
        try (InputStream src = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = src.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static String toText(byte[] bytes, String contentType) {
        if (bytes.length == 0) return "";
        Charset charset = null;
        Matcher m = CHARSET.matcher(contentType == null ? "" : contentType);
        if (m.find()) charset = safeCharset(m.group(1));
        if (charset == null) {
            String head = new String(bytes, 0, Math.min(bytes.length, 3000), StandardCharsets.ISO_8859_1);
            Matcher mm = META_CHARSET.matcher(head);
            if (mm.find()) charset = safeCharset(mm.group(1));
        }
        if (charset == null) charset = StandardCharsets.UTF_8;
        String text = new String(bytes, charset);
        // UTF-8 解码出现大量替换字符时，多半是 GBK 站点
        if (charset == StandardCharsets.UTF_8 && replacementRatio(text) > 0.02) {
            Charset gbk = safeCharset("GBK");
            if (gbk != null) {
                String alt = new String(bytes, gbk);
                if (replacementRatio(alt) < replacementRatio(text)) text = alt;
            }
        }
        return text;
    }

    private static Charset safeCharset(String name) {
        try {
            return Charset.forName(name);
        } catch (Exception e) {
            return null;
        }
    }

    private static double replacementRatio(String s) {
        if (s.isEmpty()) return 0;
        int bad = 0;
        int limit = Math.min(s.length(), 4000);
        for (int i = 0; i < limit; i++) {
            if (s.charAt(i) == '\uFFFD') bad++;
        }
        return (double) bad / limit;
    }

    private static String brief(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    @Override
    public void close() {
        // JDK 17 的 HttpClient 无 close()，连接由 GC 回收
    }
}
