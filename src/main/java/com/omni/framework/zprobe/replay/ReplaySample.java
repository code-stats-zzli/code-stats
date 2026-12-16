package com.omni.framework.zprobe.replay;

import com.omni.framework.zprobe.conn.ReplayExchange;

import java.util.List;

/** 一份可复现的探测场景：目标地址 + 录制字节交互。 */
public record ReplaySample(
        String id,
        String label,
        String category,
        String host,
        int port,
        List<ReplayExchange> exchanges,
        String note) {

    public String endpoint() {
        return host + ":" + port;
    }
}
