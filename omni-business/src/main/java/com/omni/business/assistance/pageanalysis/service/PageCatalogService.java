package com.omni.business.assistance.pageanalysis.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.pageanalysis.model.PageAnalysisResult;
import com.omni.business.assistance.pageanalysis.model.PageApi;
import com.omni.business.assistance.pageanalysis.model.PageCatalog;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.business.assistance.transfer.service.WebConnectorService;
import com.omni.framework.ext.crawler.DiscoveredUrl;
import com.omni.framework.ext.crawler.UrlParam;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.ext.resource.JsonTableStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 页面 API 目录服务：按连接器聚合已分析页面与页面 API 清单。
 *
 * <p>每个连接器一条记录（resources/database/connector_page_catalog.json）；
 * 每次页面分析完成后 upsert 一个页面：相同页面 id 覆盖，不存在则新增。</p>
 */
@Service
public class PageCatalogService {

    private static final Logger log = LoggerFactory.getLogger(PageCatalogService.class);
    private static final String TABLE = "connector_page_catalog";
    /** 未选择连接器时，网站/页面分析的结果归入的公共目录 id */
    public static final String ANONYMOUS_ID = "__anonymous__";
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Autowired
    private WebConnectorService connectorService;

    // ==================== 写入 ====================

    /**
     * 分析完成后写入目录。
     *
     * @return 写入后的页面 id
     */
    public synchronized String upsert(String connectorId, String taskId, String startUrl,
                                       String name, PageAnalysisResult result) {
        String cid = effectiveId(connectorId);
        PageCatalog catalog = load(cid);
        if (catalog == null) {
            catalog = new PageCatalog();
            catalog.connectorId = cid;
        }
        catalog.connectorName = connectorName(cid);
        catalog.updatedAt = System.currentTimeMillis();

        // 页面分析只处理"它分析的这一个页面"：先删除该 URL 对应的所有旧页面条目
        // （统一 id、旧格式 site_ id、以及网站分析存的同 URL 粗略页面），再重建，
        // 确保 API 列表是本次精细分析的完整结果，不留旧数据，也不动其它页面。
        String pageId = pageId(startUrl);
        String key = pageKey(startUrl);
        String legacyId = stableId("site", key);
        catalog.pages.removeIf(p -> p != null && (
                pageId.equals(p.id) || legacyId.equals(p.id)
                        || (p.url != null && !p.url.trim().isEmpty() && key.equals(pageKey(p.url)))));
        PageCatalog.Page page = new PageCatalog.Page();
        page.id = pageId;
        catalog.pages.add(page);
        page.url = startUrl == null ? "" : startUrl;
        page.path = pathOf(startUrl);
        page.name = (name == null || name.trim().isEmpty()) ? page.path : name.trim();
        page.taskId = taskId == null ? "" : taskId;
        // 页面分析是专业分析：标记来源为 PAGE（覆盖网站分析在此页的粗略结果）
        page.source = "PAGE";
        page.analyzedAt = System.currentTimeMillis();

        List<PageApi> apis = result == null ? new ArrayList<>() : result.items;
        List<PageApi> copy = new ArrayList<>();
        if (apis != null) {
            for (PageApi a : apis) {
                if (a == null) continue;
                PageApi saved = copyApi(a);
                // 稳定唯一 id：同页面同 method+URL 总是同一 id，便于覆盖与引用
                saved.id = stableId("api", pageId + "|" + saved.method + "|" + normalizeUrl(saved.url));
                copy.add(saved);
            }
        }
        copy.sort(Comparator.comparing((PageApi a) -> a.method == null ? "" : a.method)
                .thenComparing(a -> a.url == null ? "" : a.url));
        page.apis = copy;
        page.apiCount = copy.size();
        int pc = 0;
        for (PageApi a : copy) pc += a.params == null ? 0 : a.params.size();
        page.paramCount = pc;
        page.groups = PageCatalog.collectGroups(copy);

        persist(catalog);
        log.info("页面目录已更新：连接器 " + cid + "，页面 " + page.url + "，API " + page.apiCount);
        return pageId;
    }

