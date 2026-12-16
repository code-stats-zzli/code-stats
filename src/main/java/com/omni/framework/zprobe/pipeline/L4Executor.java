package com.omni.framework.zprobe.pipeline;

import com.omni.framework.zprobe.fingerprint.ProbeConnectionFactory;
import com.omni.framework.zprobe.model.*;
import com.omni.framework.zprobe.web.WebAuthProbe;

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
        return new AuthResult(web.mode(), web.credentialType(), web.ssoProvider(),
                Map.of("authSteps", web.authSteps(), "ssoProvider",
                        web.ssoProvider() == null ? "" : web.ssoProvider()),
                web.confidence(), true, Clarity.IMPLICIT, web.evidence());
    }
}
