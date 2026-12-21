package com.omni.framework.ext.zprobe.pipeline;

import com.omni.framework.ext.zprobe.model.AuthResult;
import com.omni.framework.ext.zprobe.model.ServiceFingerprint;

/**
 * L3 补照：L1 探针已经在同一次握手里取到了 EHLO/CAPABILITY/CAPA/FEAT 等字段，
 * 因此这里直接做「逻辑补全」，不再建立第二次连接——减少一次网络往返与审计噪声。
 */
public final class L3Executor {

    private final FastPathExecutor fastPath;

    public L3Executor(FastPathExecutor fastPath) {
        this.fastPath = fastPath;
    }

    public AuthResult execute(ServiceFingerprint fp) {
        return fastPath.execute(fp);
    }
}
