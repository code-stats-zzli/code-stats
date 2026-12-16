package com.omni.framework.zprobe.mucp;

import com.omni.framework.mucp.error.MucpException;
import com.omni.framework.mucp.probe.Probe;
import com.omni.framework.mucp.probe.ProbeRequest;
import com.omni.framework.mucp.probe.ProbeVerdict;
import com.omni.framework.mucp.resolver.EndpointFacts;
import com.omni.framework.zprobe.model.AuthMode;
import com.omni.framework.zprobe.model.Evidence;
import com.omni.framework.zprobe.model.ZenithResult;
import com.omni.framework.zprobe.pipeline.ZenithPipeline;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 把 zprobe 五层管线包装成 MUCP 的 {@link Probe}：order=60，夹在被动 banner(10) 与
 * 连接器自述(200) 之间，让主动握手证据参与 EndpointFacts 的归属合并。
 *
 * <p>精细认证机制（SCRAM/CAS/MFA）不在 ProbeVerdict 模型里，写入 evidence 与 capability，
 * 不篡改 MUCP 模型，也不丢信息。</p>
 */
public final class ZprobeProbe implements Probe {

    private final ZenithPipeline pipeline;

    public ZprobeProbe(ZenithPipeline pipeline) {
        this.pipeline = pipeline;
    }

    @Override public String id() { return "zprobe"; }
    @Override public int order() { return 60; }

    @Override
    public boolean supports(ProbeRequest request) {
        EndpointFacts facts = request.facts();
        // MUCP mock 模式不联网：zprobe 交给 mock 的 TcpFingerprintProbe
        return !request.mock() && facts != null && facts.getHost() != null && facts.getPort() != null;
    }

    @Override
    public ProbeVerdict probe(ProbeRequest request) throws MucpException {
        EndpointFacts facts = request.facts();
        ZenithResult result = pipeline.run(facts.getHost() + ":" + facts.getPort());
        Map<String, Object> mapped = MucpMapper.preview(result);
        ProbeVerdict verdict = new ProbeVerdict();
        verdict.setProbeId((String) mapped.get("probeId"));
        verdict.setConnectorId((String) mapped.get("connectorId"));
        verdict.setSystemKey((String) mapped.get("systemKey"));
        verdict.setVersion((String) mapped.get("version"));
        verdict.setProtocol((String) mapped.get("protocol"));
        verdict.setConfidence((Integer) mapped.get("confidence"));
        verdict.setNeedsCredential((Boolean) mapped.get("needsCredential"));
        verdict.setEvidence((String) mapped.get("evidence"));
        for (String capability : (java.util.List<String>) mapped.get("capabilities")) {
            verdict.capability(capability);
        }
        return verdict;
    }
}
