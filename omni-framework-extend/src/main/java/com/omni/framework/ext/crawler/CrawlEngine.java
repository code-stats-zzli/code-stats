package com.omni.framework.ext.crawler;

import com.omni.common.util.PlaywrightStealthUtil;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * 通用爬虫引擎：广度优先遍历站点，边抓页面边提取链接与接口。
 *
 * <p>能力：深度/页面数/同域限制、包含与排除正则、限速、并发、随时停止、
 * 登录会话复用、可选无头浏览器渲染与网络请求捕获。</p>
 */
public class CrawlEngine {

    private static final Logger log = LoggerFactory.getLogger(CrawlEngine.class);

    public interface Listener {
        void onProgress(int fetched, int queued, int discovered, String currentUrl);

        void onDiscovered(DiscoveredUrl url);

        void onLog(String message);
    }

    private final CrawlOptions options;
    private final SessionState session;
    private final Listener listener;
    private final AtomicBoolean stopped = new AtomicBoolean(false);

    private final Map<String, DiscoveredUrl> results = new ConcurrentHashMap<>();
    private final Set<String> visited = ConcurrentHashMap.newKeySet();
    private final AtomicInteger fetched = new AtomicInteger();
    private final AtomicInteger failed = new AtomicInteger();
    /** 已提交的抓取槽位数：在提交任务前原子预留，作为页面上限的硬门禁（不受 fetch 完成滞后影响） */
    private final AtomicInteger submitted = new AtomicInteger();
    private volatile PageFetcher fetcher;
    private volatile String seedHost = "";

    public CrawlEngine(CrawlOptions options, SessionState session, Listener listener) {
        this.options = options == null ? new CrawlOptions() : options;
        this.session = session == null ? new SessionState() : session;
        this.listener = listener;
    }

    public void stop() {
        stopped.set(true);
    }

    public boolean isStopped() {
        return stopped.get();
    }

    /** 抓取过程中的实时快照（用于前端边抓边看） */
    public List<DiscoveredUrl> snapshot() {
        List<DiscoveredUrl> list = new ArrayList<>(results.values());
        list.sort(Comparator
                .comparingInt((DiscoveredUrl u) -> kindOrder(u.kind))
                .thenComparing(u -> u.group == null ? "" : u.group)
                .thenComparing(u -> u.url == null ? "" : u.url));
        return list;
    }

