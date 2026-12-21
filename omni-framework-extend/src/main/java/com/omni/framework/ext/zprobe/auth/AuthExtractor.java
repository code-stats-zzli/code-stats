package com.omni.framework.ext.zprobe.auth;

import com.omni.framework.ext.zprobe.model.AuthResult;
import com.omni.framework.ext.zprobe.model.ServiceFingerprint;

import java.util.List;

/** 从 L1 握手字段里直接读出认证机制，不发第二次探测。 */
public interface AuthExtractor {

    List<String> protocols();

    AuthResult extract(ServiceFingerprint fp);
}
