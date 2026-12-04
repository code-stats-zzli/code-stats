package com.omni.business.assistance.webanalysis.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.mucp.service.MucpConnectorService;
import com.omni.business.assistance.pageanalysis.service.PageCatalogService;
import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.business.assistance.transfer.service.WebConnectorService;
import com.omni.framework.crawler.CrawlEngine;
import com.omni.framework.crawler.CrawlOptions;
import com.omni.framework.crawler.CrawlResult;
import com.omni.framework.crawler.DiscoveredUrl;
import com.omni.framework.crawler.LoginHelper;
import com.omni.framework.crawler.LoginSpec;
import com.omni.framework.crawler.SessionState;
import com.omni.framework.resource.JsonTableStore;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 网站分析服务：调度通用爬虫、聚合分类分组结果、持久化历史任务。
 *
 * <p>结果落盘到统一资源表 {@code resources/database/web_analysis_task.json}。</p>
 */
@Service
public class WebAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(WebAnalysisService.class);
    private static final String TABLE = "web_analysis_task";
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final Map<String, Task> tasks = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final AtomicInteger running = new AtomicInteger();

    @Autowired
    private WebConnectorService connectorService;

    @Autowired
    private PageCatalogService pageCatalogService;

    /** 网站分析的连接会话统一由 MUCP 构建：探测 → 建连 → 会话资料交给爬虫。 */
    @Autowired
    private MucpConnectorService mucpConnectorService;

    // ==================== 任务模型 ====================

    public static class Task {
        public final String id;
        public final CrawlOptions options;
        public volatile String state = "PENDING";
        public volatile String currentUrl = "";
        public volatile int fetched;
        public volatile int failed;
        public volatile int discovered;
        public volatile int apiCount;
        public volatile int paramCount;
        public volatile long startedAt = System.currentTimeMillis();
        public volatile long finishedAt;
        public volatile String error = "";
        public volatile String loginMessage = "";
        /** MUCP 托管的 Web 会话：抓页面结束后回收，避免会话泄漏。 */
        public volatile String mucpSessionId = "";
        public volatile String mucpProbe = "";
        public volatile CrawlResult result;
        public volatile CrawlEngine engine;
        /** 增量落盘节流：上次写盘时间戳与当时已抓取数 */
        public volatile long lastPersistAt;
        public volatile int lastPersistFetched = -1;
        public final List<String> logs = Collections.synchronizedList(new ArrayList<>());

        Task(String id, CrawlOptions options) {
            this.id = id;
            this.options = options;
        }

        void log(String msg) {
            if (msg == null) return;
            synchronized (logs) {
                logs.add(msg);
                if (logs.size() > 200) logs.remove(0);
            }
        }
    }

    // ==================== 启动 / 停止 ====================

    public String start(CrawlOptions options) {
        if (options == null) throw new IllegalArgumentException("参数为空");
        String startUrl = options.resolvedStartUrl();
        // 未填首页地址时，从连接器回填（资产发现保存的 homeUrl，或既有 address 推出的 baseUrl）
        if (startUrl.isEmpty() && options.connectorId != null && !options.connectorId.trim().isEmpty()) {
            WebConnector connector = connectorService.get(options.connectorId.trim());
            if (connector != null) {
                startUrl = connector.homeUrl != null && !connector.homeUrl.trim().isEmpty()
                        ? connector.homeUrl.trim() : connector.baseUrl();
            }
        }
        if (startUrl.isEmpty()) throw new IllegalArgumentException("请填写起始网页地址");
        options.startUrl = startUrl;

        int maxRunning = intProp("webanalysis.maxRunningTasks", 3);
        if (running.get() >= maxRunning) {
            throw new IllegalStateException("当前已有 " + running.get() + " 个分析任务在运行，请等待完成或先停止");
        }
        applyDefaults(options);

        String taskId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        Task task = new Task(taskId, options);
        task.state = "RUNNING";
        task.log("任务创建：" + startUrl);
        tasks.put(taskId, task);
        trimMemory();

        running.incrementAndGet();
        executor.submit(() -> {
            try {
                SessionState session = prepareSession(task);
                task.loginMessage = session.message;
                task.log(session.message);
                CrawlEngine engine = new CrawlEngine(options, session, new CrawlEngine.Listener() {
                    @Override
                    public void onProgress(int fetched, int queued, int discovered, String currentUrl) {
                        task.fetched = fetched;
                        task.discovered = discovered;
                        task.currentUrl = currentUrl;
                        // 边抓边存：节流落盘，让进程重启/崩溃后仍能恢复已发现的页面与接口
                        persistIncremental(task);
                    }

                    @Override
                    public void onDiscovered(DiscoveredUrl url) {
                        if (url != null) {
                            task.discovered = Math.max(task.discovered, task.result == null ? 0 : 0);
                        }
                    }

                    @Override
                    public void onLog(String message) {
                        task.log(message);
                    }
                });
                task.engine = engine;
                CrawlResult result = engine.crawl();
                task.result = result;
                task.fetched = result.crawledPages;
                task.failed = result.failedCount;
                task.discovered = result.urls == null ? 0 : result.urls.size();
                countStats(task);
                if (result.error != null && !result.error.isEmpty()) {
                    task.state = "ERROR";
                    task.error = result.error;
                } else if (result.stopped) {
                    task.state = "STOPPED";
                } else {
                    task.state = "COMPLETED";
                }
                task.finishedAt = System.currentTimeMillis();
                task.log("任务" + ("COMPLETED".equals(task.state) ? "完成" : task.state)
                        + "：页面 " + task.fetched + "，地址 " + task.discovered + "，接口 " + task.apiCount);
                persist(task);
                // 网站分析完成后自动保存页面及其关联的 API 到页面目录（供下载管理使用）
                // 失败/停止任务不完整，不覆盖目录里已完成的完整结果
                if ("COMPLETED".equals(task.state)) syncCatalog(task, result);
            } catch (Exception e) {
                log.error("网站分析任务失败: " + taskId, e);
                task.state = "ERROR";
                task.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                task.finishedAt = System.currentTimeMillis();
                task.log("任务失败：" + task.error);
                persist(task);
            } finally {
                // MUCP 会话交给本任务使用，任务结束（含失败/停止）统一回收
                closeMucpSession(task);
                running.decrementAndGet();
            }
        });
        return taskId;
    }

    /** 回收 MUCP 会话：幂等，失败只记日志不影响任务状态。 */
    private void closeMucpSession(Task task) {
        if (task == null || isBlank(task.mucpSessionId)) return;
        try {
            mucpConnectorService.close(task.mucpSessionId);
            task.log("已关闭 MUCP 会话");
        } catch (Exception e) {
            log.warn("关闭 MUCP 会话失败: " + task.id + " -> " + e.getMessage());
        } finally {
            task.mucpSessionId = "";
        }
    }

    public boolean stop(String taskId) {
        Task task = tasks.get(taskId);
        if (task == null) return false;
        if (task.engine != null) task.engine.stop();
        task.log("收到停止指令，正在结束当前请求…");
        if ("PENDING".equals(task.state) || "RUNNING".equals(task.state)) task.state = "STOPPING";
        return true;
    }

    // ==================== 查询 ====================

    public Map<String, Object> status(String taskId) {
        Task task = tasks.get(taskId);
        if (task == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("taskId", task.id);
        m.put("state", task.state);
        m.put("startUrl", task.options.startUrl);
        m.put("name", task.options.name);
        m.put("useBrowser", task.options.useBrowser);
        m.put("fetched", task.fetched);
        m.put("failed", task.failed);
        m.put("discovered", task.discovered);
        m.put("apiCount", task.apiCount);
        m.put("paramCount", task.paramCount);
        m.put("currentUrl", task.currentUrl);
        m.put("startedAt", task.startedAt);
        m.put("finishedAt", task.finishedAt);
        m.put("elapsedMs", (task.finishedAt > 0 ? task.finishedAt : System.currentTimeMillis()) - task.startedAt);
        m.put("loginMessage", task.loginMessage);
        m.put("mucpProbe", task.mucpProbe);
        m.put("mucpSession", task.mucpSessionId == null || task.mucpSessionId.isEmpty()
                ? "closed" : task.mucpSessionId);
        m.put("error", task.error);
        m.put("running", "RUNNING".equals(task.state) || "STOPPING".equals(task.state));
        synchronized (task.logs) {
            List<String> tail = new ArrayList<>(task.logs);
            m.put("logs", tail.size() > 60 ? tail.subList(tail.size() - 60, tail.size()) : tail);
        }
        return m;
    }

    /** 结果视图：摘要 + 分类分组 + 明细（运行中也能返回实时快照） */
    public Map<String, Object> result(String taskId) {
        Task task = tasks.get(taskId);
        if (task != null) {
            CrawlResult r = task.result;
            if (r == null) {
                r = new CrawlResult();
                r.startUrl = task.options.startUrl;
                r.finalUrl = task.options.startUrl;
                r.startedAt = task.startedAt;
                r.finishedAt = System.currentTimeMillis();
                r.crawledPages = task.fetched;
                r.failedCount = task.failed;
                r.usedBrowser = task.options.useBrowser;
                r.urls = task.engine == null ? new ArrayList<>() : task.engine.snapshot();
            }
            return buildResultView(task.id, task.options, r, task.state, task.loginMessage);
        }

        Map<String, Object> row = findRow(taskId);
        if (row == null) return null;
        try {
            String json = str(row.get("result"));
            CrawlResult result = json == null || json.isEmpty() ? null : MAPPER.readValue(json, CrawlResult.class);
            if (result == null) result = new CrawlResult();
            CrawlOptions options = new CrawlOptions();
            options.startUrl = str(row.get("startUrl"));
            options.name = str(row.get("name"));
            options.connectorId = str(row.get("connectorId"));
            return buildResultView(taskId, options, result, str(row.get("state")), str(row.get("loginMessage")));
        } catch (Exception e) {
            log.warn("读取历史分析结果失败: " + taskId, e);
            return null;
        }
    }

    private Map<String, Object> buildResultView(String taskId, CrawlOptions options, CrawlResult result,
                                                String state, String loginMessage) {
        List<DiscoveredUrl> items = result.urls == null ? new ArrayList<>() : result.urls;
        Map<String, Object> stats = new LinkedHashMap<>();
        int params = 0;
        int api = 0;
        int page = 0;
        for (DiscoveredUrl d : items) {
            params += d.params == null ? 0 : d.params.size();
            if ("API".equals(d.kind)) api++;
            if ("PAGE".equals(d.kind)) page++;
        }
        stats.put("urls", items.size());
        stats.put("pages", page);
        stats.put("apis", api);
        stats.put("params", params);
        stats.put("codes", result.counters == null ? new LinkedHashMap<>() : result.counters);
        stats.put("fetched", result.crawledPages);
        stats.put("failed", result.failedCount);
        stats.put("elapsedMs", Math.max(0, result.finishedAt - result.startedAt));
        stats.put("stopped", result.stopped);
        stats.put("usedBrowser", result.usedBrowser);

        List<Map<String, Object>> groups = buildGroups(items);

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("taskId", taskId);
        view.put("state", state == null ? "COMPLETED" : state);
        view.put("startUrl", options == null ? result.startUrl : options.startUrl);
        view.put("name", options == null ? "" : options.name);
        view.put("connectorId", options == null ? "" : options.connectorId);
        view.put("loginMessage", loginMessage == null ? result.loginMessage : loginMessage);
        view.put("authUsed", result.authUsed);
        view.put("connectorName", result.connectorName);
        view.put("credentialHint", result.credentialHint);
        view.put("error", result.error);
        view.put("startedAt", result.startedAt);
        view.put("finishedAt", result.finishedAt);
        view.put("summary", stats);
        view.put("groups", groups);
        view.put("items", items);
        view.put("logs", result.logs == null ? new ArrayList<>() : result.logs);
        return view;
    }

    private List<Map<String, Object>> buildGroups(List<DiscoveredUrl> items) {
        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (DiscoveredUrl d : items) {
            String category = d.category == null ? "其他" : d.category;
            String group = d.group == null ? "未分组" : d.group;
            String key = category + "||" + group;
            Map<String, Object> g = grouped.computeIfAbsent(key, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("category", category);
                m.put("group", group);
                m.put("kind", d.kind);
                m.put("total", 0);
                m.put("apiCount", 0);
                m.put("pageCount", 0);
                m.put("paramCount", 0);
                m.put("samples", new ArrayList<String>());
                return m;
            });
            g.put("total", (Integer) g.get("total") + 1);
            if ("API".equals(d.kind)) g.put("apiCount", (Integer) g.get("apiCount") + 1);
            if ("PAGE".equals(d.kind)) g.put("pageCount", (Integer) g.get("pageCount") + 1);
            g.put("paramCount", (Integer) g.get("paramCount") + (d.params == null ? 0 : d.params.size()));
            @SuppressWarnings("unchecked")
            List<String> samples = (List<String>) g.get("samples");
            if (samples.size() < 3 && d.url != null) samples.add(d.url);
        }
        List<Map<String, Object>> list = new ArrayList<>(grouped.values());
        list.sort(Comparator
                .comparingInt((Map<String, Object> g) -> categoryOrder(String.valueOf(g.get("category"))))
                .thenComparing(g -> -1 * (Integer) g.get("total"))
                .thenComparing(g -> String.valueOf(g.get("group"))));
        return list;
    }

    private static int categoryOrder(String category) {
        return switch (category) {
            case "页面" -> 1;
            case "接口" -> 2;
            case "表单" -> 3;
            case "实时通信" -> 4;
            case "脚本" -> 5;
            case "样式" -> 6;
            case "静态资源" -> 7;
            case "文件下载" -> 8;
            case "外部链接" -> 9;
            default -> 20;
        };
    }

    // ==================== 历史任务 ====================

    public List<Map<String, Object>> listTasks() {
        Map<String, Map<String, Object>> merged = new LinkedHashMap<>();
        for (Map<String, Object> row : JsonTableStore.rows(TABLE)) {
            String id = str(row.get("id"));
            if (id == null) continue;
            merged.put(id, row);
        }
        for (Task t : tasks.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", t.id);
            row.put("name", t.options.name);
            row.put("startUrl", t.options.startUrl);
            row.put("state", "STOPPING".equals(t.state) ? "RUNNING" : t.state);
            row.put("connectorId", t.options.connectorId);
            row.put("useBrowser", t.options.useBrowser);
            row.put("createdAt", t.startedAt);
            row.put("finishedAt", t.finishedAt);
            row.put("urlCount", t.discovered);
            row.put("apiCount", t.apiCount);
            row.put("paramCount", t.paramCount);
            row.put("fetched", t.fetched);
            merged.put(t.id, row);
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : merged.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", str(row.get("id")));
            item.put("name", str(row.get("name")));
            item.put("startUrl", str(row.get("startUrl")));
            item.put("state", str(row.get("state")));
            item.put("connectorId", str(row.get("connectorId")));
            item.put("useBrowser", Boolean.TRUE.equals(row.get("useBrowser")) || "true".equals(String.valueOf(row.get("useBrowser"))));
            item.put("createdAt", num(row.get("createdAt")));
            item.put("finishedAt", num(row.get("finishedAt")));
            item.put("urlCount", num(row.get("urlCount")));
            item.put("apiCount", num(row.get("apiCount")));
            item.put("paramCount", num(row.get("paramCount")));
            item.put("fetched", num(row.get("fetched")));
            list.add(item);
        }
        list.sort((a, b) -> Long.compare(num(b.get("createdAt")), num(a.get("createdAt"))));
        return list;
    }

    public boolean delete(String taskId) {
        Task t = tasks.remove(taskId);
        if (t != null && t.engine != null) t.engine.stop();
        return JsonTableStore.delete(TABLE, "id", taskId);
    }

    // ==================== 导出 ====================

    public String export(String taskId, String format) {
        Map<String, Object> view = result(taskId);
        if (view == null) return null;
        String fmt = format == null ? "json" : format.toLowerCase(Locale.ROOT);
        if (fmt.equals("csv")) return toCsv(view);
        if (fmt.equals("md") || fmt.equals("markdown")) return toMarkdown(view);
        return com.omni.framework.util.JsonUtil.toJson(view);
    }

    @SuppressWarnings("unchecked")
    private String toCsv(Map<String, Object> view) {
        StringBuilder sb = new StringBuilder();
        sb.append("分类,分组,类型,方法,URL,参数,来源,状态码\n");
        List<DiscoveredUrl> items = (List<DiscoveredUrl>) view.get("items");
        if (items != null) {
            for (DiscoveredUrl d : items) {
                sb.append(csv(d.category)).append(',')
                        .append(csv(d.group)).append(',')
                        .append(csv(d.kind)).append(',')
                        .append(csv(d.method)).append(',')
                        .append(csv(d.url)).append(',')
                        .append(csv(paramSummary(d))).append(',')
                        .append(csv(d.source)).append(',')
                        .append(d.status).append('\n');
            }
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private String toMarkdown(Map<String, Object> view) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 网站分析报告\n\n");
        sb.append("- 起始地址：").append(view.get("startUrl")).append('\n');
        Map<String, Object> summary = (Map<String, Object>) view.get("summary");
        if (summary != null) {
            sb.append("- 地址总数：").append(summary.get("urls"))
                    .append("，页面：").append(summary.get("pages"))
                    .append("，接口：").append(summary.get("apis"))
                    .append("，参数：").append(summary.get("params")).append('\n');
        }
        if (view.get("loginMessage") != null && !String.valueOf(view.get("loginMessage")).isEmpty()) {
            sb.append("- 会话：").append(view.get("loginMessage")).append('\n');
        }
        if (view.get("credentialHint") != null && !String.valueOf(view.get("credentialHint")).isEmpty()) {
            sb.append("- 成功访问方式：").append(view.get("credentialHint")).append('\n');
        }
        sb.append('\n');
        List<DiscoveredUrl> items = (List<DiscoveredUrl>) view.get("items");
        if (items == null) return sb.toString();
        String currentGroup = null;
        for (DiscoveredUrl d : items) {
            String group = d.group == null ? "未分组" : d.group;
            if (!group.equals(currentGroup)) {
                currentGroup = group;
                sb.append("\n## ").append(group).append("\n\n");
                sb.append("| 方法 | URL | 参数 | 来源 |\n|---|---|---|---|\n");
            }
            sb.append("| ").append(d.method).append(" | ").append(escapeMd(d.url)).append(" | ")
                    .append(escapeMd(paramSummary(d))).append(" | ").append(d.source).append(" |\n");
        }
        return sb.toString();
    }

    private static String escapeMd(String s) {
        return s == null ? "" : s.replace("|", "\\|");
    }

    private static String paramSummary(DiscoveredUrl d) {
        if (d.params == null || d.params.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.params.size() && i < 12; i++) {
            if (i > 0) sb.append(" & ");
            sb.append(d.params.get(i).name);
        }
        if (d.params.size() > 12) sb.append(" …");
        return sb.toString();
    }

    private static String csv(String s) {
        if (s == null) return "";
        String v = s.replace("\"", "\"\"");
        return v.contains(",") || v.contains("\"") || v.contains("\n") ? "\"" + v + "\"" : v;
    }

    // ==================== 页面 API 目录（自动保存） ====================

    /** 任务完成后自动把页面与每页 API 写入页面目录（供下载管理使用） */
    private void syncCatalog(Task task, CrawlResult result) {
        if (pageCatalogService == null || result == null) return;
        try {
            int pages = pageCatalogService.upsertSite(task.options.connectorId, task.id,
                    task.options.startUrl, task.options.name, result.urls);
            task.log("已保存页面 API 目录：页面 " + pages + "，接口 " + task.apiCount);
        } catch (Exception e) {
            log.warn("网站分析保存页面 API 目录失败: " + task.id + " -> " + e.getMessage());
            task.log("保存页面 API 目录失败：" + e.getMessage());
        }
    }

    // ==================== 持久化 ====================

    /**
     * 边抓边存：在抓取过程中节流落盘，避免任务中途崩溃/进程重启导致已发现数据全部丢失。
     * 节流条件：距上次落盘 ≥2 秒且新增 ≥3 个页面（后者防止每页都整表重写）。
     * 落盘时用 engine.snapshot() 构造实时 result 快照；任务结束后再由 persist() 写完整结果覆盖。
     */
    private void persistIncremental(Task task) {
        if (task.engine == null) return;
        long now = System.currentTimeMillis();
        int fetched = task.fetched;
        if (task.lastPersistFetched >= 0
                && fetched - task.lastPersistFetched < 3
                && now - task.lastPersistAt < 5000) {
            return;
        }
        if (task.lastPersistFetched >= 0 && now - task.lastPersistAt < 2000) return;
        task.lastPersistAt = now;
        task.lastPersistFetched = fetched;
        try {
            CrawlResult snap = new CrawlResult();
            snap.startUrl = task.options.startUrl;
            snap.finalUrl = task.options.startUrl;
            snap.startedAt = task.startedAt;
            snap.crawledPages = fetched;
            snap.requestCount = fetched;
            snap.failedCount = task.failed;
            snap.usedBrowser = task.options.useBrowser;
            snap.urls = task.engine.snapshot();
            snap.stopped = false;

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", task.id);
            row.put("name", task.options.name == null || task.options.name.isEmpty()
                    ? task.options.startUrl : task.options.name);
            row.put("startUrl", task.options.startUrl);
            row.put("state", "RUNNING");
            row.put("connectorId", task.options.connectorId);
            row.put("useBrowser", task.options.useBrowser);
            row.put("createdAt", task.startedAt);
            row.put("finishedAt", 0);
            row.put("fetched", fetched);
            row.put("failed", task.failed);
            row.put("urlCount", task.discovered);
            row.put("apiCount", task.apiCount);
            row.put("paramCount", task.paramCount);
            row.put("loginMessage", task.loginMessage);
            row.put("options", MAPPER.writeValueAsString(task.options));
            row.put("result", MAPPER.writeValueAsString(snap));
            JsonTableStore.upsert(TABLE, "id", row);
            log.debug("网站分析增量落盘: " + task.id + " fetched=" + fetched + " urls=" + snap.urls.size());
        } catch (Exception e) {
            log.warn("网站分析增量落盘失败: " + task.id + " -> " + e.getMessage());
        }
    }

    private void persist(Task task) {
        try {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", task.id);
            row.put("name", task.options.name == null || task.options.name.isEmpty()
                    ? task.options.startUrl : task.options.name);
            row.put("startUrl", task.options.startUrl);
            row.put("state", task.state);
            row.put("connectorId", task.options.connectorId);
            row.put("useBrowser", task.options.useBrowser);
            row.put("createdAt", task.startedAt);
            row.put("finishedAt", task.finishedAt);
            row.put("fetched", task.fetched);
            row.put("failed", task.failed);
            row.put("urlCount", task.discovered);
            row.put("apiCount", task.apiCount);
            row.put("paramCount", task.paramCount);
            row.put("loginMessage", task.loginMessage);
            row.put("options", MAPPER.writeValueAsString(task.options));
            if (task.result != null) {
                row.put("result", MAPPER.writeValueAsString(task.result));
            }
            JsonTableStore.upsert(TABLE, "id", row);
        } catch (Exception e) {
            log.warn("保存网站分析任务失败: " + task.id + " -> " + e.getMessage());
        }
    }

    private Map<String, Object> findRow(String taskId) {
        if (taskId == null) return null;
        for (Map<String, Object> row : JsonTableStore.rows(TABLE)) {
            if (taskId.equals(str(row.get("id")))) return row;
        }
        return null;
    }

    private void countStats(Task task) {
        int api = 0;
        int params = 0;
        if (task.result != null && task.result.urls != null) {
            for (DiscoveredUrl d : task.result.urls) {
                if ("API".equals(d.kind)) api++;
                params += d.params == null ? 0 : d.params.size();
            }
        }
        task.apiCount = api;
        task.paramCount = params;
    }

    /** 只保留最近 30 个内存任务，历史结果从表里按需加载 */
    private void trimMemory() {
        if (tasks.size() <= 30) return;
        List<Task> finished = new ArrayList<>();
        for (Task t : tasks.values()) {
            if (!"RUNNING".equals(t.state) && !"STOPPING".equals(t.state) && !"PENDING".equals(t.state)) {
                finished.add(t);
            }
        }
        finished.sort(Comparator.comparingLong((Task t) -> t.startedAt));
        int remove = tasks.size() - 30;
        for (int i = 0; i < finished.size() && i < remove; i++) tasks.remove(finished.get(i).id);
    }

    // ==================== 会话准备 ====================

    /** 按 options.connectorId 解析 Web 连接器；MUCP 与旧逻辑共用一次解析。 */
    private WebConnector resolveConnector(CrawlOptions o) {
        if (o.connectorId == null || o.connectorId.trim().isEmpty()) return null;
        return connectorService.get(o.connectorId.trim());
    }

    /**
     * 用 MUCP 构建 Web 会话：探测端点 → 建连认证 → 导出会话资料给爬虫。
     *
     * <p>失败时返回 {@code null} 让调用方回退旧登录逻辑；任何已创建的 MUCP 会话
     * 都在失败路径上立即关闭，不留半开会话。</p>
     */
    private SessionState prepareMucpSession(Task task, WebConnector connector) {
        String sessionId = null;
        try {
            com.omni.framework.mucp.spec.EndpointSpec spec = mucpConnectorService.webEndpoint(connector);

            Map<String, Object> probe = mucpConnectorService.probe(spec);
            task.mucpProbe = String.valueOf(probe.get("connector")) + "/" + String.valueOf(probe.get("system"))
                    + " confidence=" + probe.get("confidence");
            task.log("MUCP 探测：" + task.mucpProbe);

            Map<String, Object> session = mucpConnectorService.connect(spec);
            sessionId = str(session.get("sessionId"));
            if (isBlank(sessionId)) {
                task.log("MUCP 未返回 sessionId，回退原有登录方式");
                return null;
            }
            task.mucpSessionId = sessionId;
            task.log("MUCP 会话已建立：" + sessionId);

            Map<String, Object> auth = mucpConnectorService.webSession(sessionId);
            SessionState state = new SessionState();
            state.connectorName = connector.name == null || connector.name.isEmpty()
                    ? connector.id : connector.name;
            state.authMode = str(auth.get("scheme"));
            state.message = "MUCP 会话：" + (Boolean.TRUE.equals(auth.get("authenticated"))
                    ? "已认证（" + state.authMode + "）" : "匿名");

            // Cookie 直接进爬虫会话容器，跨页面请求复用
            Object cookiesRaw = auth.get("cookies");
            if (cookiesRaw instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) cookiesRaw).entrySet()) {
                    if (e.getKey() != null) {
                        state.cookies.put(String.valueOf(e.getKey()),
                                e.getValue() == null ? "" : String.valueOf(e.getValue()));
                    }
                }
            }
            // Bearer / API Key 进 token，爬虫按 tokenPlacement 注入头
            Object value = auth.get("value");
            if (value != null && !String.valueOf(value).trim().isEmpty()) {
                String scheme = str(auth.get("scheme"));
                if (!"form-cookie".equals(scheme) && !"cookie".equals(scheme)) {
                    state.token = String.valueOf(value);
                    state.tokenName = defaultStr(auth.get("header"), "Authorization");
                    state.tokenPlacement = "header";
                    state.tokenPrefix = "token-header".equals(scheme) ? "Bearer " : "";
                    if (isBlank(state.authMode)) state.authMode = scheme;
                }
            }
            state.loggedIn = Boolean.TRUE.equals(auth.get("authenticated"));
            state.credentialHint = credentialHint(state, task.options.headers);

            // 连接器的自定义请求头仍要带入真正的抓取请求
            task.options.headers = mergeHeaders(connector.headers, task.options.headers);
            task.log("MUCP 会话资料：" + state.credentialHint);
            return state;
        } catch (Exception e) {
            task.log("MUCP 会话建立失败，回退原有登录方式：" + brief(e));
            log.warn("网站分析 MUCP 会话失败: connector=" + connector.id + " -> " + e.getMessage());
            if (sessionId != null) {
                mucpConnectorService.close(sessionId);
            }
            task.mucpSessionId = "";
            return null;
        }
    }

    private static String brief(Exception e) {
        String msg = e.getMessage();
        return msg == null || msg.trim().isEmpty() ? e.getClass().getSimpleName() : msg;
    }

    private static String defaultStr(Object o, String def) {
        String s = str(o);
        return s == null || s.trim().isEmpty() ? def : s;
    }

    private SessionState prepareSession(Task task) {
        CrawlOptions o = task.options;
        WebConnector connector = null;

        // ===== MUCP 优先：网站分析的连接会话统一由 MUCP 构建 =====
        // 探测（只读）→ 建连（授权）→ 会话资料（Cookie/Token）交给爬虫数据面。
        // MUCP 不可用时回退原有登录逻辑，保证既有功能不受影响。
        connector = resolveConnector(o);
        if (connector != null) {
            SessionState mucpSession = prepareMucpSession(task, connector);
            if (mucpSession != null) return mucpSession;
        }

        if (o.connectorId != null && !o.connectorId.trim().isEmpty()) {
            connector = connectorService.get(o.connectorId.trim());
            if (connector == null) {
                task.log("未找到连接器 " + o.connectorId + "，按匿名会话抓取");
            } else {
                task.log("使用 Web 连接器：" + (connector.name == null ? connector.id : connector.name));
                // 连接器的自定义请求头必须带入真正的抓取请求，而不只是登录请求
                o.headers = mergeHeaders(connector.headers, o.headers);
            }
        }

        String username = o.username != null && !o.username.isEmpty() ? o.username
                : (connector == null ? "" : connector.loginUsername);
        String password = o.password != null && !o.password.isEmpty() ? o.password
                : (connector == null ? "" : connector.plainLoginPassword());
        String loginUrl = o.loginUrl != null && !o.loginUrl.trim().isEmpty() ? o.loginUrl
                : (connector == null ? "" : connector.loginUrl);
        boolean needLogin = o.loginFirst || (o.loginUrl != null && !o.loginUrl.trim().isEmpty())
                || (connector != null && connector.loginUrl != null && !connector.loginUrl.trim().isEmpty()
                && !isBlank(username) && !isBlank(password));

        // 无连接器：仅当用户显式给了登录地址/账号时才登录
        if (connector == null) {
            if (!needLogin || isBlank(loginUrl) || isBlank(username) || isBlank(password)) {
                SessionState empty = new SessionState();
                empty.message = "未使用连接器，按匿名会话抓取";
                return empty;
            }
            LoginSpec spec = new LoginSpec();
            spec.url = loginUrl;
            spec.username = username;
            spec.password = password;
            spec.type = "form".equalsIgnoreCase(o.loginType) ? "form" : "json";
            spec.tokenField = o.tokenField == null || o.tokenField.isEmpty() ? "token" : o.tokenField;
            spec.headers = new ArrayList<>(o.headers);
            spec.timeoutSeconds = o.timeoutSeconds;
            SessionState st = LoginHelper.login(spec);
            st.credentialHint = credentialHint(st, o.headers);
            return st;
        }

        // 有连接器：先把已保存的 token / Cookie / 请求头作为会话基础
        SessionState state = new SessionState();
        state.connectorName = connector.name == null || connector.name.isEmpty() ? connector.id : connector.name;
        state.token = connector.key == null ? "" : connector.key;
        state.tokenName = connector.keyName == null || connector.keyName.isEmpty() ? "Authorization" : connector.keyName;
        state.tokenPlacement = connector.keyPlacement == null || connector.keyPlacement.isEmpty()
                ? "header" : connector.keyPlacement;
        state.tokenPrefix = connector.keyPrefix == null ? "" : connector.keyPrefix;
        state.tokenField = connector.tokenField == null ? "" : connector.tokenField;
        state.authMode = connector.authMode == null ? "" : connector.authMode;
        state.cookies.putAll(connector.cookieMap());
        state.credentialHint = credentialHint(state, o.headers);

        if (needLogin && !isBlank(loginUrl) && !isBlank(username) && !isBlank(password)) {
            LoginSpec spec = new LoginSpec();
            spec.url = connector.fullUrl(loginUrl);
            spec.username = username;
            spec.password = password;
            String type = connector.loginType == null || connector.loginType.isEmpty()
                    || "auto".equalsIgnoreCase(connector.loginType) ? o.loginType : connector.loginType;
            spec.type = "form".equalsIgnoreCase(type) ? "form" : "json";
            spec.tokenField = connector.tokenField;
            spec.tokenName = state.tokenName;
            spec.tokenPlacement = state.tokenPlacement;
            spec.tokenPrefix = state.tokenPrefix;
            spec.presetToken = connector.key;
            spec.headers = new ArrayList<>(o.headers);
            spec.timeoutSeconds = o.timeoutSeconds;
            SessionState login = LoginHelper.login(spec);
            state.cookies.putAll(login.cookies);
            if (login.hasToken()) {
                state.token = login.token;
                state.tokenField = login.tokenField;
            }
            state.loggedIn = login.loggedIn;
            state.message = login.message;
            if (isBlank(state.authMode)) state.authMode = login.authMode;
            state.credentialHint = credentialHint(state, o.headers);
        } else {
            state.loggedIn = state.hasToken() || !state.cookies.isEmpty() || !o.headers.isEmpty();
            state.message = "使用连接器「" + state.connectorName + "」：" + state.credentialHint;
        }
        return state;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    /** 供界面展示：本次分析到底靠什么成功访问 */
    private static String credentialHint(SessionState state, List<CrawlOptions.Header> headers) {
        StringBuilder sb = new StringBuilder();
        String mode = state.authMode == null || state.authMode.trim().isEmpty()
                ? (state.hasToken() ? "token" : (state.cookies.isEmpty() ? "anonymous" : "cookie"))
                : state.authMode;
        sb.append("认证方式 ").append(mode);
        if (state.hasToken()) {
            sb.append("，").append(state.tokenPlacement).append("  ").append(state.tokenName)
                    .append("=").append(mask(state.token));
        }
        if (!state.cookies.isEmpty()) sb.append("，Cookie ").append(state.cookies.size()).append(" 个");
        if (headers != null && !headers.isEmpty()) sb.append("，请求头 ").append(headers.size()).append(" 个");
        return sb.toString();
    }

    private static String mask(String s) {
        if (s == null) return "";
        return s.length() <= 8 ? "***" : s.substring(0, 4) + "***" + s.substring(s.length() - 4);
    }

    private static List<CrawlOptions.Header> mergeHeaders(List<TransferConfig.Param> connectorHeaders,
                                                          List<CrawlOptions.Header> optionHeaders) {
        List<CrawlOptions.Header> list = new ArrayList<>();
        if (connectorHeaders != null) {
            for (TransferConfig.Param p : connectorHeaders) {
                if (p == null || !p.enabled || p.name == null || p.name.trim().isEmpty()) continue;
                list.add(new CrawlOptions.Header(p.name.trim(), p.value));
            }
        }
        if (optionHeaders != null) list.addAll(optionHeaders);
        return list;
    }

    // ==================== 参数辅助 ====================

    private void applyDefaults(CrawlOptions o) {
        if (o.maxDepth < 0) o.maxDepth = 2;
        if (o.maxDepth > 6) o.maxDepth = 6;
        if (o.maxPages <= 0) o.maxPages = intProp("webanalysis.maxPages", 80);
        if (o.maxPages > 2000) o.maxPages = 2000;
        if (o.maxApis <= 0) o.maxApis = intProp("webanalysis.maxApis", 500);
        if (o.concurrency <= 0) o.concurrency = intProp("webanalysis.concurrency", 4);
        if (o.concurrency > 8) o.concurrency = 8;
        if (o.delayMs < 0) o.delayMs = 0;
        if (o.delayMs == 0) o.delayMs = 150;
        if (o.timeoutSeconds <= 0) o.timeoutSeconds = intProp("webanalysis.timeoutSeconds", 25);
        if (o.name == null || o.name.trim().isEmpty()) o.name = o.startUrl;
    }

    private static int intProp(String key, int def) {
        try {
            return Integer.parseInt(ConfigLoader.getProperty(key, String.valueOf(def)).trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static long num(Object o) {
        if (o instanceof Number) return ((Number) o).longValue();
        try {
            return Long.parseLong(String.valueOf(o));
        } catch (Exception e) {
            return 0;
        }
    }
}
