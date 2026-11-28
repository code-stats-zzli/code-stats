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
 * <p>一条会话串起：目标解析 → 端口扫描 → 服务识别 → 连接器保存。
 * 支持四种目标来源：预置目录多选、单 IP/域名、网段、本机扫描。</p>
 *
 * <p>每台主机维护自己的端口表（{@code session.hostPorts}），
 * 因此同时勾选 MySQL + Redis + 163 邮箱这类多目标也能各扫各的端口，互不干扰。</p>
 */
@Service
public class DiscoverSessionService {

    private static final Logger log = LoggerFactory.getLogger(DiscoverSessionService.class);

    /** 常用 Top100 端口（与服务指纹、预置目录对齐，恰好 100 个） */
    private static final List<Integer> TOP100 = Arrays.asList(
            7, 9, 13, 21, 22, 23, 25, 37, 49, 53, 79, 80, 88, 106, 110, 111, 113, 135, 139, 143,
            161, 179, 199, 389, 427, 443, 444, 445, 464, 465, 500, 514, 515, 548, 554, 587, 623,
            631, 636, 646, 873, 990, 992, 993, 995, 1025, 1080, 1194, 1352, 1433, 1434, 1521, 1723,
            1883, 2049, 2181, 2222, 2375, 2376, 3000, 3128, 3260, 3306, 3389, 3690, 4369, 5000,
            5060, 5222, 5432, 5601, 5672, 5900, 5984, 5985, 5986, 6379, 6443, 7001, 7077, 8000,
            8008, 8080, 8081, 8088, 8090, 8443, 8888, 9000, 9042, 9090, 9092, 9200, 9300, 11211,
            15672, 27017, 50000, 50070, 61616);

    private static final List<Integer> COMMON = Arrays.asList(
            21, 22, 23, 25, 53, 80, 110, 143, 443, 445, 465, 993, 995,
            1521, 3306, 3389, 5432, 6379, 8080, 8443, 9200, 27017);

    private static final int MAX_SESSIONS = 50;

    @Autowired
    private ConnectorFactory connectorFactory;

    private final PortScanner scanner = new PortScanner();
    private final BannerProbe bannerProbe = new BannerProbe();
    private final LocalScanService localScan = new LocalScanService();
    private final Map<String, DiscoverSession> sessions = new ConcurrentHashMap<>();

