package com.omni.business.assistance.pageanalysis.service;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Frame;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.WebSocket;
import com.microsoft.playwright.options.Cookie;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitUntilState;
import com.omni.business.assistance.pageanalysis.model.PageAnalysisRequest;
import com.omni.business.assistance.pageanalysis.model.PageApi;
import com.omni.business.assistance.pageanalysis.model.PageAsset;
import com.omni.business.assistance.pageanalysis.model.PageAnalysisResult;
import com.omni.business.assistance.pageanalysis.model.ParamDetail;
import com.omni.common.util.PlaywrightStealthUtil;
import com.omni.framework.crawler.DiscoveredUrl;
import com.omni.framework.crawler.LinkExtractor;
import com.omni.framework.crawler.SessionState;
import com.omni.framework.crawler.UrlClassifier;
import org.jsoup.Jsoup;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 页面分析执行器：只分析当前网页与一层 iframe，并模拟交互捕获接口。
 *
 * <p>交互阶段所有 XHR/Fetch 请求都会被拦截记录后取消，不会真正发送到目标服务；
 * 文件输入会塞入一个临时测试文件，以正常构造 multipart 请求体后再取消。</p>
 */
public class BrowserInteractionAnalyzer {

    private static final int MAX_SOURCE_CHARS = 300000;
    private static final String TAG_SCRIPT =
            "() => { var all = Array.from(document.querySelectorAll("
                    + "'button, a[href], input, select, textarea, [role=button], [onclick], [data-action], [data-url], "
                    + "tr[onclick], td[onclick], [class*=btn], [class*=action], [class*=edit], [class*=delete], "
                    + "[class*=detail], [class*=tab], [class*=page], [class*=modal], [class*=dialog]'));"
                    + " var out = []; all.forEach(function(e) {"
                    + " var type = (e.type || '').toLowerCase(); if (type === 'hidden') return;"
                    + " var uid = e.getAttribute('data-pa-uid');"
                    + " if (!uid) { window.__paUid = (window.__paUid || 0) + 1; uid = 'u' + window.__paUid;"
                    + " e.setAttribute('data-pa-uid', uid); }"
                    + " var text = (e.innerText || e.value || e.getAttribute('aria-label') || e.getAttribute('title') || e.name || '').trim();"
                    + " out.push({ uid: uid, tag: e.tagName.toLowerCase(), type: type,"
                    + " text: text.slice(0, 80), name: e.name || '', id: e.id || '',"
                    + " cls: String(e.className || '').slice(0, 80), ph: e.placeholder || '',"
                    + " href: e.getAttribute('href') || '', onclick: e.getAttribute('onclick') || '' });"
                    + " }); return out; }";
    private static final String BLOCK_NAV_SCRIPT =
            "() => { document.addEventListener('click', function(ev) {"
                    + " var a = ev.target && ev.target.closest ? ev.target.closest('a[href]') : null;"
                    + " if (a) ev.preventDefault(); }, true);"
                    + " document.addEventListener('submit', function(ev) { ev.preventDefault(); }, true); }";
    private static final String SELECT_SCRIPT =
            "(el) => { try { if (el.options && el.options.length > 1) { el.selectedIndex = 1;"
                    + " el.dispatchEvent(new Event('change', { bubbles: true })); } } catch (e) {} }";
    private static final Pattern ID_PATTERN = Pattern.compile(
            "\"(?:id|uuid|fileId|parentId|dirId|folderId|nodeId|code|key)\"\\s*:\\s*\"?([A-Za-z0-9_\\-]{1,64})\"?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FILE_EXT = Pattern.compile(
            "(?i)\\.(zip|rar|7z|tar|gz|tgz|pdf|doc|docx|xls|xlsx|csv|txt|png|jpe?g|gif|bmp|bin|exe|iso)(\\?|$)");

    private final PageAnalysisRequest options;
    private final SessionState session;
    private final PageAnalysisResult result;
    private final BooleanSupplier stopped;
    private final Consumer<String> logger;

