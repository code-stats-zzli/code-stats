package com.omni.business.assistance.discover.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次资产发现会话的完整状态。
 *
 * <p>步骤（step）：CREATED → RESOLVED → PORT_SCANNING → PROBING → READY，
 * 任一步可进入 FAILED / CANCELLED。前端轮询 status 即可渲染整条链路的进度。</p>
 */
public class DiscoverSession {

    public String id = "";
    public String mode = "";
    public String target = "";
    public String name = "";

    public volatile String step = "CREATED";
    /** PENDING / RUNNING / DONE / FAILED / CANCELLED */
    public volatile String state = "PENDING";

    public volatile int totalHosts;
    public volatile int aliveHosts;
    public volatile int scannedHosts;
    public volatile int totalPorts;
    public volatile int scannedPorts;

    public volatile long startedAt = System.currentTimeMillis();
    public volatile long finishedAt;
    public volatile String error = "";
    public volatile boolean cancelled;

    /** 解析出的 IP 列表 */
    public final List<String> hosts = Collections.synchronizedList(new ArrayList<>());
    /** 每台主机要扫的端口（多预置目标 / 多主机时各自独立） */
    public final Map<String, List<Integer>> hostPorts = Collections.synchronizedMap(new LinkedHashMap<>());
    /** 存活 IP 列表（网段两阶段扫描的中间结果） */
    public final List<String> alive = Collections.synchronizedList(new ArrayList<>());
    /** 已发现的开放端口 */
    public final List<PortFinding> ports = Collections.synchronizedList(new ArrayList<>());
    /** 过程日志，前端原样展示 */
    public final List<String> logs = Collections.synchronizedList(new ArrayList<>());

    /** 本机扫描模式：直接采用系统监听端口，无需盲目全端口探测 */
    public volatile boolean localMode;
    public volatile boolean localFast;
    /** os / scan，说明端口来源 */
    public volatile String localSource = "";
    /** 本机监听端口快照（仅展示用） */
    public final List<Map<String, Object>> localListeners = Collections.synchronizedList(new ArrayList<>());

    public void log(String msg) {
        if (msg == null) return;
        long t = System.currentTimeMillis() - startedAt;
        logs.add("[" + (t / 1000.0) + "s] " + msg);
        if (logs.size() > 600) logs.remove(0);
    }

    public int openPortCount() {
        return ports.size();
    }
}
