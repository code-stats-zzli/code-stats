package com.omni.business.assistance.pageanalysis.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.pageanalysis.model.PageAnalysisResult;
import com.omni.business.assistance.pageanalysis.model.PageApi;
import com.omni.business.assistance.pageanalysis.model.PageCatalog;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.business.assistance.transfer.service.WebConnectorService;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.resource.JsonTableStore;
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
        if (connectorId == null || connectorId.trim().isEmpty()) return "";
        String cid = connectorId.trim();
        PageCatalog catalog = load(cid);
        if (catalog == null) {
            catalog = new PageCatalog();
            catalog.connectorId = cid;
        }
        catalog.connectorName = connectorName(cid);
        catalog.updatedAt = System.currentTimeMillis();

        String pageId = stableId("page", pageKey(startUrl));
        PageCatalog.Page page = null;
        for (PageCatalog.Page p : catalog.pages) {
            if (pageId.equals(p.id)) { page = p; break; }
        }
        if (page == null) {
            page = new PageCatalog.Page();
            page.id = pageId;
            catalog.pages.add(page);
        }
        page.url = startUrl == null ? "" : startUrl;
        page.path = pathOf(startUrl);
        page.name = (name == null || name.trim().isEmpty()) ? page.path : name.trim();
        page.taskId = taskId == null ? "" : taskId;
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
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.id);
            m.put("url", p.url);
            m.put("path", p.path);
            m.put("name", p.name == null || p.name.isEmpty() ? p.path : p.name);
            m.put("taskId", p.taskId);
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
            if (pageId.equals(p.id)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", p.id);
                m.put("url", p.url);
                m.put("path", p.path);
                m.put("name", p.name == null || p.name.isEmpty() ? p.path : p.name);
                m.put("taskId", p.taskId);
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
            Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("id", p.id);
            pm.put("url", p.url);
            pm.put("path", p.path);
            pm.put("name", p.name);
            pm.put("taskId", p.taskId);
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