    private final Map<String, PageApi> apiMap = new LinkedHashMap<>();
    private final List<CapturedRequest> captured = Collections.synchronizedList(new ArrayList<>());
    private final List<Response> scriptResponses = Collections.synchronizedList(new ArrayList<>());
    private final List<Response> apiResponses = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, String> responseSamples = new LinkedHashMap<>();
    private final List<String> discoveredIds = new ArrayList<>();
    private final Set<String> seenUids = new LinkedHashSet<>();
    private final Set<String> seenSignatures = new LinkedHashSet<>();
    private final AtomicReference<String> currentAction = new AtomicReference<>("页面加载");
    private final AtomicBoolean simulating = new AtomicBoolean(false);

    private Page page;
    private Path dummyFile;

    public BrowserInteractionAnalyzer(PageAnalysisRequest options, SessionState session,
                                      PageAnalysisResult result, BooleanSupplier stopped, Consumer<String> logger) {
        this.options = options;
        this.session = session;
        this.result = result;
        this.stopped = stopped;
        this.logger = logger;
    }

    public void analyze() {
        if (!options.useBrowser) {
            log("未选择浏览器渲染，仅做当前页 HTTP 静态解析（不会执行 JS、也不会模拟交互）");
            fallbackHttp();
            return;
        }
        if (!PlaywrightStealthUtil.ensureAvailable()) {
            result.error = "浏览器渲染不可用：请检查 playwright.enabled 与浏览器环境；本次仅做静态解析";
            log(result.error);
            fallbackHttp();
            return;
        }
        try {
            page = PlaywrightStealthUtil.createDefaultPage();
            page.setDefaultTimeout(Math.max(800, Math.min(3000, options.timeoutSeconds * 1000)));
            applySession();
            installHooks();
            String startUrl = options.resolvedStartUrl();
            result.finalUrl = startUrl;
            result.usedBrowser = true;
            log("打开当前页面：" + startUrl);
            page.navigate(startUrl, new Page.NavigateOptions()
                    .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                    .setTimeout(Math.max(5000, options.timeoutSeconds * 1000)));
            try {
                page.waitForLoadState(LoadState.NETWORKIDLE,
                        new Page.WaitForLoadStateOptions().setTimeout(6000));
            } catch (Exception ignored) {
            }
            flushCaptured();
            collectAssetsAndStatic(page.mainFrame(), page.url(), "", "页面静态解析");

            if (options.includeIframes && options.iframeDepth > 0) {
                collectFrameTree(page.mainFrame(), 1, page.url());
            }

            if (options.interactions && !stopped.getAsBoolean()) {
                simulating.set(true);
                try {
                    simulateFrame(page.mainFrame(), "主页面");
                    if (options.includeIframes && options.iframeDepth > 0) {
                        simulateFrameTree(page.mainFrame(), 1, "iframe");
                    }
                    flushCaptured();
                } finally {
                    simulating.set(false);
                }
            }
        } catch (Exception e) {
            result.error = brief(e);
            log("页面分析失败：" + result.error);
        } finally {
            sortAndFinish();
        }
    }

    private void collectFrameTree(Frame frame, int depth, String parentUrl) {
        List<Frame> children = frame.childFrames();
        if (children == null || children.isEmpty()) return;
        result.frameCount += children.size();
        log("发现 iframe " + children.size() + " 个（深度 " + depth + "/" + options.iframeDepth + "）");
        for (Frame child : children) {
            if (stopped.getAsBoolean()) break;
            if (child == null || child == frame) continue;
            collectAssetsAndStatic(child, child.url(), parentUrl, "iframe 静态解析");
            if (depth < options.iframeDepth) collectFrameTree(child, depth + 1, child.url());
        }
    }

