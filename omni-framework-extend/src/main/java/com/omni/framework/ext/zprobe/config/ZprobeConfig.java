package com.omni.framework.ext.zprobe.config;

import com.omni.framework.ext.zprobe.model.ProbeKind;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 探测运行参数：与 Spring 配置属性一一对应，core 模块不依赖 Spring。 */
public final class ZprobeConfig {

    public static final Map<Integer, String> DEFAULT_PORT_PRIOR;
    static {
        Map<Integer, String> m = new LinkedHashMap<>();
        m.put(22, "ssh"); m.put(21, "ftp"); m.put(23, "telnet");
        m.put(25, "smtp"); m.put(143, "imap"); m.put(110, "pop3");
        m.put(80, "http"); m.put(443, "https");
        m.put(3306, "mysql"); m.put(3307, "mariadb"); m.put(5432, "postgresql");
        m.put(6379, "redis"); m.put(27017, "mongodb"); m.put(11211, "memcached");
        m.put(389, "ldap"); m.put(5672, "amqp"); m.put(9092, "kafka");
        m.put(1883, "mqtt"); m.put(9200, "elasticsearch");
        DEFAULT_PORT_PRIOR = Map.copyOf(m);
    }

    private List<String> allow = List.of();
    private int timeoutMs = 3000;
    private boolean deepEnabled = false;
    private boolean browserEnabled = false;
    private boolean live = false;
    private long minIntervalMs = 1000;
    private ProbeKind maxProbeKind = ProbeKind.ACTIVE_READ;
    private Map<Integer, String> portPrior = DEFAULT_PORT_PRIOR;

    public List<String> getAllow() { return allow; }
    public void setAllow(List<String> allow) { this.allow = allow == null ? List.of() : List.copyOf(allow); }
    public int getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(int timeoutMs) { this.timeoutMs = timeoutMs; }
    public boolean isDeepEnabled() { return deepEnabled; }
    public void setDeepEnabled(boolean deepEnabled) { this.deepEnabled = deepEnabled; }
    public boolean isBrowserEnabled() { return browserEnabled; }
    public void setBrowserEnabled(boolean browserEnabled) { this.browserEnabled = browserEnabled; }
    public boolean isLive() { return live; }
    public void setLive(boolean live) { this.live = live; }
    public long getMinIntervalMs() { return minIntervalMs; }
    public void setMinIntervalMs(long minIntervalMs) { this.minIntervalMs = minIntervalMs; }
    public ProbeKind getMaxProbeKind() { return maxProbeKind; }
    public void setMaxProbeKind(ProbeKind maxProbeKind) { this.maxProbeKind = maxProbeKind; }
    public Map<Integer, String> getPortPrior() { return portPrior; }
    public void setPortPrior(Map<Integer, String> portPrior) { this.portPrior = portPrior; }
}
