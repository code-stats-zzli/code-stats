package com.omni.business.assistance.pageanalysis.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.pageanalysis.model.PageAnalysisRequest;
import com.omni.business.assistance.pageanalysis.model.PageAnalysisResult;
import com.omni.business.assistance.pageanalysis.model.PageApi;
import com.omni.business.assistance.pageanalysis.model.PageAsset;
import com.omni.business.assistance.pageanalysis.model.ParamDetail;
import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.business.assistance.transfer.service.WebConnectorService;
import com.omni.common.util.PlaywrightStealthUtil;
import com.omni.framework.ext.crawler.CrawlOptions;
import com.omni.framework.ext.crawler.LoginHelper;
import com.omni.framework.ext.crawler.LoginSpec;
import com.omni.framework.ext.crawler.SessionState;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.ext.resource.JsonTableStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.common.util.JsonUtil;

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

/** 页面分析服务：只分析当前页与一层 iframe，不追踪站点链接。 */
@Service
public class PageAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(PageAnalysisService.class);
    private static final String TABLE = "page_analysis_task";
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final Map<String, Task> tasks = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final AtomicInteger running = new AtomicInteger();

    @Autowired
    private WebConnectorService connectorService;

    @Autowired
    private PageCatalogService pageCatalogService;

    static class Task {
        final String id;
        final PageAnalysisRequest request;
        volatile String state = "PENDING";
        volatile String stage = "准备中";
        volatile String error = "";
        volatile String loginMessage = "";
        volatile long startedAt = System.currentTimeMillis();
        volatile long finishedAt;
        volatile boolean stopped;
        volatile PageAnalysisResult result;
        volatile BrowserInteractionAnalyzer analyzer;
        /** 增量落盘节流：上次写盘时间戳与当时已发现的 API 数 */
        volatile long lastPersistAt;
        volatile int lastPersistApis = -1;
        final List<String> logs = Collections.synchronizedList(new ArrayList<>());

        Task(String id, PageAnalysisRequest request) {
            this.id = id;
            this.request = request;
        }

        void log(String msg) {
            if (msg == null || msg.trim().isEmpty()) return;
            synchronized (logs) {
                logs.add(msg);
                if (logs.size() > 200) logs.remove(0);
            }
        }
    }

    // ==================== 启动 / 停止 ====================

    public String start(PageAnalysisRequest request) {
        if (request == null) throw new IllegalArgumentException("参数为空");
        String url = request.resolvedStartUrl();
        if (url.isEmpty() && request.connectorId != null && !request.connectorId.trim().isEmpty()) {
            WebConnector connector = connectorService.get(request.connectorId.trim());
            if (connector != null) {
                url = connector.homeUrl != null && !connector.homeUrl.trim().isEmpty()
                        ? connector.homeUrl.trim() : connector.baseUrl();
            }
        }
        if (url.isEmpty()) throw new IllegalArgumentException("请填写网页地址");
        request.startUrl = url;
        final String finalUrl = url;
        applyDefaults(request);

        if (running.get() >= 2) throw new IllegalStateException("已有页面分析任务在运行，请等待或先停止");
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        Task task = new Task(id, request);
        task.state = "RUNNING";
        task.stage = "建立会话";
        task.log("任务创建：" + finalUrl);
        tasks.put(id, task);
        trimMemory();
        running.incrementAndGet();

        executor.submit(() -> {
            BrowserInteractionAnalyzer analyzer = null;
            try {
                SessionState session = prepareSession(task);
                task.loginMessage = session.message;
                task.log(session.message);
                task.stage = "分析当前页面";
                PageAnalysisResult result = new PageAnalysisResult();
                result.startUrl = finalUrl;
                result.logs.addAll(task.logs);
                analyzer = new BrowserInteractionAnalyzer(request, session, result,
                        () -> task.stopped, msg -> {
                            task.log(msg);
                            // 边存边分析：analyzer 每次产出日志时尝试节流落盘已发现的 API
                            persistIncremental(task);
                        });
                task.analyzer = analyzer;
                task.result = result;
                analyzer.analyze();
                result.logs = new ArrayList<>(task.logs);

                if (task.stopped) {
                    task.state = "STOPPED";
                } else if (result.error != null && !result.error.isEmpty()) {
                    task.state = "ERROR";
                    task.error = result.error;
                } else {
                    task.state = "COMPLETED";
                }
                task.stage = "完成";
                task.finishedAt = System.currentTimeMillis();
                task.log("分析" + (task.state.equals("COMPLETED") ? "完成" : task.state)
                        + "：API " + result.items.size() + "，参数 " + countParams(result)
                        + "，交互 " + result.interactionCount);
                persist(task);
                // 分析成功后自动写入连接器页面 API 目录（相同页面覆盖，不存在新增）
                // 仅 COMPLETED 写入，避免失败/停止任务的部分结果覆盖已完成的完整目录
                if ("COMPLETED".equals(task.state)) updateCatalog(task, result);
            } catch (Exception e) {
                log.error("页面分析任务失败: " + id, e);
                task.state = "ERROR";
                task.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                task.stage = "失败";
                task.finishedAt = System.currentTimeMillis();
                task.log("任务失败：" + task.error);
                persist(task);
            } finally {
                if (analyzer != null) {
                    analyzer.close();
                    task.analyzer = null;
                }
                running.decrementAndGet();
            }
        });
        return id;
    }

    public boolean stop(String taskId) {
        Task task = tasks.get(taskId);
        if (task == null) return false;
        task.stopped = true;
        task.log("收到停止指令，正在结束…");
        if (task.analyzer != null) task.analyzer.stop();
        if ("RUNNING".equals(task.state)) task.state = "STOPPING";
        return true;
    }

    // ==================== 状态 / 结果 ====================

    public Map<String, Object> status(String taskId) {
        Task task = tasks.get(taskId);
        if (task == null) return null;
        PageAnalysisResult r = task.result;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("taskId", task.id);
        m.put("state", task.state);
        m.put("stage", task.stage);
        m.put("startUrl", task.request.startUrl);
        m.put("name", task.request.name);
        m.put("apiCount", r == null ? 0 : r.items.size());
        m.put("staticApiCount", r == null ? 0 : countBySource(r, false));
        m.put("interactionApiCount", r == null ? 0 : countBySource(r, true));
        m.put("paramCount", r == null ? 0 : countParams(r));
        m.put("assetCount", r == null ? 0 : r.assets.size());
        m.put("interactionCount", r == null ? 0 : r.interactionCount);
        m.put("startedAt", task.startedAt);
        m.put("finishedAt", task.finishedAt);
        m.put("elapsedMs", (task.finishedAt > 0 ? task.finishedAt : System.currentTimeMillis()) - task.startedAt);
        m.put("loginMessage", task.loginMessage);
        m.put("error", task.error);
        m.put("running", "RUNNING".equals(task.state) || "STOPPING".equals(task.state));
        synchronized (task.logs) {
            List<String> tail = new ArrayList<>(task.logs);
            m.put("logs", tail.size() > 60 ? tail.subList(tail.size() - 60, tail.size()) : tail);
        }
        return m;
    }

    public Map<String, Object> result(String taskId) {
        Task task = tasks.get(taskId);
        if (task != null) {
            PageAnalysisResult r = task.result == null ? new PageAnalysisResult() : task.result;
            return buildView(task.id, task.request, r, task.state, task.loginMessage, task.error,
                    new ArrayList<>(task.logs));
        }
        Map<String, Object> row = findRow(taskId);
        if (row == null) return null;
        try {
            PageAnalysisResult r = str(row.get("result")) == null ? new PageAnalysisResult()
                    : MAPPER.readValue(str(row.get("result")), PageAnalysisResult.class);
            PageAnalysisRequest req = str(row.get("request")) == null ? new PageAnalysisRequest()
                    : MAPPER.readValue(str(row.get("request")), PageAnalysisRequest.class);
            return buildView(taskId, req, r, str(row.get("state")), str(row.get("loginMessage")),
                    str(row.get("error")), new ArrayList<>());
        } catch (Exception e) {
            log.warn("读取页面分析历史结果失败: " + taskId, e);
            return null;
        }
    }

    private Map<String, Object> buildView(String taskId, PageAnalysisRequest req, PageAnalysisResult r,
                                          String state, String loginMessage, String error, List<String> logs) {
        Map<String, Object> summary = new LinkedHashMap<>();
        int html = 0;
        int js = 0;
        for (PageAsset a : r.assets) {
            if ("JS".equals(a.type)) js++;
            else html++;
        }
        summary.put("apis", r.items.size());
        summary.put("staticApis", countBySource(r, false));
        summary.put("interactionApis", countBySource(r, true));
        summary.put("params", countParams(r));
        summary.put("assets", r.assets.size());
        summary.put("htmlAssets", html);
        summary.put("jsAssets", js);
        summary.put("interactions", r.interactionCount);
        summary.put("frames", r.frameCount);
        summary.put("canceledRequests", r.canceledRequests);
        summary.put("elapsedMs", Math.max(0, r.finishedAt - r.startedAt));

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("taskId", taskId);
        view.put("state", state == null ? "COMPLETED" : state);
        view.put("startUrl", req == null ? r.startUrl : req.startUrl);
        view.put("finalUrl", r.finalUrl);
        view.put("name", req == null ? "" : req.name);
        view.put("connectorId", req == null ? "" : req.connectorId);
        view.put("loginMessage", loginMessage == null ? "" : loginMessage);
        view.put("error", error == null ? r.error : error);
        view.put("startedAt", r.startedAt);
        view.put("finishedAt", r.finishedAt);
        view.put("usedBrowser", r.usedBrowser);
        view.put("summary", summary);
        view.put("groups", buildGroups(r.items));
        view.put("items", r.items);
        view.put("assets", r.assets);
        view.put("logs", logs == null ? r.logs : logs);
        return view;
    }

    private List<Map<String, Object>> buildGroups(List<PageApi> items) {
        Map<String, Map<String, Object>> map = new LinkedHashMap<>();
        for (PageApi a : items) {
            String key = (a.kind == null ? "API" : a.kind) + "|" + (a.group == null ? "其他" : a.group);
            Map<String, Object> g = map.computeIfAbsent(key, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("key", k);
                m.put("label", (a.kind == null ? "API" : a.kind) + " · " + (a.group == null ? "其他" : a.group));
                m.put("count", 0);
                return m;
            });
            g.put("count", (Integer) g.get("count") + 1);
        }
        List<Map<String, Object>> list = new ArrayList<>(map.values());
        list.sort(Comparator.comparingInt((Map<String, Object> g) -> -1 * (Integer) g.get("count"))
                .thenComparing(g -> String.valueOf(g.get("label"))));
        return list;
    }

    public List<Map<String, Object>> listTasks() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : JsonTableStore.rows(TABLE)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", str(row.get("id")));
            m.put("name", str(row.get("name")));
            m.put("startUrl", str(row.get("startUrl")));
            m.put("state", str(row.get("state")));
            m.put("createdAt", row.get("createdAt"));
            m.put("finishedAt", row.get("finishedAt"));
            m.put("apiCount", row.get("apiCount"));
            m.put("paramCount", row.get("paramCount"));
            out.add(m);
        }
        out.sort(Comparator.comparingLong((Map<String, Object> m) -> {
            Object v = m.get("createdAt");
            return v instanceof Number ? ((Number) v).longValue() : 0L;
        }).reversed());
        return out.size() > 30 ? new ArrayList<>(out.subList(0, 30)) : out;
    }

    public boolean delete(String taskId) {
        boolean removed = tasks.remove(taskId) != null;
        return JsonTableStore.delete(TABLE, "id", taskId) || removed;
    }

    public Map<String, Object> config() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("browserAvailable", PlaywrightStealthUtil.ensureAvailable());
        m.put("maxInteractions", 40);
        m.put("interactionDepth", 2);
        m.put("iframeDepth", 1);
        m.put("allowSafeGet", true);
        m.put("timeoutSeconds", 25);
        m.put("storageTable", "resources/database/" + TABLE + ".json");
        m.put("scope", "当前页面；iframe 仅一层；交互请求拦截后取消");
        return m;
    }

    public String export(String taskId, String format) {
        Map<String, Object> view = result(taskId);
        if (view == null) return null;
        String fmt = format == null ? "json" : format.toLowerCase(Locale.ROOT);
        if (fmt.equals("csv")) return toCsv(view);
        if (fmt.equals("md") || fmt.equals("markdown")) return toMarkdown(view);
        return JsonUtil.toJson(view);
    }

    // ==================== 导出 ====================

    @SuppressWarnings("unchecked")
    private String toCsv(Map<String, Object> view) {
        StringBuilder sb = new StringBuilder();
        sb.append("方法,类型,来源,动作,已取消,URL,参数\n");
        List<PageApi> items = (List<PageApi>) view.get("items");
        if (items != null) {
            for (PageApi a : items) {
                sb.append(csv(a.method)).append(',').append(csv(a.kind)).append(',')
                        .append(csv(a.sourceLabel)).append(',').append(csv(a.action)).append(',')
                        .append(a.canceled).append(',').append(csv(a.url)).append(',')
                        .append(csv(paramSummary(a))).append('\n');
            }
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private String toMarkdown(Map<String, Object> view) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 页面分析报告\n\n");
        sb.append("- 页面地址：").append(view.get("startUrl")).append('\n');
        sb.append("- 最终地址：").append(view.get("finalUrl")).append('\n');
        Map<String, Object> summary = (Map<String, Object>) view.get("summary");
        if (summary != null) {
            sb.append("- API：").append(summary.get("apis"))
                    .append("（静态 ").append(summary.get("staticApis"))
                    .append(" / 交互 ").append(summary.get("interactionApis")).append("）")
                    .append("，参数：").append(summary.get("params"))
                    .append("，交互：").append(summary.get("interactions"))
                    .append("，取消请求：").append(summary.get("canceledRequests")).append('\n');
        }
        sb.append("\n说明：交互阶段请求均被拦截取消，未真正发送到服务端。\n");
        List<PageApi> items = (List<PageApi>) view.get("items");
        if (items == null) return sb.toString();
        String current = null;
        for (PageApi a : items) {
            String group = a.group == null ? "其他" : a.group;
            if (!group.equals(current)) {
                current = group;
                sb.append("\n## ").append(group).append("\n\n");
                sb.append("| 方法 | URL | 参数 | 来源 | 动作 | 已取消 |\n|---|---|---|---|---|---|\n");
            }
            sb.append("| ").append(a.method).append(" | ").append(escapeMd(a.url)).append(" | ")
                    .append(escapeMd(paramSummary(a))).append(" | ").append(escapeMd(a.sourceLabel))
                    .append(" | ").append(escapeMd(a.action)).append(" | ").append(a.canceled).append(" |\n");
        }
        return sb.toString();
    }

    private static String paramSummary(PageApi a) {
        if (a.params == null || a.params.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.params.size() && i < 12; i++) {
            if (i > 0) sb.append(" & ");
            ParamDetail p = a.params.get(i);
            sb.append(p.name).append('(').append(p.location).append(')');
        }
        if (a.params.size() > 12) sb.append(" …");
        return sb.toString();
    }

    private static String escapeMd(String s) {
        return s == null ? "" : s.replace("|", "\\|").replace("\n", " ");
    }

    private static String csv(String s) {
        if (s == null) return "";
        String v = s.replace("\"", "\"\"");
        return v.contains(",") || v.contains("\"") || v.contains("\n") ? "\"" + v + "\"" : v;
    }

    // ==================== 会话 / 持久化 / 工具 ====================

    private SessionState prepareSession(Task task) {
        PageAnalysisRequest o = task.request;
        WebConnector connector = null;
        if (o.connectorId != null && !o.connectorId.trim().isEmpty()) {
            connector = connectorService.get(o.connectorId.trim());
            if (connector == null) task.log("未找到连接器 " + o.connectorId + "，按匿名会话分析");
            else task.log("使用 Web 连接器：" + (connector.name == null ? connector.id : connector.name));
        }
        if (connector == null) {
            SessionState empty = new SessionState();
            empty.message = "未使用连接器，按匿名会话分析";
            return empty;
        }
        LoginSpec spec = new LoginSpec();
        if (connector.loginUrl != null && !connector.loginUrl.trim().isEmpty()) {
            spec.url = connector.fullUrl(connector.loginUrl);
        } else {
            spec.url = connector.baseUrl();
        }
        spec.username = connector.loginUsername;
        spec.password = connector.plainLoginPassword();
        spec.tokenField = connector.tokenField;
        spec.tokenName = connector.keyName;
        spec.tokenPlacement = connector.keyPlacement;
        spec.tokenPrefix = connector.keyPrefix;
        spec.presetToken = connector.key;
        spec.headers = mergeHeaders(connector.headers);
        spec.timeoutSeconds = o.timeoutSeconds;
        return LoginHelper.login(spec);
    }

    private List<CrawlOptions.Header> mergeHeaders(List<TransferConfig.Param> connectorHeaders) {
        List<CrawlOptions.Header> list = new ArrayList<>();
        if (connectorHeaders == null) return list;
        for (TransferConfig.Param p : connectorHeaders) {
            if (p == null || !p.enabled || p.name == null || p.name.trim().isEmpty()) continue;
            list.add(new CrawlOptions.Header(p.name.trim(), p.value == null ? "" : p.value));
        }
        return list;
    }

    private void updateCatalog(Task task, PageAnalysisResult result) {
        String connectorId = task.request.connectorId == null ? "" : task.request.connectorId.trim();
        if (connectorId.isEmpty()) return;
        if (pageCatalogService == null) return;
        try {
            String pageId = pageCatalogService.upsert(connectorId, task.id, task.request.startUrl,
                    task.request.name, result);
            task.log("已更新连接器页面 API 目录：" + pageId + "（API " + (result == null ? 0 : result.items.size()) + "）");
        } catch (Exception e) {
            log.warn("写入页面 API 目录失败: " + task.id + " -> " + e.getMessage());
            task.log("写入页面 API 目录失败：" + e.getMessage());
        }
    }

    /**
     * 边分析边存：节流落盘，避免任务中途崩溃/进程重启导致已发现的 API 全部丢失。
     * 节流条件：距上次落盘 ≥2 秒且新增 ≥3 个 API（防止每次交互都整表重写）。
     * result 对象由 analyzer 持续填充，直接序列化其当前快照；结束后再由 persist() 写完整结果覆盖。
     */
    private void persistIncremental(Task task) {
        if (task.result == null) return;
        long now = System.currentTimeMillis();
        int apis = task.result.items == null ? 0 : task.result.items.size();
        if (task.lastPersistApis >= 0
                && apis - task.lastPersistApis < 3
                && now - task.lastPersistAt < 5000) {
            return;
        }
        if (task.lastPersistApis >= 0 && now - task.lastPersistAt < 2000) return;
        task.lastPersistAt = now;
        task.lastPersistApis = apis;
        try {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", task.id);
            row.put("name", task.request.name == null || task.request.name.isEmpty()
                    ? task.request.startUrl : task.request.name);
            row.put("startUrl", task.request.startUrl);
            row.put("state", "RUNNING");
            row.put("connectorId", task.request.connectorId);
            row.put("createdAt", task.startedAt);
            row.put("finishedAt", 0);
            row.put("apiCount", apis);
            row.put("paramCount", countParams(task.result));
            row.put("loginMessage", task.loginMessage);
            row.put("error", "");
            row.put("request", MAPPER.writeValueAsString(task.request));
            row.put("result", MAPPER.writeValueAsString(task.result));
            JsonTableStore.upsert(TABLE, "id", row);
        } catch (Exception e) {
            log.warn("页面分析增量落盘失败: " + task.id + " -> " + e.getMessage());
        }
    }

    private void persist(Task task) {
        try {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", task.id);
            row.put("name", task.request.name == null || task.request.name.isEmpty()
                    ? task.request.startUrl : task.request.name);
            row.put("startUrl", task.request.startUrl);
            row.put("state", task.state);
            row.put("connectorId", task.request.connectorId);
            row.put("createdAt", task.startedAt);
            row.put("finishedAt", task.finishedAt);
            row.put("apiCount", task.result == null ? 0 : task.result.items.size());
            row.put("paramCount", task.result == null ? 0 : countParams(task.result));
            row.put("loginMessage", task.loginMessage);
            row.put("error", task.error);
            row.put("request", MAPPER.writeValueAsString(task.request));
            if (task.result != null) row.put("result", MAPPER.writeValueAsString(task.result));
            JsonTableStore.upsert(TABLE, "id", row);
        } catch (Exception e) {
            log.warn("保存页面分析任务失败: " + task.id + " -> " + e.getMessage());
        }
    }

    private Map<String, Object> findRow(String taskId) {
        if (taskId == null) return null;
        for (Map<String, Object> row : JsonTableStore.rows(TABLE)) {
            if (taskId.equals(str(row.get("id")))) return row;
        }
        return null;
    }

    private static void applyDefaults(PageAnalysisRequest r) {
        r.maxInteractions = Math.max(0, Math.min(300, r.maxInteractions <= 0 ? 40 : r.maxInteractions));
        r.interactionDepth = Math.max(1, Math.min(5, r.interactionDepth <= 0 ? 2 : r.interactionDepth));
        r.iframeDepth = Math.max(0, Math.min(4, r.iframeDepth < 0 ? 0 : r.iframeDepth));
        r.interactionWaitMs = Math.max(0, Math.min(3000, r.interactionWaitMs <= 0 ? 400 : r.interactionWaitMs));
        r.timeoutSeconds = Math.max(5, Math.min(90, r.timeoutSeconds <= 0 ? 25 : r.timeoutSeconds));
    }

    private static int countParams(PageAnalysisResult r) {
        if (r == null || r.items == null) return 0;
        int n = 0;
        for (PageApi a : r.items) n += a.params == null ? 0 : a.params.size();
        return n;
    }

    private static int countBySource(PageAnalysisResult r, boolean interaction) {
        if (r == null || r.items == null) return 0;
        int n = 0;
        for (PageApi a : r.items) {
            String s = a.source == null ? "" : a.source;
            boolean hit = interaction
                    ? (s.contains("INTERACTION") || s.contains("交互"))
                    : (s.contains("静态") || s.contains("HTTP") || s.contains("STATIC"));
            if (hit) n++;
        }
        return n;
    }

    private void trimMemory() {
        if (tasks.size() <= 30) return;
        List<Task> finished = new ArrayList<>();
        for (Task t : tasks.values()) {
            if (!"RUNNING".equals(t.state) && !"STOPPING".equals(t.state) && !"PENDING".equals(t.state)) {
                finished.add(t);
            }
        }
        finished.sort(Comparator.comparingLong(t -> t.startedAt));
        int remove = tasks.size() - 30;
        for (int i = 0; i < finished.size() && i < remove; i++) tasks.remove(finished.get(i).id);
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
