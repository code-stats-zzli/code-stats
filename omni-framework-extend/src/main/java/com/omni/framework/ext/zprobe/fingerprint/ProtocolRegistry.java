package com.omni.framework.ext.zprobe.fingerprint;

import com.omni.framework.ext.zprobe.model.Evidence;
import com.omni.framework.ext.zprobe.model.ProbeKind;
import com.omni.framework.ext.zprobe.model.ServiceFingerprint;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 协议探针注册表：按优先级逐个尝试，命中即停。
 * 顺序原则：专用协议在前，HTTP 在最后（ES/Kibana 都长像 HTTP）。
 */
public final class ProtocolRegistry {

    private final List<ProtocolProbe> probes = new ArrayList<>();

    public ProtocolRegistry() {
        // 数据库 / 缓存
        add(new DatabaseProbes.RedisProbe());
        add(new DatabaseProbes.MariaDbProbe());
        add(new DatabaseProbes.MysqlProbe());
        add(new DatabaseProbes.PostgresProbe());
        add(new DatabaseProbes.MongoProbe());
        // 远程 / 目录 / 邮件
        add(new BannerProbes.SshProbe());
        add(new MessageProbes.LdapProbe());
        add(new BannerProbes.FtpProbe());   // FTP 与 SMTP 都回 220，必须先判 FTP
        add(new BannerProbes.SmtpProbe());
        add(new BannerProbes.ImapProbe());
        add(new BannerProbes.Pop3Probe());
        add(new BannerProbes.TelnetProbe());
        add(new BannerProbes.MemcachedProbe());
        // 消息
        add(new MessageProbes.RabbitMqProbe());
        add(new MessageProbes.KafkaProbe());
        add(new MessageProbes.MqttProbe());
        // Web（专用在前，通用在后）
        add(new WebProbes.ElasticsearchProbe());
        add(new WebProbes.HttpProbe());
    }

    public void add(ProtocolProbe probe) {
        probes.add(probe);
    }

    public List<ProtocolProbe> probes() {
        return List.copyOf(probes);
    }

    /** 命中即停；全不中返回 null，由管线走端口先验/UNKNOWN 兜底。 */
    public ServiceFingerprint identify(String host, int port, ProbeConnectionFactory factory,
                                       int timeoutMs, List<Evidence> trace) throws IOException {
        return identify(host, port, factory, timeoutMs, trace, null);
    }

    /**
     * 带首选协议的识别：preferred 非空时只跑该协议对应的探针（用于 WEB 探测加速，
     * 避免 18 个探针串行等待超时）。找不到对应探针时回退全量识别。
     */
    public ServiceFingerprint identify(String host, int port, ProbeConnectionFactory factory,
                                       int timeoutMs, List<Evidence> trace, String preferred) throws IOException {
        List<ProtocolProbe> selected = probes;
        if (preferred != null && !preferred.trim().isEmpty()) {
            String want = preferred.trim().toLowerCase();
            List<ProtocolProbe> matched = new ArrayList<>();
            for (ProtocolProbe probe : probes) {
                if (want.equals(probe.protocol()) || ("https".equals(want) && "http".equals(probe.protocol()))) {
                    matched.add(probe);
                }
            }
            if (!matched.isEmpty()) selected = matched;
        }
        for (ProtocolProbe probe : selected) {
            ProbeMatch match;
            try (var conn = factory.open(host, port)) {
                match = probe.match(conn);
            }
            if (match != null && match.matched()) {
                List<Evidence> evidence = new ArrayList<>(trace);
                evidence.add(Evidence.of("L1", "probe:" + probe.protocol() + "-handshake",
                        "协议探针命中 " + probe.protocol() + " → " + match.implementation(),
                        match.evidence()));
                double confidence = match.version() == null || match.version().isBlank() ? 0.85 : 0.95;
                return new ServiceFingerprint(probe.protocol(), match.implementation(), match.version(),
                        confidence, probe.kind(), match.raw(), evidence);
            }
            String miss = "未命中 " + probe.protocol();
            if (trace.stream().noneMatch(e -> miss.equals(e.summary()))) {
                trace.add(Evidence.of("L1", "probe:" + probe.protocol(), miss, ""));
            }
        }
        return null;
    }

    public static ServiceFingerprint portPrior(String host, int port, String serviceType,
                                               double confidence, List<Evidence> trace) {
        List<Evidence> evidence = new ArrayList<>(trace);
        evidence.add(Evidence.of("L1", "catalog:port",
                "仅端口先验命中 " + serviceType + "（未验证）", "port=" + port));
        return new ServiceFingerprint(serviceType, serviceType + "(port " + port + ")", null,
                Math.min(confidence, 0.55), ProbeKind.PORT_PRIOR, Map.of(), evidence);
    }
}
