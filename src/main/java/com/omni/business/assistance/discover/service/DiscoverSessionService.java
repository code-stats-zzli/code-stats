package com.omni.business.assistance.discover.service;

import com.omni.business.assistance.discover.model.DiscoverRequest;
import com.omni.business.assistance.discover.model.DiscoverSession;
import com.omni.business.assistance.discover.model.PortFinding;
import com.omni.business.assistance.discover.model.PresetTarget;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 资产发现会话编排。
 *
 * <p>一条会话串起：目标解析 → 端口扫描（网段先存活探测）→ 服务识别 → 连接器保存。
 * 扫描在后台线程执行，前端轮询 status 获取步骤、进度与日志；全程可取消。</p>
 */
@Service
public class DiscoverSessionService {

    private static final Logger log = LoggerFactory.getLogger(DiscoverSessionService.class);

    private static final List<Integer> TOP100 = Arrays.asList(
            21, 22, 23, 25, 53, 80, 110, 111, 135, 139, 143, 161, 389, 443, 445, 465, 514, 587,
            636, 873, 993, 995, 1080, 1433, 1521, 1723, 2181, 2375, 2376, 3000, 3306, 3389, 3690,
            4369, 5000, 5432, 5672, 5900, 5984, 5985, 5986, 6379, 7001, 8000, 8008, 8080, 8081,
            8088, 8443, 8888, 9000, 9042, 9090, 9092, 9200, 9300, 11211, 15672, 27017, 50000, 50070, 61616);

    private static final List<Integer> COMMON = Arrays.asList(
            21, 22, 23, 25, 53, 80, 110, 143, 443, 445, 465, 993, 995,
            1521, 3306, 3389, 5432, 6379, 8080, 8443, 9200, 27017);

    private static final int MAX_SESSIONS = 50;

    @Autowired
    private ConnectorFactory connectorFactory;

    private final PortScanner scanner = new PortScanner();
    private final BannerProbe bannerProbe = new BannerProbe();
    private final Map<String, DiscoverSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, List<Integer>> scanPorts = new ConcurrentHashMap<>();