    /**
     * 网站分析完成后自动保存：把整站遍历发现的「页面」连同每页关联的 API 写入页面目录。
     *
     * <p>与页面分析共用同一份目录、同一套页面 id（见 {@link #pageId}）：
     * <ul>
     *   <li>页面清单 = 遍历发现的 PAGE 地址（含无 API 的页面）+ 起始页兜底；</li>
     *   <li>每个页面的 API = referer 指向该页面的 API / 表单 / WebSocket；</li>
     *   <li>只保留页面地址与 API，不保存页面正文与 JS 源码；</li>
     *   <li>已被页面分析精细分析过的页面（source=PAGE）不覆盖，保留专业结果。</li>
     * </ul>
     *
     * @return 写入/更新的页面条目数
     */
    public synchronized int upsertSite(String connectorId, String taskId, String startUrl,
                                        String name, java.util.Collection<DiscoveredUrl> discovered) {
        String cid = effectiveId(connectorId);
        PageCatalog catalog = load(cid);
        if (catalog == null) {
            catalog = new PageCatalog();
            catalog.connectorId = cid;
        }
        // 网站分析 = 整站完整快照：先删除该连接器下所有旧的 SITE 页面，
        // 再用本次遍历结果重新生成，避免上次残留的页面/API 混进新结果。
        // 页面分析精细分析过的 PAGE 页面保留（只有页面分析自己会删/更新它）。
        int removed = 0;
        if (catalog.pages != null) {
            int before = catalog.pages.size();
            catalog.pages.removeIf(p -> p != null && "SITE".equals(p.source));
            removed = before - catalog.pages.size();
        }
        String seed = startUrl == null ? "" : startUrl;

        // 1) 页面清单：遍历发现的所有 PAGE（去重，按规范 URL），起始页兜底。
        //    凡未被识别为 API / 资源的地址都会被 UrlClassifier 归为 PAGE，
        //    即便只是路径（无扩展名）也算页面，这里全部收进来。
        Map<String, String> pageByKey = new LinkedHashMap<>(); // pageKey -> 展示 url
        if (!seed.isEmpty() && isPageUrl(seed)) pageByKey.put(pageKey(seed), seed);
        if (discovered != null) {
            for (DiscoveredUrl d : discovered) {
                if (d == null || !"PAGE".equals(d.kind) || d.url == null || d.url.trim().isEmpty()) continue;
                pageByKey.putIfAbsent(pageKey(d.url), d.url);
            }
        }

        // 2) 每个地址 → 它的来源地址（referer）。JS/SCRIPT 里的 API 的 referer 是 JS 文件，
        //    而 JS 文件的 referer 才是加载它的 HTML 页面；据此把 API 上溯归属到真正页面。
        //    注意：SCRIPT / STYLE / ASSET 等一律不作为页面。
        Map<String, String> parentByKey = new LinkedHashMap<>();
        if (discovered != null) {
            for (DiscoveredUrl d : discovered) {
                if (d == null || d.url == null || d.url.trim().isEmpty()) continue;
                String ref = d.referer == null ? "" : pageKey(d.referer);
                if (!ref.isEmpty()) parentByKey.putIfAbsent(pageKey(d.url), ref);
            }
        }

        // 3) API 归属：从 API 的 referer 沿 parent 链上溯，直到命中页面；否则归起始页。
        Map<String, List<DiscoveredUrl>> apisByPage = new LinkedHashMap<>();
        if (discovered != null) {
            for (DiscoveredUrl d : discovered) {
                if (d == null) continue;
                if (!"API".equals(d.kind) && !"FORM".equals(d.kind) && !"WS".equals(d.kind)) continue;
                String owner = resolveOwner(pageKey(d.referer), pageByKey.keySet(), parentByKey, pageKey(seed));
                apisByPage.computeIfAbsent(owner, k -> new ArrayList<>()).add(d);
            }
        }

        long now = System.currentTimeMillis();
        int touched = 0;
        for (Map.Entry<String, String> e : pageByKey.entrySet()) {
            String key = e.getKey();
            String pageUrl = e.getValue();
            String pid = pageId(pageUrl);
            PageCatalog.Page page = findPage(catalog, pid);
            // 兼容旧格式：早期版本用 site_ 前缀的 id，迁移时把同 URL 的旧条目移除，避免重复
            PageCatalog.Page legacy = findPage(catalog, stableId("site", key));
            if (legacy != null && legacy != page) catalog.pages.remove(legacy);
            // 页面分析做过专业分析的页面不覆盖（它的 API 更完整）
            if (page != null && "PAGE".equals(page.source)) continue;
            if (page == null) {
                page = new PageCatalog.Page();
                page.id = pid;
                catalog.pages.add(page);
            }
            page.url = pageUrl;
            page.path = pathOf(pageUrl);
            page.name = key.equals(pageKey(seed))
                    ? ((name == null || name.trim().isEmpty()) ? page.path : name.trim())
                    : page.path;
            page.taskId = taskId == null ? "" : taskId;
            page.source = "SITE";
            page.analyzedAt = now;

            List<PageApi> copy = new ArrayList<>();
            List<DiscoveredUrl> owned = apisByPage.get(key);
            if (owned != null) {
                for (DiscoveredUrl d : owned) copy.add(fromDiscovered(d, pid));
            }
            copy.sort(Comparator.comparing((PageApi a) -> a.method == null ? "" : a.method)
                    .thenComparing(a -> a.url == null ? "" : a.url));
            page.apis = copy;
            page.apiCount = copy.size();
            int pc = 0;
            for (PageApi a : copy) pc += a.params == null ? 0 : a.params.size();
            page.paramCount = pc;
            page.groups = PageCatalog.collectGroups(copy);
            touched++;
        }
        // 4) 清理历史遗留的「JS/资源页面」：它们本不该作为页面存在，
        //    其 API 按 referer 上溯归到加载它的 HTML 页面。
        purgeNonPages(catalog, parentByKey);
        // 即使本次没有页面（也要清掉旧快照），只要发生删除就必须落盘
        if (touched > 0 || removed > 0) {
            catalog.connectorName = connectorName(cid);
            catalog.updatedAt = now;
            persist(catalog);
        }
        log.info("网站分析页面目录已重建：连接器 " + cid + "，移除旧页面 " + removed
                + "，新页面 " + touched + "，来源 " + startUrl);
        return touched;
    }