    private void simulateFrameTree(Frame frame, int depth, String labelPrefix) {
        List<Frame> children = frame.childFrames();
        if (children == null || children.isEmpty()) return;
        for (int i = 0; i < children.size(); i++) {
            if (stopped.getAsBoolean()) break;
            Frame child = children.get(i);
            if (child == null || child == frame) continue;
            simulateFrame(child, labelPrefix + (depth) + "." + (i + 1));
            flushCaptured();
            if (depth < options.iframeDepth) simulateFrameTree(child, depth + 1, labelPrefix + (i + 1) + ".");
        }
    }

    /** 收到停止指令时立即关闭页面，中断后续交互 */
    public void stop() {
        close();
    }

    /** 浏览器实例由全局工具复用，这里只关闭 page 与临时文件 */
    public void close() {
        try {
            if (page != null) page.close();
        } catch (Exception ignored) {
        }
        try {
            if (dummyFile != null) Files.deleteIfExists(dummyFile);
        } catch (Exception ignored) {
        }
    }

    // ==================== 浏览器配置与钩子 ====================

    private void applySession() {
        BrowserContext context = page.context();
        Map<String, String> extra = new LinkedHashMap<>();
        if (options.headers != null) {
            for (PageAnalysisRequest.Header h : options.headers) {
                if (h != null && h.enabled && h.name != null && !h.name.trim().isEmpty()) {
                    extra.put(h.name.trim(), h.value == null ? "" : h.value);
                }
            }
        }
        if (session != null && session.hasToken() && "header".equalsIgnoreCase(session.tokenPlacement)
                && session.tokenName != null && !session.tokenName.isEmpty()) {
            extra.putIfAbsent(session.tokenName,
                    (session.tokenPrefix == null ? "" : session.tokenPrefix) + session.token);
        }
        if (!extra.isEmpty()) {
            try {
                context.setExtraHTTPHeaders(extra);
            } catch (Exception e) {
                log("设置请求头失败：" + e.getMessage());
            }
        }
        if (session != null && !session.cookies.isEmpty()) {
            try {
                String host = URI.create(options.resolvedStartUrl()).getHost();
                List<Cookie> list = new ArrayList<>();
                for (Map.Entry<String, String> e : session.cookies.entrySet()) {
                    Cookie c = new Cookie(e.getKey(), e.getValue());
                    c.setDomain(host);
                    c.setPath("/");
                    list.add(c);
                }
                context.addCookies(list);
            } catch (Exception e) {
                log("注入 Cookie 失败：" + e.getMessage());
            }
        }
    }

    private void installHooks() {
        page.onDialog(dialog -> {
            try {
                dialog.accept();
            } catch (Exception ignored) {
            }
        });
        page.onResponse(response -> {
            try {
                Request req = response.request();
                if (req == null) return;
                String type = req.resourceType() == null ? "" : req.resourceType().toLowerCase(Locale.ROOT);
                if ("script".equals(type)) scriptResponses.add(response);
                if ("xhr".equals(type) || "fetch".equals(type)) apiResponses.add(response);
            } catch (Exception ignored) {
            }
        });
        page.onWebSocket(ws -> {
            try {
                CapturedRequest c = new CapturedRequest();
                c.url = ws.url();
                c.method = "WS";
                c.resourceType = "websocket";
                c.action = currentAction.get();
                c.referer = page.url();
                c.canceled = false;
                captured.add(c);
            } catch (Exception ignored) {
            }
        });
        page.route("**/*", (Route route) -> {
            try {
                Request req = route.request();
                String type = req.resourceType() == null ? "" : req.resourceType().toLowerCase(Locale.ROOT);
                if (type.equals("xhr") || type.equals("fetch") || type.equals("eventsource") || type.equals("ping")) {
                    CapturedRequest c = new CapturedRequest();
                    c.url = req.url();
                    c.method = req.method();
                    c.resourceType = type;
                    c.postData = req.postData() == null ? "" : req.postData();
                    c.headers = req.headers() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(req.headers());
                    c.action = currentAction.get();
                    c.referer = page.url();
                    c.canceled = shouldCancel(req, c.action);
                    captured.add(c);
                    if (c.canceled) {
                        route.abort();
                    } else {
                        route.resume();
                    }
                    return;
                }
            } catch (Exception ignored) {
            }
            try {
                route.resume();
            } catch (Exception ignored) {
            }
        });
    }

