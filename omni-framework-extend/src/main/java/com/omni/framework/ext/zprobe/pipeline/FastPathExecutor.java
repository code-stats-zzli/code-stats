package com.omni.framework.ext.zprobe.pipeline;

import com.omni.framework.ext.zprobe.auth.AuthExtractor;
import com.omni.framework.ext.zprobe.auth.AuthExtractorRegistry;
import com.omni.framework.ext.zprobe.model.AuthResult;
import com.omni.framework.ext.zprobe.model.ServiceFingerprint;

/** L2 快路径：从 L1 握手字段直接提取认证机制，明确即停。 */
public final class FastPathExecutor {

    private final AuthExtractorRegistry registry;

    public FastPathExecutor(AuthExtractorRegistry registry) {
        this.registry = registry;
    }

    public AuthResult execute(ServiceFingerprint fp) {
        AuthExtractor extractor = registry.find(fp.serviceType());
        if (extractor == null) {
            return AuthResult.unknown("服务 " + fp.serviceType() + " 无对应认证提取器");
        }
        return extractor.extract(fp);
    }
}
