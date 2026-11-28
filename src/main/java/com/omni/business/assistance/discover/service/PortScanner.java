package com.omni.business.assistance.discover.service;

import com.omni.business.assistance.discover.model.PortFinding;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 主动 TCP 端口扫描器（不需要 SSH，直接对目标 IP 做 connect 探测）。
 *
 * <p>与既有 {@code PortScanService} 的区别：后者是登录主机后执行 netstat 看监听端口，
 * 只能看到已控主机；本类面向任意 IP/网段做主动探测。</p>
 *
 * <p>默认 400 并发、350ms 超时，单 IP 全量 65535 端口约 40-60 秒；
 * 支持逐端口回调与进度回调，可持续取消。</p>
 */
public class PortScanner {

    /** 网段存活探测端口：任一可连即判定主机存活 */
    public static final int[] ALIVE_PORTS = {22, 80, 443, 445, 3389, 8080, 8443, 3306, 6379, 21, 25, 110};

    private final int concurrency;
    private final int timeoutMs;
    private final ExecutorService pool;

    public PortScanner() {
        this(400, 350);
    }

    public PortScanner(int concurrency, int timeoutMs) {
        this.concurrency = Math.max(16, concurrency);
        this.timeoutMs = Math.max(80, timeoutMs);
        this.pool = Executors.newFixedThreadPool(this.concurrency, r -> {
            Thread t = new Thread(r, "port-scan");
            t.setDaemon(true);
            return t;
        });
    }

    public interface Canceller {
        boolean cancelled();
    }

    public interface Progress {
        void update(int scanned, int total);
    }

    /** 网段第一阶段：常见端口任一可连即视为存活 */
    public boolean isAlive(String host) {
        for (int port : ALIVE_PORTS) {
            if (canConnect(host, port, Math.min(timeoutMs, 300))) return true;
        }
        return false;
    }

    /** 扫描单个主机的指定端口，返回全部开放端口 */
    public List<PortFinding> scanHost(String host, List<Integer> ports,
                                      Consumer<PortFinding> onFound,
                                      Progress progress,
                                      Canceller canceller) {
        List<PortFinding> found = Collections.synchronizedList(new ArrayList<>());
        if (host == null || host.isEmpty() || ports == null || ports.isEmpty()) return found;

        int total = ports.size();
        AtomicInteger scanned = new AtomicInteger();
        List<Future<PortFinding>> futures = new ArrayList<>(total);

        for (int port : ports) {
            if (canceller != null && canceller.cancelled()) break;
            final int p = port;
            futures.add(pool.submit(() -> {
                long t0 = System.currentTimeMillis();
                if (!canConnect(host, p, timeoutMs)) return null;
                return new PortFinding(host, p, System.currentTimeMillis() - t0);
            }));
        }

        for (Future<PortFinding> f : futures) {
            if (canceller != null && canceller.cancelled()) break;
            try {
                PortFinding pf = f.get(3, TimeUnit.SECONDS);
                if (pf != null) {
                    found.add(pf);
                    if (onFound != null) onFound.accept(pf);
                }
            } catch (Exception ignored) {
                // 单个端口异常不影响整体扫描
            } finally {
                int done = scanned.incrementAndGet();
                if (progress != null && (done % 200 == 0 || done == total)) {
                    progress.update(done, total);
                }
            }
        }
        if (progress != null) progress.update(Math.min(scanned.get(), total), total);
        return found;
    }

    public boolean canConnect(String host, int port, int timeout) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), timeout);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public void shutdown() {
        pool.shutdownNow();
    }
}