    // ==================== 静态资源与表面 API ====================

    private void collectAssetsAndStatic(Frame frame, String pageUrl, String parentUrl, String sourceLabel) {
        if (frame == null) return;
        String html;
        try {
            html = frame.content();
        } catch (Exception e) {
            log("读取页面内容失败：" + e.getMessage());
            return;
        }
        String base = pageUrl == null || pageUrl.isEmpty() ? options.resolvedStartUrl() : pageUrl;
        String title = "";
        try {
            title = Jsoup.parse(html).title();
        } catch (Exception ignored) {
        }
        result.assets.add(new PageAsset("HTML", base, parentUrl, title, truncate(html, MAX_SOURCE_CHARS)));
        staticFromHtml(html, base, parentUrl, sourceLabel);

        List<Response> snapshot;
        synchronized (scriptResponses) {
            snapshot = new ArrayList<>(scriptResponses);
        }
        for (Response resp : snapshot) {
            if (stopped.getAsBoolean()) break;
            if (!options.showJs) continue;
            String frameUrl = responseFrameUrl(resp);
            if (!frameUrl.equals(base)) continue;
            String text;
            try {
                text = resp.text();
            } catch (Exception e) {
                continue;
            }
            String name = fileName(resp.url());
            result.assets.add(new PageAsset("JS", resp.url(), frameUrl, name, truncate(text, MAX_SOURCE_CHARS)));
            staticFromJs(text, resp.url(), frameUrl, sourceLabel);
        }
    }

    private void staticFromHtml(String html, String baseUrl, String frameUrl, String sourceLabel) {
        if (html == null || html.isEmpty()) return;
        try {
            for (LinkExtractor.Link l : LinkExtractor.extractPage(html, baseUrl, true)) {
                addStaticLink(l, baseUrl, frameUrl, sourceLabel);
            }
        } catch (Exception e) {
            log("HTML 静态解析失败：" + e.getMessage());
        }
    }

    private void staticFromJs(String js, String scriptUrl, String frameUrl, String sourceLabel) {
        if (js == null || js.isEmpty()) return;
        try {
            for (LinkExtractor.Link l : LinkExtractor.extractFromJs(js, scriptUrl)) {
                addStaticLink(l, scriptUrl, frameUrl, sourceLabel);
            }
        } catch (Exception e) {
            log("JS 静态解析失败：" + e.getMessage());
        }
    }

    private void addStaticLink(LinkExtractor.Link l, String referer, String frameUrl, String sourceLabel) {
        if (l == null || l.url == null || l.url.isEmpty()) return;
        DiscoveredUrl d = UrlClassifier.build(l.url, l.method, l.source, referer);
        if (!wantedKind(d.kind)) return;
        PageApi api = new PageApi(d.url, d.method);
        applyClassification(api, d);
        api.source = sourceLabel;
        api.sourceLabel = sourceLabel;
        api.referer = referer;
        api.frameUrl = frameUrl == null ? "" : frameUrl;
        api.addNote(l.note);
        PageParamParser.parseUrl(api, d.url);
        PageParamParser.addStaticParams(api, d.params, "URL", "MEDIUM");
        PageParamParser.addStaticParams(api, l.params, "FORM", "MEDIUM");
        api.addSource(sourceLabel);
        addApi(api);
    }

    // ==================== 交互模拟 ====================

