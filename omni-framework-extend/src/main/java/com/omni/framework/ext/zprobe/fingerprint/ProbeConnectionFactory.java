package com.omni.framework.ext.zprobe.fingerprint;

import com.omni.framework.ext.zprobe.conn.ProbeConnection;

import java.io.IOException;

/**
 * 每次探针都拿一条独立连接：探针之间会互相污染字节流，绝不能复用同一条连接。
 * live 与 replay 都实现这个工厂，探测流程对两者无感知。
 */
@FunctionalInterface
public interface ProbeConnectionFactory {
    ProbeConnection open(String host, int port) throws IOException;
}