    private final ExecutorService workers = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "discover-worker");
        t.setDaemon(true);
        return t;
    });

    // ==================== 会话 ====================

    public DiscoverSession create(DiscoverRequest req) {
        if (req == null) throw new IllegalArgumentException("请求为空");
        if (!req.authorized) {
            throw new IllegalArgumentException("请先确认：仅扫描你拥有或已获得授权的目标");
        }

        DiscoverSession s = new DiscoverSession();
        s.id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        s.mode = req.mode == null ? "ip" : req.mode.trim().toLowerCase();
        s.target = req.target == null ? "" : req.target.trim();

        if ("preset".equals(s.mode)) {
            PresetTarget t = PresetCatalog.get(req.target);
            if (t == null) throw new IllegalArgumentException("预置目标不存在: " + req.target);
            s.hosts.add(t.host);
            s.name = t.name;
            boolean custom = "custom".equalsIgnoreCase(req.portPolicy)
                    && req.customPorts != null && !req.customPorts.isEmpty();
            scanPorts.put(s.id, custom ? sanitize(req.customPorts) : Collections.singletonList(t.port));
        } else {
            s.hosts.addAll(IpRangeParser.parse(req));
            s.name = (req.name == null || req.name.trim().isEmpty())
                    ? defaultName(s.mode, s.hosts)
                    : req.name.trim();
            scanPorts.put(s.id, resolvePorts(req));
        }

        s.totalHosts = s.hosts.size();
        s.totalPorts = scanPorts.get(s.id).size();
        s.step = "RESOLVED";
        s.log("目标解析完成：" + s.hosts.size() + " 个主机，端口 " + s.totalPorts + " 个");

        sessions.put(s.id, s);
        evict();
        return s;
    }

    public void startScan(String id) {
        DiscoverSession s = require(id);
        if ("RUNNING".equals(s.state)) throw new IllegalStateException("扫描已在进行中");
        s.state = "RUNNING";
        s.step = "PORT_SCANNING";
        s.cancelled = false;
        s.startedAt = System.currentTimeMillis();
        s.finishedAt = 0;
        workers.submit(() -> runScan(s));
    }

    public Map<String, Object> status(String id) {
        DiscoverSession s = require(id);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.id);
        m.put("name", s.name);
        m.put("mode", s.mode);
        m.put("target", s.target);
        m.put("step", s.step);
        m.put("state", s.state);
        m.put("totalHosts", s.totalHosts);
        m.put("aliveHosts", s.alive.size());
        m.put("scannedHosts", s.scannedHosts);
        m.put("totalPorts", s.totalPorts);
        m.put("scannedPorts", s.scannedPorts);
        m.put("openPorts", s.ports.size());
        m.put("progress", s.totalPorts <= 0 ? 0
                : Math.min(100, (int) (s.scannedPorts * 100L / s.totalPorts)));
        m.put("elapsedMs", (s.finishedAt > 0 ? s.finishedAt : System.currentTimeMillis()) - s.startedAt);
        m.put("error", s.error == null ? "" : s.error);
        m.put("logs", new ArrayList<>(s.logs));
        return m;
    }

    public List<PortFinding> ports(String id) {
        return new ArrayList<>(require(id).ports);
    }

    public DiscoverSession get(String id) {
        return require(id);
    }

    /** 对指定端口做服务指纹；ports 为空则对所有已发现端口做 */
    public int probe(String id, List<Integer> ports) {
        DiscoverSession s = require(id);
        Set<Integer> only = ports == null || ports.isEmpty() ? null : new HashSet<>(ports);
        int n = 0;
        for (PortFinding f : new ArrayList<>(s.ports)) {
            if (only == null || only.contains(f.port)) {
                bannerProbe.probe(f);
                n++;
            }
        }
        s.step = "READY";
        s.log("服务识别完成，共处理 " + n + " 个端口");
        return n;
    }

    public boolean cancel(String id) {
        DiscoverSession s = sessions.get(id);
        if (s == null) return false;
        s.cancelled = true;
        s.log("已下发取消指令");
        return true;
    }

    public Object saveConnector(String id, int port, Map<String, Object> form) {
        DiscoverSession s = require(id);
        PortFinding finding = null;
        for (PortFinding f : s.ports) {
            if (f.port == port) { finding = f; break; }
        }
        if (finding == null) throw new IllegalArgumentException("端口不存在: " + port);
        return connectorFactory.save(finding, form);
    }

    // ==================== 扫描执行 ====================

    private void runScan(DiscoverSession s) {
        List<Integer> ports = scanPorts.getOrDefault(s.id, Collections.emptyList());
        try {
            List<String> targets;
            if (s.hosts.size() > 1) {
                s.step = "ALIVE_PROBE";
                s.log("网段模式：先对 " + s.hosts.size() + " 个地址做存活探测");
                for (String h : new ArrayList<>(s.hosts)) {
                    if (s.cancelled) break;
                    if (scanner.isAlive(h)) {
                        s.alive.add(h);
                        s.log("存活: " + h);
                    }
                    s.scannedHosts++;
                }
                s.log("存活主机 " + s.alive.size() + " / " + s.hosts.size());
                if (s.alive.isEmpty()) { finish(s, "DONE"); return; }
                s.step = "PORT_SCANNING";
                targets = new ArrayList<>(s.alive);
            } else {
                targets = new ArrayList<>(s.hosts);
            }

            int idx = 0;
            for (String h : targets) {
                if (s.cancelled) break;
                idx++;
                s.log("(" + idx + "/" + targets.size() + ") 扫描 " + h + " 的 " + ports.size() + " 个端口");
                scanOne(s, h, ports);
            }
            finish(s, s.cancelled ? "CANCELLED" : "DONE");
            if (!s.cancelled) s.step = "PROBING";
        } catch (Exception e) {
            log.error("资产发现扫描失败 session={}", s.id, e);
            s.state = "FAILED";
            s.step = "FAILED";
            s.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            s.finishedAt = System.currentTimeMillis();
            s.log("扫描失败: " + s.error);
        }
    }

    private void scanOne(DiscoverSession s, String host, List<Integer> ports) {
        int base = s.scannedPorts;
        scanner.scanHost(host, ports,
                f -> {
                    bannerProbe.applyPortGuess(f);
                    s.ports.add(f);
                },
                (scanned, total) -> {
                    s.scannedPorts = base + scanned;
                    s.totalPorts = total;
                },
                () -> s.cancelled);
        s.log(host + " 完成，累计开放端口 " + s.ports.size() + " 个");
    }

    private void finish(DiscoverSession s, String state) {
        s.state = state;
        s.finishedAt = System.currentTimeMillis();
        s.log("扫描结束，状态 " + state + "，开放端口 " + s.ports.size() + " 个");
    }

    // ==================== 工具 ====================

    private DiscoverSession require(String id) {
        DiscoverSession s = id == null ? null : sessions.get(id);
        if (s == null) throw new IllegalArgumentException("会话不存在或已过期: " + id);
        return s;
    }

    private static List<Integer> resolvePorts(DiscoverRequest req) {
        String policy = req.portPolicy == null ? "full" : req.portPolicy.trim().toLowerCase();
        switch (policy) {
            case "top100": return TOP100;
            case "common": return COMMON;
            case "custom": return sanitize(req.customPorts);
            case "full":
            default:
                List<Integer> all = new ArrayList<>(65535);
                for (int p = 1; p <= 65535; p++) all.add(p);
                return all;
        }
    }

    private static List<Integer> sanitize(List<Integer> ports) {
        LinkedHashSet<Integer> set = new LinkedHashSet<>();
        if (ports != null) {
            for (Integer p : ports) {
                if (p != null && p >= 1 && p <= 65535) set.add(p);
            }
        }
        if (set.isEmpty()) throw new IllegalArgumentException("自定义端口为空或全部非法");
        return new ArrayList<>(set);
    }

    private static String defaultName(String mode, List<String> hosts) {
        if (hosts == null || hosts.isEmpty()) return "资产发现";
        String first = hosts.get(0);
        return "range".equals(mode) ? first + " 等 " + hosts.size() + " 个地址" : first;
    }

    private void evict() {
        if (sessions.size() <= MAX_SESSIONS) return;
        List<DiscoverSession> list = new ArrayList<>(sessions.values());
        list.sort((a, b) -> Long.compare(a.startedAt, b.startedAt));
        int remove = sessions.size() - MAX_SESSIONS;
        for (DiscoverSession s : list) {
            if (remove-- <= 0) break;
            if ("RUNNING".equals(s.state)) continue;
            sessions.remove(s.id);
            scanPorts.remove(s.id);
        }
    }
}