    private void simulateFrame(Frame frame, String label) {
        int totalLimit = Math.max(0, Math.min(options.maxInteractions, 300));
        int depthLimit = Math.max(1, Math.min(5, options.interactionDepth <= 0 ? 2 : options.interactionDepth));
        int totalDone = 0;
        for (int round = 1; round <= depthLimit && totalDone < totalLimit && !stopped.getAsBoolean(); round++) {
            List<Map<String, Object>> candidates;
            try {
                blockNavigation(frame);
                candidates = castList(frame.evaluate(TAG_SCRIPT));
            } catch (Exception e) {
                log(label + " 第 " + round + " 轮交互元素扫描失败：" + e.getMessage());
                break;
            }
            int done = 0;
            for (Map<String, Object> c : candidates) {
                if (stopped.getAsBoolean() || totalDone >= totalLimit) break;
                String uid = str(c.get("uid"));
                String type = str(c.get("type"));
                String tag = str(c.get("tag"));
                String text = str(c.get("text"));
                String name = str(c.get("name"));
                String id = str(c.get("id"));
                String cls = str(c.get("cls"));
                String signature = tag + "|" + type + "|" + text + "|" + name + "|" + id + "|" + cls;
                if (uid.isEmpty() || !seenUids.add(label + "|" + uid) || !seenSignatures.add(signature)) continue;
                String action = label + " R" + round + " · " + (text.isEmpty() ? (tag + "[" + uid + "]") : text);
                String selector = "[data-pa-uid=\"" + uid + "\"]";
                try {
                    Locator loc = frame.locator(selector);
                    if (loc.count() == 0) continue;
                    currentAction.set(action);
                    if ("file".equals(type)) {
                        loc.setInputFiles(ensureDummyFile());
                        log("模拟文件选择：" + action);
                    } else if ("select".equals(tag)) {
                        loc.evaluate(SELECT_SCRIPT);
                    } else if ("checkbox".equals(type) || "radio".equals(type)) {
                        loc.evaluate("(el) => el.click()");
                    } else if (isTextInput(type, tag)) {
                        loc.fill(pickValue(name, id, str(c.get("ph"))));
                    } else {
                        loc.click();
                    }
                    result.interactionCount++;
                    totalDone++;
                    done++;
                    page.waitForTimeout(Math.max(0, Math.min(3000, options.interactionWaitMs)));
                    flushCaptured();
                } catch (Exception e) {
                    log("模拟交互失败 " + action + "：" + brief(e));
                }
            }
            if (done == 0) break;
            log(label + " 第 " + round + " 轮模拟 " + done + " 个交互（累计 " + totalDone + "）");
        }
        if (totalDone > 0) {
            log(label + " 共模拟 " + totalDone + " 个交互；安全 GET 已放行，非 GET/文件类请求已取消");
        }
    }

    private static boolean isTextInput(String type, String tag) {
        return "text".equals(type) || "search".equals(type) || "email".equals(type)
                || "tel".equals(type) || "number".equals(type) || "url".equals(type)
                || "password".equals(type) || "textarea".equals(tag);
    }

    private String pickValue(String name, String id, String placeholder) {
        String hint = (name + " " + id + " " + placeholder).toLowerCase(Locale.ROOT);
        if (discoveredIds != null && !discoveredIds.isEmpty()
                && hint.matches(".*(id|code|key|file|dir|folder|node|parent).*")) {
            return discoveredIds.get(0);
        }
        if (hint.matches(".*(search|keyword|query|name|title).*")) return "a";
        return "test";
    }

    private void blockNavigation(Frame frame) {
        try {
            frame.evaluate(BLOCK_NAV_SCRIPT);
        } catch (Exception ignored) {
        }
    }

    private Path ensureDummyFile() throws IOException {
        if (dummyFile == null) {
            dummyFile = Files.createTempFile("page-analysis-upload-", ".txt");
            Files.write(dummyFile, "page analysis dummy upload file".getBytes(StandardCharsets.UTF_8));
        }
        return dummyFile;
    }

    // ==================== 捕获结果归并 ====================

    private void flushCaptured() {
        processApiResponses();
        List<CapturedRequest> copy;
        synchronized (captured) {
            copy = new ArrayList<>(captured);
            captured.clear();
        }
        for (CapturedRequest c : copy) {
            if (c.canceled) result.canceledRequests++;
            PageApi api = capturedToApi(c);
            if (api != null) addApi(api);
        }
        processApiResponses();
        for (PageApi api : apiMap.values()) {
            if ((api.responseSample == null || api.responseSample.isEmpty())
                    && responseSamples.containsKey(api.signature())) {
                api.responseSample = responseSamples.get(api.signature());
            }
        }
    }