    public CrawlResult crawl() {
        CrawlResult result = new CrawlResult();
        result.startUrl = options.resolvedStartUrl();
        long begin = System.currentTimeMillis();
        result.startedAt = begin;

        String seed = UrlClassifier.normalize(result.startUrl);
        if (seed.isEmpty()) {
            result.error = "起始地址不合法：" + result.startUrl;
            result.finishedAt = System.currentTimeMillis();
            return result;
        }
        result.finalUrl = seed;
        try {
            seedHost = java.net.URI.create(seed).getHost();
        } catch (Exception ignored) {
            seedHost = "";
        }

        boolean browser = options.useBrowser;
        if (browser && !PlaywrightStealthUtil.isAvailable()) {
            log("浏览器渲染不可用（playwright.enabled=false 或初始化失败），已自动降级为 HTTP 抓取");
            browser = false;
        }
        result.usedBrowser = browser;
        result.connectorName = session.connectorName == null ? "" : session.connectorName;
        result.authUsed = session.authMode == null || session.authMode.trim().isEmpty()
                ? (session.hasToken() ? "token" : (session.cookies.isEmpty() ? "anonymous" : "cookie"))
                : session.authMode;
        result.credentialHint = session.credentialHint == null ? "" : session.credentialHint;
        try {
            fetcher = browser ? new BrowserPageFetcher(options, session, seed)
                    : new HttpPageFetcher(options, session, seed);
        } catch (Exception e) {
            log("浏览器初始化失败，降级为 HTTP 抓取：" + e.getMessage());
            browser = false;
            result.usedBrowser = false;
            fetcher = new HttpPageFetcher(options, session, seed);
        }

        int workers = Math.max(1, Math.min(options.concurrency, 8));
        if (browser) workers = 1;

        Pattern include = compile(options.includePattern);
        Pattern exclude = compile(options.excludePattern);

        Deque<Item> queue = new ArrayDeque<>();
        queue.add(new Item(seed, 0, "", "GET", "SEED"));
        visited.add("GET " + seed);

        Object lock = new Object();
        AtomicInteger active = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        log("开始抓取 " + seed + "（深度 " + options.maxDepth + "，页面上限 " + options.maxPages
                + "，并发 " + workers + (browser ? "，浏览器模式" : "，HTTP 模式") + "）");
        if (session.loggedIn) {
            result.loginMessage = session.message;
            log("登录会话已就绪：" + session.message);
        }

        try {
            while (!stopped.get()) {
                Item item;
                synchronized (lock) {
                    while (queue.isEmpty() && active.get() > 0 && !stopped.get()) {
                        lock.wait(150);
                    }
                    if (queue.isEmpty() && active.get() == 0) break;
                    if (stopped.get()) break;
                    item = queue.pollFirst();
                }
                if (item == null) continue;
                if (!allow(item.url, include, exclude)) continue;
                // 硬门禁：提交前原子预留槽位。getAndIncrement 返回预留前的序号，
                // 只有序号 < maxPages 才真正提交，保证「已提交数」严格不超过上限，
                // 不受 fetch 完成滞后与并发在途任务影响。超限时直接 break 收尾。
                if (submitted.getAndIncrement() >= options.maxPages) {
                    break;
                }
                active.incrementAndGet();
                final Item task = item;
                pool.submit(() -> {
                    try {
                        process(task, result, queue, include, exclude, lock);
                    } catch (Exception e) {
                        log("处理异常 " + task.url + "：" + e.getMessage());
                    } finally {
                        active.decrementAndGet();
                        synchronized (lock) {
                            lock.notifyAll();
                        }
                    }
                });
                sleep(options.delayMs);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            pool.shutdown();
            try {
                if (!pool.awaitTermination(90, TimeUnit.SECONDS)) pool.shutdownNow();
            } catch (InterruptedException e) {
                pool.shutdownNow();
                Thread.currentThread().interrupt();
            }
            if (fetcher != null) fetcher.close();
        }

        result.crawledPages = fetched.get();
        result.failedCount = failed.get();
        result.stopped = stopped.get();
        result.finishedAt = System.currentTimeMillis();
        result.urls = new ArrayList<>(results.values());
        result.urls.sort(Comparator
                .comparingInt((DiscoveredUrl u) -> kindOrder(u.kind))
                .thenComparing(u -> u.group == null ? "" : u.group)
                .thenComparing(u -> u.url == null ? "" : u.url));
        buildCounters(result);
        log("抓取结束：请求 " + result.crawledPages + " 个，发现地址 " + result.urls.size()
                + " 条，用时 " + ((result.finishedAt - begin) / 1000) + " 秒");
        return result;
    }

    // ==================== 单页处理 ====================

    private void process(Item item, CrawlResult result, Deque<Item> queue,
                         Pattern include, Pattern exclude, Object lock) {
        if (stopped.get()) return;
        PageFetcher.FetchedPage page;
        try {
            page = fetcher.fetch(item.url, item.referer, item.depth);
        } catch (Exception e) {
            failed.incrementAndGet();
            log("抓取失败 " + item.url + "：" + e.getMessage());
            return;
        }
        fetched.incrementAndGet();
        result.requestCount = fetched.get();

        if (page.error != null && !page.error.isEmpty()) {
            failed.incrementAndGet();
            log("抓取失败 " + item.url + "：" + page.error);
            DiscoveredUrl d = results.get("GET " + item.url);
            if (d != null) d.note = "请求失败：" + page.error;
            return;
        }

        String finalUrl = UrlClassifier.normalize(page.url);
        if (finalUrl.isEmpty()) finalUrl = item.url;
        String key = "GET " + finalUrl;
        DiscoveredUrl self = results.get(key);
        if (self == null) {
            self = UrlClassifier.build(finalUrl, "GET", item.source, item.referer);
            results.put(key, self);
            visited.add(key);
        }
        self.status = page.status;
        self.contentType = page.contentType == null ? "" : page.contentType;
        self.depth = item.depth;
        if (isHtml(page)) {
            UrlClassifier.classify(self, page.contentType);
            String t = LinkExtractor.title(page.body);
            if (!t.isEmpty()) self.title = t;
        } else {
            UrlClassifier.classify(self, page.contentType);
        }

        listenerProgress(result, finalUrl);
        if (listener != null && ("SEED".equals(item.source))) listener.onDiscovered(self);

        if (!page.textual || page.body == null || page.body.isEmpty()) {
            handleCaptured(page, finalUrl, queue, include, exclude, lock, item.depth);
            return;
        }

        // HTML：提取全部链接、表单、内联脚本
        if (isHtml(page)) {
            List<LinkExtractor.Link> links = LinkExtractor.extractPage(page.body, finalUrl, options.parseJs);
            for (LinkExtractor.Link l : links) {
                handleLink(l, finalUrl, item.depth, queue, include, exclude, lock);
            }
            log("页面 " + finalUrl + " 提取到 " + links.size() + " 个链接/接口");
        } else if (looksLikeJs(page)) {
            // 外链脚本：解析其中的接口地址
            List<LinkExtractor.Link> links = LinkExtractor.extractFromJs(page.body, finalUrl);
            for (LinkExtractor.Link l : links) {
                handleLink(l, finalUrl, item.depth, queue, include, exclude, lock);
            }
            if (!links.isEmpty()) log("脚本 " + finalUrl + " 解析出 " + links.size() + " 个地址");
        }

        handleCaptured(page, finalUrl, queue, include, exclude, lock, item.depth);
    }

    private void handleCaptured(PageFetcher.FetchedPage page, String pageUrl, Deque<Item> queue,
                                Pattern include, Pattern exclude, Object lock, int depth) {
        if (page.captured == null || page.captured.isEmpty()) return;
        int added = 0;
        for (PageFetcher.Captured c : page.captured) {
            String norm = UrlClassifier.normalize(c.url);
            if (norm.isEmpty() || norm.equals(pageUrl)) continue;
            String method = c.method == null || c.method.isEmpty() ? "GET" : c.method.toUpperCase(Locale.ROOT);
            String key = method + " " + norm;
            if (results.containsKey(key)) continue;
            if (countKind("API") >= options.maxApis) break;
            DiscoveredUrl d = UrlClassifier.build(norm, method, "NETWORK", pageUrl);
            d.contentType = c.contentType == null ? "" : c.contentType;
            UrlClassifier.classify(d, d.contentType);
            UrlClassifier.extractAllParams(d, c.postData, c.contentType);
            d.note = "浏览器捕获 " + (c.resourceType == null ? "" : c.resourceType);
            if (sameHost(norm) || !"EXTERNAL".equals(d.kind)) {
                results.put(key, d);
                if (listener != null) listener.onDiscovered(d);
                added++;
            }
        }
        if (added > 0) log("捕获 " + added + " 个网络接口请求（来自 " + pageUrl + "）");
    }

    private void handleLink(LinkExtractor.Link l, String referer, int depth, Deque<Item> queue,
                            Pattern include, Pattern exclude, Object lock) {
        if (l == null || l.url == null || l.url.isEmpty()) return;
        String method = l.method == null ? "GET" : l.method.toUpperCase(Locale.ROOT);
        String key = method + " " + l.url;
        boolean sameHost = sameHost(l.url);

        if (!sameHost && options.sameDomain) {
            // 跨域链接只记录，不抓取
            if (!results.containsKey(key) && "GET".equals(method) && isPageLike(l.url)) {
                DiscoveredUrl d = UrlClassifier.build(l.url, method, "EXTERNAL", referer);
                results.put(key, d);
                if (listener != null) listener.onDiscovered(d);
            }
            return;
        }
        if (!results.containsKey(key)) {
            if (!"GET".equals(method) && countKind("API") >= options.maxApis) return;
            DiscoveredUrl d = UrlClassifier.build(l.url, method, l.source, referer);
            if (!options.keepAssets && ("ASSET".equals(d.kind) || "STYLE".equals(d.kind))) return;
            if (!l.params.isEmpty()) {
                for (UrlParam p : l.params) {
                    if (!containsParam(d, p)) d.params.add(p);
                }
            }
            if (l.note != null && !l.note.isEmpty()) d.note = l.note;
            results.put(key, d);
            if (listener != null) listener.onDiscovered(d);
        }

        // 只有 GET 的页面/脚本才继续抓，接口不主动请求（避免副作用）
        if (!"GET".equals(method)) return;
        if (depth + 1 > options.maxDepth) return;
        if (!isCrawlable(l.url)) return;
        if (!allow(l.url, include, exclude)) return;
        // 入队门禁同步改用「已提交数」，与提交前的原子预留保持一致，
        // 避免滞后的 fetched 让队列无限膨胀。
        if (submitted.get() >= options.maxPages) return;
        if (visited.add(key)) {
            synchronized (lock) {
                queue.addLast(new Item(l.url, depth + 1, referer, "GET", l.source));
                lock.notifyAll();
            }
        }
    }

    // ==================== 判定辅助 ====================

    private boolean sameHost(String url) {
        try {
            String host = java.net.URI.create(url).getHost();
            return host != null && host.equalsIgnoreCase(seedHost);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isCrawlable(String url) {
        String p = UrlClassifier.path(url).toLowerCase(Locale.ROOT);
        if (p.matches(".*\\.(png|jpg|jpeg|gif|webp|svg|ico|bmp|avif|woff|woff2|ttf|otf|eot"
                + "|mp4|webm|mp3|wav|ogg|m3u8|pdf|zip|rar|7z|tar|gz|exe|dmg|iso|apk)$")) return false;
        if (p.endsWith(".css")) return false;
        if (p.endsWith(".js") || p.endsWith(".mjs")) return options.fetchScripts;
        return true;
    }

    private boolean isPageLike(String url) {
        String p = UrlClassifier.path(url).toLowerCase(Locale.ROOT);
        return !p.matches(".*\\.(js|mjs|css|png|jpg|jpeg|gif|webp|svg|ico|woff2?|ttf|otf|mp4|mp3|zip|pdf)$");
    }

    private boolean allow(String url, Pattern include, Pattern exclude) {
        if (include != null && !include.matcher(url).find()) return false;
        if (exclude != null && exclude.matcher(url).find()) return false;
        return true;
    }

    private static Pattern compile(String regex) {
        if (regex == null || regex.trim().isEmpty()) return null;
        try {
            return Pattern.compile(regex.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isHtml(PageFetcher.FetchedPage page) {
        String ct = page.contentType == null ? "" : page.contentType.toLowerCase(Locale.ROOT);
        if (ct.contains("html") || ct.contains("xhtml")) return true;
        if (!ct.isEmpty()) return false;
        String body = page.body == null ? "" : page.body.trim();
        return body.startsWith("<!doctype") || body.startsWith("<html") || body.startsWith("<");
    }

    private static boolean looksLikeJs(PageFetcher.FetchedPage page) {
        String ct = page.contentType == null ? "" : page.contentType.toLowerCase(Locale.ROOT);
        if (ct.contains("javascript") || ct.contains("ecmascript")) return true;
        return page.url != null && (page.url.contains(".js"));
    }

    private int countKind(String kind) {
        int n = 0;
        for (DiscoveredUrl d : results.values()) if (kind.equals(d.kind)) n++;
        return n;
    }

    private static boolean containsParam(DiscoveredUrl d, UrlParam p) {
        for (UrlParam e : d.params) {
            if (e.location.equals(p.location) && e.name.equals(p.name)) return true;
        }
        return false;
    }

    private void listenerProgress(CrawlResult result, String current) {
        if (listener == null) return;
        try {
            listener.onProgress(fetched.get(), 0, results.size(), current);
        } catch (Exception ignored) {
        }
    }

    private void log(String msg) {
        log.info(msg);
        if (listener != null) {
            try {
                listener.onLog(msg);
            } catch (Exception ignored) {
            }
        }
    }

    private static void buildCounters(CrawlResult result) {
        Map<String, Integer> counters = new LinkedHashMap<>();
        for (DiscoveredUrl d : result.urls) {
            counters.merge(d.kind == null ? "OTHER" : d.kind, 1, Integer::sum);
        }
        result.counters = counters;
    }

    private static int kindOrder(String kind) {
        if (kind == null) return 99;
        return switch (kind) {
            case "PAGE" -> 1;
            case "API" -> 2;
            case "FORM" -> 3;
            case "WS" -> 4;
            case "SCRIPT" -> 5;
            case "STYLE" -> 6;
            case "ASSET" -> 7;
            case "FILE" -> 8;
            case "EXTERNAL" -> 9;
            default -> 20;
        };
    }

    private static void sleep(long ms) {
        if (ms <= 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static class Item {
        final String url;
        final int depth;
        final String referer;
        final String method;
        final String source;

        Item(String url, int depth, String referer, String method, String source) {
            this.url = url;
            this.depth = depth;
            this.referer = referer;
            this.method = method;
            this.source = source;
        }
    }
}
