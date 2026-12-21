package com.omni.framework.ext.zprobe.mucp;

import com.omni.framework.ext.mucp.error.MucpException;
import com.omni.framework.ext.mucp.probe.Probe;
import com.omni.framework.ext.mucp.probe.ProbeEngine;
import com.omni.framework.ext.mucp.probe.ProbeRequest;
import com.omni.framework.ext.mucp.probe.ProbeVerdict;
import com.omni.framework.ext.zprobe.pipeline.ZenithPipeline;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 可直接替换 MUCP DefaultProbeEngine 的实现：主结论来自 zprobe 五层管线，
 * 其它已注册 Probe 的结论按置信度合并进来（不丢 MUCP 原有能力）。
 */
public final class ZprobeProbeEngine implements ProbeEngine {

    private final ZprobeProbe primary;
    private final List<Probe> extras = new CopyOnWriteArrayList<>();

    public ZprobeProbeEngine(ZenithPipeline pipeline) {
        this.primary = new ZprobeProbe(pipeline);
    }

    @Override
    public void register(Probe probe) {
        if (probe != null && probe != primary) {
            extras.add(probe);
        }
    }

    @Override
    public ProbeVerdict probe(ProbeRequest request) throws MucpException {
        ProbeVerdict best = primary.supports(request) ? primary.probe(request) : null;
        for (Probe probe : extras) {
            if (!probe.supports(request)) {
                continue;
            }
            ProbeVerdict verdict = probe.probe(request);
            if (verdict == null) {
                continue;
            }
            if (best == null) {
                best = verdict;
            } else if (verdict.getConfidence() > best.getConfidence()) {
                verdict.merge(best);
                best = verdict;
            } else {
                best.merge(verdict);
            }
        }
        return best;
    }
}
