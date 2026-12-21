package com.omni.framework.ext.crawler;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.options.LoadState;
import com.omni.common.util.PlaywrightStealthUtil;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 基于 Playwright 无头浏览器的抓取器：可执行页面 JS、可捕获 XHR/Fetch 请求。
 *
 * <p>捕获到的网络请求会作为接口来源，比静态 HTML 解析更接近真实调用。</p>
 */
public class BrowserPageFetcher implements PageFetcher {

    private static final Logger log = LoggerFactory.getLogger(BrowserPageFetcher.class);

    private final CrawlOptions options;
    private final Page page;
    private final List<Captured> current = new ArrayList<>();
    private volatile String currentDocument = "";

    public BrowserPageFetcher(CrawlOptions options, SessionState session, String seedUrl) {
        this.options = options;
        this.page = PlaywrightStealthUtil.createDefaultPage();
        BrowserContext context = page.context();
        Map<String, String> extra = new LinkedHashMap<>();
        for (CrawlOptions.Header h : options.headers) {
            if (h != null && h.enabled && h.name != null && !h.name.trim().isEmpty()) {
                extra.put(h.name.trim(), h.value == null ? "" : h.value);
            }
        }
        if (session != null && session.hasToken() && "header".equalsIgnoreCase(session.tokenPlacement)
                && session.tokenName != null && !session.tokenName.isEmpty()) {
            extra.putIfAbsent(session.tokenName,
                    (session.tokenPrefix == null ? "" : session.tokenPrefix) + session.token);
        }
        // 临时 Cookie 头由 CookieStore 注入，避免 setExtraHTTPHeaders 与会话 Cookie 相互覆盖
        String cookieHeader = extra.remove("Cookie");
        if (cookieHeader == null) {
            for (String k : new ArrayList<>(extra.keySet())) {
                if ("cookie".equalsIgnoreCase(k)) { cookieHeader = extra.remove(k); break; }
            }
        }
        if (!extra.isEmpty()) {
            try {
                context.setExtraHTTPHeaders(extra);
            } catch (Exception e) {
                log.warn("设置浏览器请求头失败: " + e.getMessage());
            }
        }
        try {
            String host = URI.create(seedUrl).getHost();
            List<com.microsoft.playwright.options.Cookie> list = new ArrayList<>();
            Map<String, String> allCookies = new LinkedHashMap<>();
            if (session != null) allCookies.putAll(session.cookies);
            if (session != null && session.hasToken() && "cookie".equalsIgnoreCase(session.tokenPlacement)) {
                String name = session.tokenName == null || session.tokenName.trim().isEmpty()
                        ? "token" : session.tokenName.trim();
                allCookies.put(name, session.token);
            }
            if (cookieHeader != null) {
                for (String part : cookieHeader.split(";")) {
                    String s = part.trim();
                    int i = s.indexOf('=');
                    if (i > 0) allCookies.put(s.substring(0, i).trim(), s.substring(i + 1).trim());
                }
            }
            if (!allCookies.isEmpty()) {
                for (Map.Entry<String, String> e : allCookies.entrySet()) {
                    com.microsoft.playwright.options.Cookie c =
                            new com.microsoft.playwright.options.Cookie(e.getKey(), e.getValue());
                    c.setDomain(host);
                    c.setPath("/");
                    list.add(c);
                }
                context.addCookies(list);
            }
        } catch (Exception e) {
            log.warn("注入浏览器 Cookie 失败: " + e.getMessage());
        }
        page.onRequest(req -> {
            if (!options.captureNetwork || req == null) return;
            try {
                String type = req.resourceType() == null ? "" : req.resourceType().toLowerCase(Locale.ROOT);
                if (!type.equals("xhr") && !type.equals("fetch") && !type.equals("websocket")) return;
                Captured c = new Captured();
                c.url = req.url();
                c.method = req.method();
                c.resourceType = type;
                c.postData = req.postData() == null ? "" : req.postData();
                c.referer = currentDocument;
                Map<String, String> headers = req.headers();
                if (headers != null) {
                    String ct = headers.get("content-type");
                    if (ct != null) c.contentType = ct;
                }
                synchronized (current) {
                    current.add(c);
                }
            } catch (Exception ignored) {
            }
        });
    }

    @Override
    public FetchedPage fetch(String url, String referer, int depth) {
        FetchedPage out = new FetchedPage();
        out.url = url;
        long begin = System.currentTimeMillis();
        synchronized (current) {
            current.clear();
        }
        currentDocument = url;
        try {
            page.navigate(url, new Page.NavigateOptions()
                    .setWaitUntil(com.microsoft.playwright.options.WaitUntilState.DOMCONTENTLOADED)
                    .setTimeout(Math.max(5, options.timeoutSeconds) * 1000L));
            try {
                page.waitForLoadState(LoadState.NETWORKIDLE,
                        new Page.WaitForLoadStateOptions().setTimeout(6000));
            } catch (Exception ignored) {
            }
            // 触发懒加载，尽量把异步请求暴露出来
            try {
                page.evaluate("() => { try { window.scrollTo(0, document.body.scrollHeight); } catch(e){} }");
                page.waitForTimeout(500);
            } catch (Exception ignored) {
            }
            out.url = page.url() == null ? url : page.url();
            out.body = page.content();
            out.contentType = "text/html";
            out.textual = true;
            out.status = 200;
            synchronized (current) {
                out.captured.addAll(current);
                current.clear();
            }
        } catch (Exception e) {
            out.error = brief(e);
        } finally {
            out.elapsedMs = System.currentTimeMillis() - begin;
        }
        return out;
    }

    private static String brief(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) return e.getClass().getSimpleName();
        int idx = m.indexOf('\n');
        if (idx > 0) m = m.substring(0, idx);
        return m.length() > 240 ? m.substring(0, 240) : m;
    }

    @Override
    public void close() {
        try {
            if (page != null) page.close();
        } catch (Exception ignored) {
        }
    }
}
