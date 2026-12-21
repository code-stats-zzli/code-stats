package com.omni.framework.ext.zprobe.replay;

import com.omni.framework.ext.zprobe.conn.ProbeConnection;
import com.omni.framework.ext.zprobe.conn.ReplayProbeConnection;
import com.omni.framework.ext.zprobe.fingerprint.ProbeConnectionFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 按 host:port 查回放样本；未登记的端点返回空交互（安全，不会联网）。 */
public final class ReplayConnectionFactory implements ProbeConnectionFactory {

    private final Map<String, ReplaySample> samples = new LinkedHashMap<>();

    public ReplayConnectionFactory(List<ReplaySample> catalog) {
        if (catalog != null) {
            catalog.forEach(s -> samples.put(s.endpoint(), s));
        }
    }

    public ReplaySample sample(String target) {
        String key = target;
        int slash = key.indexOf('/');
        if (slash > 0) {
            key = key.substring(0, slash);
        }
        key = key.replace("http://", "").replace("https://", "");
        return samples.get(key);
    }

    public Map<String, ReplaySample> all() {
        return Map.copyOf(samples);
    }

    @Override
    public ProbeConnection open(String host, int port) {
        ReplaySample sample = samples.get(host + ":" + port);
        return new ReplayProbeConnection(host, port,
                sample == null ? List.of() : sample.exchanges());
    }
}