    /**
     * 把 API 的 referer 上溯到它真正所属的页面。
     * <p>常见链：HTML 页面 → JS 文件 → API。JS 里的 API 应算 HTML 页面的 API，
     * JS 本身不能作为页面。沿 referer 链逐级上溯，命中页面即返回；带环与深度保护。</p>
     */
    private static String resolveOwner(String refererKey, java.util.Set<String> pageKeys,
                                        Map<String, String> parentByKey, String seedKey) {
        String cur = refererKey;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int depth = 0; depth < 16 && cur != null && !cur.isEmpty(); depth++) {
            if (!seen.add(cur)) break;           // 环保护
            if (pageKeys.contains(cur)) return cur;
            cur = parentByKey.get(cur);          // 上溯一层（如 JS → HTML）
        }
        return pageKeys.contains(seedKey) ? seedKey : "";
    }

    /**
     * 清理目录里的「非页面」条目：JS / CSS / 静态资源不能被当作页面，
     * 它们下面的 API 应归到加载它们的 HTML 页面。这里做兼容迁移，避免历史数据出现
     * 「JS 对应着 API」的情况。
     */
    private void purgeNonPages(PageCatalog catalog, Map<String, String> parentByKey) {
        if (catalog == null || catalog.pages == null || catalog.pages.isEmpty()) return;
        // 现存真页面 key（URL 规范形式）→ 页面对象
        Map<String, PageCatalog.Page> byKey = new LinkedHashMap<>();
        for (PageCatalog.Page p : catalog.pages) {
            if (p != null && p.url != null && !p.url.trim().isEmpty() && isPageUrl(p.url)) {
                byKey.put(pageKey(p.url), p);
            }
        }
        Map<String, PageCatalog.Page> touchedTargets = new LinkedHashMap<>();
        java.util.List<PageCatalog.Page> toRemove = new ArrayList<>();
        for (PageCatalog.Page p : catalog.pages) {
            if (p == null || p.url == null || p.url.trim().isEmpty()) continue;
            if (isPageUrl(p.url)) continue; // 真页面（含纯路径页面）保留
            String pkey = pageKey(p.url);
            // 非页面条目：把 API 沿 referer 链归到加载它的 HTML 页面
            java.util.Set<String> pageKeys = toKeySet(byKey);
            for (PageApi a : (p.apis == null ? new ArrayList<PageApi>() : p.apis)) {
                if (a == null) continue;
                // 从 JS 自身 key 上溯（JS 的 referer 指向 HTML 页面）
                String owner = resolveOwner(pkey, pageKeys, parentByKey, "");
                if (owner.isEmpty()) owner = resolveOwner(pageKey(a.referer), pageKeys, parentByKey, "");
                if (!owner.isEmpty()) {
                    PageCatalog.Page target = byKey.get(owner);
                    if (target.apis == null) target.apis = new ArrayList<>();
                    target.apis.add(a);
                    touchedTargets.put(owner, target);
                }
            }
            toRemove.add(p);
        }
        for (PageCatalog.Page target : touchedTargets.values()) recount(target);
        if (!toRemove.isEmpty()) {
            catalog.pages.removeAll(toRemove);
            log.info("页面目录清理：移除 " + toRemove.size() + " 个非页面条目（JS/资源），其 API 已归到来源页面");
        }
    }

    private static java.util.Set<String> toKeySet(Map<String, PageCatalog.Page> byKey) {
        return new java.util.LinkedHashSet<>(byKey.keySet());
    }

    private static void recount(PageCatalog.Page p) {
        if (p.apis == null) p.apis = new ArrayList<>();
        p.apiCount = p.apis.size();
        int pc = 0;
        for (PageApi a : p.apis) pc += a.params == null ? 0 : a.params.size();
        p.paramCount = pc;
        p.groups = PageCatalog.collectGroups(p.apis);
    }

    /** 是否可作为页面：JS/CSS/图片/字体等资源不算页面；其余（含纯路径）都算页面 */
    private static boolean isPageUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        String s = url.trim().toLowerCase(Locale.ROOT);
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        int h = s.indexOf('#');
        if (h >= 0) s = s.substring(0, h);
        String ext = "";
        int dot = s.lastIndexOf('.');
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf(':'));
        if (dot > slash) ext = s.substring(dot + 1);
        if (ext.isEmpty()) return true; // 纯路径按页面处理
        // 明确的接口后缀也不作为页面
        if (ext.equals("json") || ext.equals("do") || ext.equals("action") || ext.equals("ashx")
                || ext.equals("cgi") || ext.equals("jsp") || ext.equals("php") || ext.equals("aspx")) return false;
        // 静态资源后缀不作为页面
        if (ext.equals("js") || ext.equals("mjs") || ext.equals("css") || ext.equals("scss")
                || ext.equals("less") || ext.equals("map") || ext.equals("png") || ext.equals("jpg")
                || ext.equals("jpeg") || ext.equals("gif") || ext.equals("svg") || ext.equals("ico")
                || ext.equals("webp") || ext.equals("woff") || ext.equals("woff2") || ext.equals("ttf")
                || ext.equals("eot") || ext.equals("pdf") || ext.equals("zip") || ext.equals("txt")) return false;
        // .html/.htm/无扩展/其他路径型一律当作页面
        return true;
    }

    /** 统一的页面 id：网站分析与页面分析对同一 URL 得到同一 id */
    public static String pageId(String url) {
        return stableId("page", pageKey(url));
    }

    /** DiscoveredUrl（网站分析）→ PageApi（页面目录） */
    private static PageApi fromDiscovered(DiscoveredUrl d, String ownerPageId) {
        PageApi a = new PageApi(d.url, d.method);
        a.kind = d.kind == null ? "API" : d.kind;
        a.category = d.category == null ? "接口" : d.category;
        a.group = d.group == null ? "其他" : d.group;
        a.sourceLabel = "网站分析" + (d.source == null ? "" : " · " + d.source);
        a.referer = d.referer == null ? "" : d.referer;
        a.status = d.status;
        a.contentType = d.contentType == null ? "" : d.contentType;
        a.note = d.note == null ? "" : d.note;
        a.firstSeenAt = d.firstSeenAt;
        if (d.params != null) {
            for (UrlParam p : d.params) {
                if (p == null || p.name == null || p.name.isEmpty()) continue;
                com.omni.business.assistance.pageanalysis.model.ParamDetail pd =
                        new com.omni.business.assistance.pageanalysis.model.ParamDetail(
                                p.name, p.location, p.sample, "URL", "MEDIUM");
                pd.type = p.type;
                if (p.sample != null && !p.sample.isEmpty()) pd.samples.add(p.sample);
                a.addParam(pd);
            }
        }
        a.id = stableId("api", ownerPageId + "|" + a.method + "|" + normalizeUrl(a.url));
        return a;
    }

    private static PageCatalog.Page findPage(PageCatalog catalog, String pageId) {
        for (PageCatalog.Page p : catalog.pages) if (pageId.equals(p.id)) return p;
        return null;
    }

    /** 连接器 id 为空时归入公共匿名目录 */
    public static String effectiveId(String connectorId) {
        return connectorId == null || connectorId.trim().isEmpty() ? ANONYMOUS_ID : connectorId.trim();
    }

    public boolean deletePage(String connectorId, String pageId) {
        PageCatalog catalog = load(connectorId);
        if (catalog == null) return false;
        boolean removed = catalog.pages.removeIf(p -> pageId.equals(p.id));
        if (removed) { catalog.updatedAt = System.currentTimeMillis(); persist(catalog); }
        return removed;
    }

    // ==================== 查询 ====================

    /** 所有连接器目录摘要 */
    public List<Map<String, Object>> catalogs() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : JsonTableStore.rows(TABLE)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("connectorId", str(row.get("connectorId")));
            m.put("connectorName", str(row.get("connectorName")));
            m.put("pageCount", row.get("pageCount"));
            m.put("apiCount", row.get("apiCount"));
            m.put("updatedAt", row.get("updatedAt"));
            out.add(m);
        }
        out.sort(Comparator.comparingLong((Map<String, Object> m) -> num(m.get("updatedAt"))).reversed());
        return out;
    }

    /** 单个连接器完整目录（含页面与 API 详情） */
    public Map<String, Object> catalog(String connectorId) {
        PageCatalog c = load(connectorId);
        return c == null ? null : view(c, true);
    }

    /** 连接器的页面列表（不含 API 详情，供下拉） */
    public List<Map<String, Object>> pages(String connectorId) {
        PageCatalog c = load(connectorId);
        List<Map<String, Object>> out = new ArrayList<>();
        if (c == null) return out;
        for (PageCatalog.Page p : c.pages) {
            if (p == null || !isPageUrl(p.url)) continue; // JS/资源不作为页面
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.id);
            m.put("url", p.url);
            m.put("path", p.path);
            m.put("name", p.name == null || p.name.isEmpty() ? p.path : p.name);
            m.put("taskId", p.taskId);
            m.put("source", p.source == null ? "PAGE" : p.source);
            m.put("analyzedAt", p.analyzedAt);
            m.put("apiCount", p.apiCount);
            m.put("paramCount", p.paramCount);
            out.add(m);
        }
        out.sort(Comparator.comparingLong((Map<String, Object> m) -> num(m.get("analyzedAt"))).reversed());
        return out;
    }

    /** 单页面完整详情（含 API 列表） */
    public Map<String, Object> page(String connectorId, String pageId) {
        PageCatalog c = load(connectorId);
        if (c == null) return null;
        for (PageCatalog.Page p : c.pages) {
            if (p == null || !isPageUrl(p.url)) continue; // JS/资源不作为页面
            if (pageId.equals(p.id)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", p.id);
                m.put("url", p.url);
                m.put("path", p.path);
                m.put("name", p.name == null || p.name.isEmpty() ? p.path : p.name);
                m.put("taskId", p.taskId);
                m.put("source", p.source == null ? "PAGE" : p.source);
                m.put("analyzedAt", p.analyzedAt);
                m.put("apiCount", p.apiCount);
                m.put("paramCount", p.paramCount);
                m.put("groups", p.groups);
                m.put("apis", p.apis);
                return m;
            }
        }
        return null;
    }

    /** 目录树：连接器 → 页面 → 分组 → API */
    public List<PageCatalog.TreeNode> tree(String connectorId) {
        PageCatalog c = load(connectorId);
        List<PageCatalog.TreeNode> roots = new ArrayList<>();
        if (c == null) return roots;
        for (PageCatalog.Page p : c.pages) {
            if (p == null || !isPageUrl(p.url)) continue; // JS/资源不作为页面
            PageCatalog.TreeNode pn = new PageCatalog.TreeNode();
            pn.id = p.id;
            pn.type = "page";
            pn.name = p.name == null || p.name.isEmpty() ? p.path : p.name;
            pn.path = p.path;
            pn.count = p.apiCount;
            Map<String, PageCatalog.TreeNode> groups = new LinkedHashMap<>();
            for (PageApi a : p.apis) {
                String gname = (a.kind == null ? "API" : a.kind) + " · " + (a.group == null ? "其他" : a.group);
                PageCatalog.TreeNode gn = groups.get(gname);
                if (gn == null) {
                    gn = new PageCatalog.TreeNode();
                    gn.id = stableId("group", p.id + "|" + gname);
                    gn.type = "group";
                    gn.name = gname;
                    gn.path = gname;
                    groups.put(gname, gn);
                    pn.children.add(gn);
                }
                PageCatalog.TreeNode an = new PageCatalog.TreeNode();
                an.id = a.id;
                an.type = "api";
                an.name = (a.method == null ? "GET" : a.method) + " " + shortUrl(a.url);
                an.path = a.url == null ? "" : a.url;
                an.method = a.method == null ? "GET" : a.method;
                gn.children.add(an);
                gn.count++;
            }
            roots.add(pn);
        }
        roots.sort(Comparator.comparingLong((PageCatalog.TreeNode n) -> {
            for (PageCatalog.Page p : c.pages) if (p.id.equals(n.id)) return p.analyzedAt;
            return 0L;
        }).reversed());
        return roots;
    }

    /** 统计（供 config 接口） */
    public Map<String, Object> summary() {
        int connectors = 0, pages = 0, apis = 0;
        for (Map<String, Object> row : JsonTableStore.rows(TABLE)) {
            connectors++;
            PageCatalog c = decode(str(row.get("catalog")));
            if (c == null) continue;
            pages += c.pages.size();
            for (PageCatalog.Page p : c.pages) apis += p.apis.size();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("connectors", connectors);
        m.put("pages", pages);
        m.put("apis", apis);
        m.put("storageTable", "resources/database/" + TABLE + ".json");
        return m;
    }

    // ==================== 内部 ====================

    private PageCatalog load(String connectorId) {
        if (connectorId == null) return null;
        for (Map<String, Object> row : JsonTableStore.rows(TABLE)) {
            if (connectorId.equals(str(row.get("connectorId")))) return decode(str(row.get("catalog")));
        }
        return null;
    }

    private void persist(PageCatalog c) {
        int apiCount = 0;
        for (PageCatalog.Page p : c.pages) apiCount += p.apis.size();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("connectorId", c.connectorId);
        row.put("connectorName", c.connectorName);
        row.put("pageCount", c.pages.size());
        row.put("apiCount", apiCount);
        row.put("updatedAt", c.updatedAt);
        try { row.put("catalog", MAPPER.writeValueAsString(c)); }
        catch (Exception e) { throw new IllegalStateException("序列化页面目录失败: " + e.getMessage(), e); }
        JsonTableStore.upsert(TABLE, "connectorId", row);
    }

    private static PageCatalog decode(String json) {
        if (json == null || json.isEmpty()) return null;
        try { return MAPPER.readValue(json, PageCatalog.class); }
        catch (Exception e) { log.warn("读取页面目录失败: " + e.getMessage()); return null; }
    }

    private String connectorName(String id) {
        if (ANONYMOUS_ID.equals(id)) return "未选连接器（公共目录）";
        try {
            WebConnector c = connectorService == null ? null : connectorService.get(id);
            return c == null ? id : (c.name == null || c.name.isEmpty() ? c.id : c.name);
        } catch (Exception e) { return id; }
    }

    private static PageApi copyApi(PageApi a) {
        try {
            return MAPPER.readValue(MAPPER.writeValueAsString(a), PageApi.class);
        } catch (Exception e) {
            PageApi copy = new PageApi(a.url, a.method);
            copy.kind = a.kind;
            copy.group = a.group;
            copy.params = a.params;
            copy.headers = a.headers;
            return copy;
        }
    }

    private static Map<String, Object> view(PageCatalog c, boolean withApis) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("connectorId", c.connectorId);
        m.put("connectorName", c.connectorName);
        m.put("updatedAt", c.updatedAt);
        List<Map<String, Object>> pages = new ArrayList<>();
        for (PageCatalog.Page p : c.pages) {
            if (p == null || !isPageUrl(p.url)) continue; // JS/资源不作为页面
            Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("id", p.id);
            pm.put("url", p.url);
            pm.put("path", p.path);
            pm.put("name", p.name);
            pm.put("taskId", p.taskId);
            pm.put("source", p.source == null ? "PAGE" : p.source);
            pm.put("analyzedAt", p.analyzedAt);
            pm.put("apiCount", p.apiCount);
            pm.put("paramCount", p.paramCount);
            pm.put("groups", p.groups);
            if (withApis) pm.put("apis", p.apis);
            pages.add(pm);
        }
        m.put("pages", pages);
        return m;
    }

    /** 稳定唯一 id（基于 UUID.nameUUIDFromBytes，同输入跨进程一致） */
    public static String stableId(String prefix, String raw) {
        String key = raw == null ? "" : raw;
        String hex = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
        return prefix + "_" + hex.substring(0, 12);
    }

    /** 页面 id 的规范键：去 fragment、去末尾斜杠、小写 host */
    private static String pageKey(String url) {
        String s = url == null ? "" : url.trim();
        int hash = s.indexOf('#');
        if (hash >= 0) s = s.substring(0, hash);
        while (s.endsWith("/") && s.length() > 1) s = s.substring(0, s.length() - 1);
        return normalizeUrl(s);
    }

    private static String normalizeUrl(String url) {
        if (url == null) return "";
        String s = url.trim();
        int hash = s.indexOf('#');
        if (hash >= 0) s = s.substring(0, hash);
        try {
            java.net.URI u = java.net.URI.create(s);
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            String path = u.getPath() == null ? "" : u.getPath();
            String query = u.getQuery() == null ? "" : u.getQuery();
            if (host.isEmpty()) return s.toLowerCase(Locale.ROOT);
            return scheme + "://" + host + (u.getPort() > 0 ? ":" + u.getPort() : "") + path
                    + (query.isEmpty() ? "" : "?" + query);
        } catch (Exception e) {
            return s.toLowerCase(Locale.ROOT);
        }
    }

    private static String pathOf(String url) {
        if (url == null || url.isEmpty()) return "";
        try {
            java.net.URI u = java.net.URI.create(url);
            String p = u.getPath() == null ? "" : u.getPath();
            return p + (u.getQuery() == null || u.getQuery().isEmpty() ? "" : "?" + u.getQuery());
        } catch (Exception e) {
            return url;
        }
    }

    private static String shortUrl(String url) {
        if (url == null) return "";
        String p = pathOf(url);
        return p == null || p.isEmpty() ? url : p;
    }

    private static String str(Object v) { return v == null ? "" : String.valueOf(v); }

    private static long num(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        try { return Long.parseLong(String.valueOf(v)); } catch (Exception e) { return 0L; }
    }
}
