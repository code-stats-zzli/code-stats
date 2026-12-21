package com.omni.business.assistance.mucp.service;

import com.omni.business.assistance.discover.model.PortFinding;
import com.omni.business.assistance.discover.service.PortScanner;
import com.omni.framework.ext.mucp.util.MucpTargetRange;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * MUCP 批量只读探测：先把大范围主机/端口收敛成开放端点，再逐个走 MUCP 指纹探测。
 *
 * <p>直接把 1-60000 全部交给 MUCP 探测会产生 6 万次请求与 6 万次连接器解析；
 * 这里用短超时 TCP connect 做第一层筛选，只对真正开放的端口调用 {@link MucpService#probe}，
 * 既保留 MUCP 判定，又让全端口范围可在可接受时间内完成。</p>
 */
@Service
public class MucpBatchProbeService {

    private static final int DEFAULT_CONCURRENCY = 240;
    private static final int DEFAULT_TIMEOUT_MS = 320;
    private static final int MIN_CONCURRENCY = 32;
    private static final int MAX_CONCURRENCY = 600;

    @Autowired
    private MucpService mucpService;

    /** 按请求中的 targets / hosts+ports 批量探测，返回结果视图。 */
    public Map<String, Object> probe(Map<String, Object> req) {
        List<MucpTargetRange.Target> targets = MucpTargetRange.fromRequest(req);
        int concurrency = clamp(intValue(req.get("concurrency"), DEFAULT_CONCURRENCY),
                MIN_CONCURRENCY, MAX_CONCURRENCY);
        int timeoutMs = clamp(intValue(req.get("timeoutMs"), DEFAULT_TIMEOUT_MS), 80, 3000);
        Properties props = properties(req.get("props"));
        if (props.getProperty("system") == null || props.getProperty("system").trim().isEmpty()) {
            props.setProperty("system", "generic-http");
        }

        long start = System.currentTimeMillis();
        Map<String, List<Integer>> byHost = new LinkedHashMap<String, List<Integer>>();
        for (MucpTargetRange.Target target : targets) {
            List<Integer> ports = byHost.get(target.host());
            if (ports == null) {
                ports = new ArrayList<Integer>();
                byHost.put(target.host(), ports);
            }
            if (!ports.contains(target.port())) ports.add(target.port());
        }

        List<Map<String, Object>> results = new ArrayList<Map<String, Object>>();
        PortScanner scanner = new PortScanner(concurrency, timeoutMs);
        try {
            for (Map.Entry<String, List<Integer>> entry : byHost.entrySet()) {
                List<PortFinding> open = scanner.scanHost(entry.getKey(), entry.getValue(),
                        null, null, null);
                for (PortFinding finding : open) {
                    Map<String, Object> item = probeOne(entry.getKey(), finding.port, props);
                    results.add(item);
                }
            }
        } finally {
            scanner.shutdown();
        }

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("total", targets.size());
        result.put("hosts", byHost.size());
        result.put("open", results.size());
        result.put("elapsedMs", System.currentTimeMillis() - start);
        result.put("results", results);
        return result;
    }

    private Map<String, Object> probeOne(String host, int port, Properties props) {
        Map<String, Object> item = new LinkedHashMap<String, Object>();
        item.put("host", host);
        item.put("port", port);
        try {
            Map<String, Object> verdict = mucpService.probe(host + ":" + port, props);
            item.put("state", "open");
            item.put("system", first(verdict.get("verdictSystem"), verdict.get("system"), "-"));
            item.put("protocol", first(verdict.get("protocol"), "-"));
            item.put("confidence", verdict.get("confidence") == null ? 0 : verdict.get("confidence"));
            item.put("evidence", first(verdict.get("evidence"), "-"));
            item.put("probeId", first(verdict.get("probeId"), "-"));
            item.put("mu", verdict);
        } catch (Exception e) {
            item.put("state", "unknown");
            item.put("system", "-");
            item.put("protocol", "-");
            item.put("confidence", 0);
            item.put("evidence", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            item.put("probeId", "-");
        }
        return item;
    }

    @SuppressWarnings("unchecked")
    private static Properties properties(Object raw) {
        Properties props = new Properties();
        if (raw instanceof Map) {
            for (Map.Entry<Object, Object> e : ((Map<Object, Object>) raw).entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    props.setProperty(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                }
            }
        }
        return props;
    }

    private static Object first(Object... values) {
        for (Object v : values) if (v != null && !String.valueOf(v).isEmpty()) return v;
        return "-";
    }

    private static int intValue(Object value, int fallback) {
        if (value instanceof Number) return ((Number) value).intValue();
        try { return Integer.parseInt(String.valueOf(value).trim()); }
        catch (Exception e) { return fallback; }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