    private void processApiResponses() {
        List<Response> copy;
        synchronized (apiResponses) {
            copy = new ArrayList<>(apiResponses);
            apiResponses.clear();
        }
        for (Response r : copy) {
            try {
                Request req = r.request();
                if (req == null || !"GET".equalsIgnoreCase(req.method())) continue;
                String key = req.method().toUpperCase(Locale.ROOT) + " "
                        + UrlClassifier.normalize(req.url());
                String text = r.text();
                if (text == null || text.isEmpty()) continue;
                responseSamples.put(key, truncate(text, 4000));
                Matcher m = ID_PATTERN.matcher(text);
                while (m.find()) {
                    String v = m.group(1);
                    if (!v.isEmpty() && !"true".equalsIgnoreCase(v) && !"null".equalsIgnoreCase(v)
                            && !discoveredIds.contains(v)) discoveredIds.add(v);
                    if (discoveredIds.size() >= 50) break;
                }
            } catch (Exception ignored) {
            }
        }
    }

    private boolean shouldCancel(Request req, String action) {
        if (!simulating.get()) return false;
        if (!options.allowSafeGet) return true;
        String method = req.method() == null ? "GET" : req.method().toUpperCase(Locale.ROOT);
        if (!"GET".equals(method)) return true;
        String url = req.url() == null ? "" : req.url();
        if (FILE_EXT.matcher(url).find() || url.toLowerCase(Locale.ROOT).contains("/download")
                || url.toLowerCase(Locale.ROOT).contains("/export")) return true;
        String a = action == null ? "" : action.toLowerCase(Locale.ROOT);
        return a.contains("下载") || a.contains("导出") || a.contains("download") || a.contains("export");
    }

    private PageApi capturedToApi(CapturedRequest c) {
        String url = UrlClassifier.normalize(c.url);
        if (url.isEmpty()) return null;
        DiscoveredUrl d = UrlClassifier.build(url, c.method, "NETWORK", c.referer);
        UrlClassifier.classify(d, contentTypeOf(c.headers));
        PageApi api = new PageApi(d.url, d.method);
        applyClassification(api, d);
        api.source = c.canceled ? "INTERACTION" : (simulating.get() ? "INTERACTION_SAFE_GET" : "BROWSER_LOAD");
        api.sourceLabel = c.canceled ? "浏览器交互捕获（已取消）"
                : (simulating.get() ? "交互触发 · 安全 GET 放行" : "页面加载请求");
        api.responseSample = responseSamples.getOrDefault(api.signature(), "");
        api.referer = c.referer == null ? "" : c.referer;
        api.action = c.action == null ? "" : c.action;
        api.canceled = c.canceled;
        api.contentType = contentTypeOf(c.headers);
        api.addNote(c.canceled ? "请求已拦截取消，未真正发送到服务端"
                : (simulating.get() ? "交互触发的安全 GET，已放行以获取响应样本" : "页面加载时真实发出的请求"));
        if (c.headers != null) PageParamParser.parseHeaders(api, c.headers);
        PageParamParser.parseUrl(api, d.url);
        PageParamParser.parseBody(api, c.postData, api.contentType);
        api.addSource(api.sourceLabel);
        return api;
    }

    private void addApi(PageApi api) {
        if (api == null) return;
        String key = api.signature();
        PageApi existing = apiMap.get(key);
        if (existing == null) {
            apiMap.put(key, api);
            result.items.add(api);
            return;
        }
        existing.addAction(api.action);
        existing.addSource(api.source);
        existing.addNote(api.note);
        if (api.canceled) existing.canceled = true;
        if (existing.contentType.isEmpty()) existing.contentType = api.contentType;
        if (existing.postDataRaw.isEmpty()) existing.postDataRaw = api.postDataRaw;
        if (existing.responseSample.isEmpty()) existing.responseSample = api.responseSample;
        if (existing.headers.isEmpty()) existing.headers.addAll(api.headers);
        for (ParamDetail p : api.params) {
            existing.addParam(p);
        }
    }

