package com.omni.framework.ext.zprobe.fingerprint;

import com.omni.framework.ext.zprobe.conn.ProbeConnection;
import com.omni.framework.ext.zprobe.model.ProbeKind;

import java.io.IOException;

/** 一个协议的最小识别探针：只确认「是什么」，绝不登录。 */
public interface ProtocolProbe {

    String protocol();

    ProbeKind kind();

    int defaultPort();

    ProbeMatch match(ProbeConnection conn) throws IOException;
}
