package com.omni.framework.ext.zprobe.pipeline;

import com.omni.framework.ext.zprobe.fingerprint.ProbeConnectionFactory;
import com.omni.framework.ext.zprobe.model.*;
import com.omni.framework.ext.zprobe.web.WebAuthProbe;

import java.util.LinkedHashMap;
import java.util.Map;

/** L4 执行器：把 WebFingerprint 归一成 AuthResult，恒 bestEffort=true。 */
public final class L4Executor {

    private final WebAuthProbe probe;
    private final boolean deepEnabled;

    public L4Executor(WebAuthProbe probe, boolean deepEnabled) {
        this.probe = probe;
        this.deepEnabled = deepEnabled;
    }

    public AuthResult execute(ServiceFingerprint fp, String host, int port,
                              ProbeConnectionFactory factory) {
        WebFingerprint web = probe.probe(fp, host, port, factory, deepEnabled);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("authSteps", web.authSteps());
        details.put("ssoProvider", web.ssoProvider() == null ? "" : web.ssoProvider());
        // 交互式探测详情（首页 / 登录接口 / 授权方式 / 来源可信度 / 缺失项 / 步骤链）
        if (web.detail() != null) {
            details.put("interactive", web.detail().toMap());
        }
        return new AuthResult(web.mode(), web.credentialType(), web.ssoProvider(),
                details, web.confidence(), true, Clarity.IMPLICIT, web.evidence());
    }
}