    private void applyClassification(PageApi api, DiscoveredUrl d) {
        api.kind = d.kind;
        api.category = d.category;
        api.group = d.group;
    }

    private void sortAndFinish() {
        result.items.sort(Comparator
                .comparingInt((PageApi a) -> kindOrder(a.kind))
                .thenComparing(a -> a.url == null ? "" : a.url)
                .thenComparing(a -> a.method == null ? "" : a.method));
        result.finishedAt = System.currentTimeMillis();
    }

    // ==================== HTTP 降级 ====================

    private void fallbackHttp() {
        String url = options.resolvedStartUrl();
        result.finalUrl = url;
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(Math.max(5, options.timeoutSeconds)))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.max(5, options.timeoutSeconds)))
                    .GET();
            if (session != null && !session.cookieHeader().isEmpty()) b.header("Cookie", session.cookieHeader());
            HttpResponse<String> resp = client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String html = resp.body();
            result.assets.add(new PageAsset("HTML", resp.uri().toString(), "", "", truncate(html, MAX_SOURCE_CHARS)));
            staticFromHtml(html, resp.uri().toString(), "", "HTTP 静态解析");
            if (options.showJs) {
                for (LinkExtractor.Link l : LinkExtractor.extractPage(html, resp.uri().toString(), true)) {
                    if (!"SCRIPT".equals(l.source)) continue;
                    try {
                        HttpResponse<String> js = client.send(HttpRequest.newBuilder(URI.create(l.url)).GET().build(),
                                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                        result.assets.add(new PageAsset("JS", l.url, "", fileName(l.url),
                                truncate(js.body(), MAX_SOURCE_CHARS)));
                        staticFromJs(js.body(), l.url, "", "JS 静态解析");
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception e) {
            result.error = brief(e);
            log("HTTP 静态解析失败：" + result.error);
        } finally {
            sortAndFinish();
        }
    }

    // ==================== 工具 ====================

    private static boolean wantedKind(String kind) {
        return "API".equals(kind) || "FORM".equals(kind) || "WS".equals(kind) || "FILE".equals(kind);
    }

    private static int kindOrder(String kind) {
        if ("API".equals(kind)) return 1;
        if ("FILE".equals(kind)) return 2;
        if ("FORM".equals(kind)) return 3;
        if ("WS".equals(kind)) return 4;
        return 9;
    }

    private static String contentTypeOf(Map<String, String> headers) {
        if (headers == null) return "";
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && "content-type".equalsIgnoreCase(e.getKey())) {
                return e.getValue() == null ? "" : e.getValue();
            }
        }
        return "";
    }

    private static String responseFrameUrl(Response response) {
        try {
            Frame f = response.frame();
            return f == null ? "" : f.url();
        } catch (Exception e) {
            return "";
        }
    }

    private static String fileName(String url) {
        if (url == null) return "script.js";
        String p = url.split("\\?")[0];
        int idx = p.lastIndexOf('/');
        return idx >= 0 && idx + 1 < p.length() ? p.substring(idx + 1) : "script.js";
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "\n…（内容已截断）" : s;
    }

    private static String brief(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    private void log(String msg) {
        result.log(msg);
        if (logger != null) logger.accept(msg);
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    private static int intVal(Object v) {
        if (v == null) return -1;
        try {
            return v instanceof Number ? ((Number) v).intValue() : Integer.parseInt(String.valueOf(v));
        } catch (Exception e) {
            return -1;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castList(Object v) {
        if (v instanceof List) return (List<Map<String, Object>>) v;
        return new ArrayList<>();
    }

    private static class CapturedRequest {
        String url = "";
        String method = "GET";
        String resourceType = "";
        String postData = "";
        Map<String, String> headers = new LinkedHashMap<>();
        String action = "";
        String referer = "";
        boolean canceled;
    }
}