    private final ExecutorService workers = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "discover-worker");
        t.setDaemon(true);
        return t;
    });

    /** 本机快速路径的指纹识别并发池：监听端口多时避免串行等待 */
    private final ExecutorService probePool = Executors.newFixedThreadPool(8, r -> {
        Thread t = new Thread(r, "discover-probe");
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
        s.mode = normalize(req.mode);
        s.target = req.target == null ? "" : req.target.trim();

        switch (s.mode) {
            case "preset": fillPresets(s, req); break;
            case "local":  fillLocal(s, req);   break;
            case "range":  fillHosts(s, req, req.name, "网段"); break;
            default:       fillHosts(s, req, req.name, "");     break;
        }

        if (s.hosts.isEmpty()) throw new IllegalArgumentException("未解析到有效目标");
        s.totalHosts = s.hosts.size();
        s.totalPorts = totalPorts(s);
        s.step = "RESOLVED";
        s.log("目标解析完成：" + s.hosts.size() + " 个主机，端口 " + s.totalPorts + " 个");
        if ("preset".equals(s.mode)) s.log("预置目标：" + s.name);

        sessions.put(s.id, s);
        evict();
        return s;
    }

    /** 预置目录多选：每个 id 贡献一条 host:port，同主机端口自动合并 */
    private void fillPresets(DiscoverSession s, DiscoverRequest req) {
        List<String> ids = new ArrayList<>();
        if (req.presetIds != null) {
            for (String id : req.presetIds) {
                if (id != null && !id.trim().isEmpty()) ids.add(id.trim());
            }
        }
        if (ids.isEmpty() && s.target != null && !s.target.isEmpty()) ids.add(s.target);

        List<PresetTarget> targets = PresetCatalog.get(ids);
        if (targets.isEmpty()) throw new IllegalArgumentException("未选择有效的预置目标");

        List<Integer> extra = null;
        if ("custom".equalsIgnoreCase(req.portPolicy) && req.customPorts != null && !req.customPorts.isEmpty()) {
            extra = sanitize(req.customPorts);
        }
        List<String> names = new ArrayList<>();
        for (PresetTarget t : targets) {
            if (!s.hosts.contains(t.host)) s.hosts.add(t.host);
            List<Integer> ports = s.hostPorts.computeIfAbsent(t.host,
                    k -> Collections.synchronizedList(new ArrayList<>()));
            if (!ports.contains(t.port)) ports.add(t.port);
            if (extra != null) {
                for (Integer p : extra) if (!ports.contains(p)) ports.add(p);
            }
            names.add(t.name);
        }
        s.target = String.join(",", ids);
        s.name = names.size() == 1 ? names.get(0) : "预置目标 × " + names.size();
        if (names.size() <= 6) s.log("将扫描：" + String.join("、", names));
    }

    /** 本机扫描：优先直接读系统监听端口，不盲目全端口探测 */
    private void fillLocal(DiscoverSession s, DiscoverRequest req) {
        String host = s.target == null || s.target.isEmpty() ? "127.0.0.1" : s.target;
        s.localMode = true;
        s.hosts.add(host);

        List<Map<String, Object>> listeners = localScan.listening();
        s.localSource = localScan.lastSource();
        s.localListeners.addAll(listeners);

        List<Integer> ports = new ArrayList<>();
        if (req.useListening) {
            for (Map<String, Object> m : listeners) {
                Object p = m.get("port");
                if (p instanceof Number) {
                    int v = ((Number) p).intValue();
                    if (v >= 1 && v <= 65535 && !ports.contains(v)) ports.add(v);
                }
            }
        }
        if (ports.isEmpty()) {
            ports = resolvePorts(req);
            s.log("未读取到系统监听端口，改用端口策略探测：" + ports.size() + " 个");
        } else {
            s.log("读取到本机监听端口 " + ports.size() + " 个（来源 " + s.localSource + "）");
        }

        // 回环地址且系统端口可用 → 直接采用，无需再探测
        s.localFast = req.useListening && !ports.isEmpty()
                && ("127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host));
        s.hostPorts.put(host, Collections.synchronizedList(new ArrayList<>(ports)));
        s.name = (req.name == null || req.name.trim().isEmpty()) ? "本机扫描 · " + host : req.name.trim();
        s.target = host;
    }

    /** 单 IP / 网段 */
    private void fillHosts(DiscoverSession s, DiscoverRequest req, String name, String labelPrefix) {
        List<String> hosts = IpRangeParser.parse(req);
        List<Integer> ports = resolvePorts(req);
        s.hosts.addAll(hosts);
        for (String h : hosts) {
            s.hostPorts.put(h, Collections.synchronizedList(new ArrayList<>(ports)));
        }
        String prefix = labelPrefix == null || labelPrefix.isEmpty() ? "" : labelPrefix + " · ";
        s.name = (name == null || name.trim().isEmpty()) ? prefix + defaultName(s.mode, hosts) : name.trim();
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
        m.put("localMode", s.localMode);
        m.put("localSource", s.localSource == null ? "" : s.localSource);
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

    /** 按 host+port 找回扫描结果（含探测到的首页/登录地址与凭据标记） */
    public PortFinding findPort(String id, String host, int port) {
        for (PortFinding f : require(id).ports) {
            if (f.port == port && (host == null || host.isEmpty() || host.equals(f.host))) return f;
        }
        return null;
    }

    public DiscoverSession get(String id) {
        return require(id);
    }

    /** 本机概况：主机名、网卡地址、监听端口 */
    public Map<String, Object> localInfo() {
        return localScan.info();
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

    public Object saveConnector(String id, String host, int port, Map<String, Object> form) {
        DiscoverSession s = require(id);
        PortFinding finding = null;
        for (PortFinding f : s.ports) {
            if (f.port != port) continue;
            if (host == null || host.isEmpty() || host.equals(f.host)) { finding = f; break; }
        }
        if (finding == null) throw new IllegalArgumentException("端口不存在: " + (host == null ? "" : host + ":") + port);
        return connectorFactory.save(finding, form);
    }

    // ==================== 扫描执行 ====================

    private void runScan(DiscoverSession s) {
        try {
            if (s.localMode && s.localFast) {
                fastLocalScan(s);
                return;
            }

            List<String> targets = new ArrayList<>(s.hosts);
            // 只有网段才需要存活探测；预置多选/IP 都是明确目标，直接扫
            if ("range".equals(s.mode) && targets.size() > 1) {
                s.step = "ALIVE_PROBE";
                s.log("网段模式：先对 " + targets.size() + " 个地址做存活探测");
                for (String h : targets) {
                    if (s.cancelled) break;
                    if (scanner.isAlive(h)) {
                        s.alive.add(h);
                        s.log("存活: " + h);
                    }
                    s.scannedHosts++;
                }
                s.log("存活主机 " + s.alive.size() + " / " + targets.size());
                if (s.alive.isEmpty()) { finish(s, "DONE"); return; }
                s.step = "PORT_SCANNING";
                targets = new ArrayList<>(s.alive);
            }

            int idx = 0;
            int base = 0;
            for (String h : targets) {
                if (s.cancelled) break;
                idx++;
                List<Integer> ports = s.hostPorts.getOrDefault(h, Collections.emptyList());
                s.log("(" + idx + "/" + targets.size() + ") 扫描 " + h + " 的 " + ports.size() + " 个端口");
                final int offset = base;
                scanner.scanHost(h, ports,
                        f -> {
                            bannerProbe.applyPortGuess(f);
                            s.ports.add(f);
                        },
                        (scanned, total) -> s.scannedPorts = offset + scanned,
                        () -> s.cancelled);
                base += ports.size();
                s.scannedPorts = base;
                if (!"range".equals(s.mode)) s.scannedHosts++;
                s.log(h + " 完成，累计开放端口 " + s.ports.size() + " 个");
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

    /** 本机快速路径：系统已给出监听端口，直接构造结果并识别指纹 */
    private void fastLocalScan(DiscoverSession s) {
        s.step = "PROBING";
        String host = s.hosts.get(0);
        List<Integer> ports = s.hostPorts.getOrDefault(host, Collections.emptyList());
        Map<Integer, Map<String, Object>> byPort = new LinkedHashMap<>();
        for (Map<String, Object> m : s.localListeners) {
            Object p = m.get("port");
            if (p instanceof Number) byPort.putIfAbsent(((Number) p).intValue(), m);
        }

        for (Integer port : ports) {
            if (s.cancelled) break;
            PortFinding f = new PortFinding(host, port, 0);
            Map<String, Object> meta = byPort.get(port);
            if (meta != null) {
                Object proc = meta.get("process");
                if (proc != null) f.process = String.valueOf(proc);
            }
            bannerProbe.applyPortGuess(f);
            s.ports.add(f);
        }
        s.scannedPorts = s.totalPorts;
        s.scannedHosts = 1;
        s.log("本机监听端口已载入 " + s.ports.size() + " 个，开始识别服务");
        finish(s, s.cancelled ? "CANCELLED" : "DONE");

        if (!s.cancelled) {
            List<java.util.concurrent.Future<?>> fs = new ArrayList<>();
            for (PortFinding f : new ArrayList<>(s.ports)) {
                if (s.cancelled) break;
                fs.add(probePool.submit(() -> bannerProbe.probe(f)));
            }
            int n = 0;
            for (java.util.concurrent.Future<?> f : fs) {
                try {
                    f.get(5, java.util.concurrent.TimeUnit.SECONDS);
                    n++;
                } catch (Exception ignored) {
                    // 单个端口识别超时不影响其它端口
                }
            }
            s.step = "READY";
            s.log("服务识别完成，共处理 " + n + " 个端口");
        }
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

    private static int totalPorts(DiscoverSession s) {
        int n = 0;
        for (List<Integer> p : s.hostPorts.values()) n += p == null ? 0 : p.size();
        return n;
    }

    private static String normalize(String mode) {
        String m = mode == null ? "ip" : mode.trim().toLowerCase();
        switch (m) {
            case "preset":
            case "local":
            case "range":
            case "ip":
                return m;
            default:
                return "ip";
        }
    }

    private static List<Integer> resolvePorts(DiscoverRequest req) {
        String policy = req.portPolicy == null ? "full" : req.portPolicy.trim().toLowerCase();
        switch (policy) {
            case "top100": return TOP100;
            case "common": return COMMON;
            case "custom":
                // 自定义端口为空时退回常用端口，避免会话直接创建失败
                return req.customPorts == null || req.customPorts.isEmpty()
                        ? COMMON : sanitize(req.customPorts);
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
        }
    }
}
