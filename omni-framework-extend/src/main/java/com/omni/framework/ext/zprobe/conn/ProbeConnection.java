package com.omni.framework.ext.zprobe.conn;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 探针看到的字节通道。真实 Socket 与离线回放共用同一接口，
 * 因此 L1~L4 的探测逻辑在 live / replay 两种模式下完全一致。
 */
public interface ProbeConnection extends AutoCloseable {

    String host();

    int port();

    void write(byte[] data) throws IOException;

    default void writeLine(String line) throws IOException {
        write((line + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
    }

    /** 读到任意可用字节（超时返回空数组，不抛异常）。 */
    byte[] readSome(long timeoutMs) throws IOException;

    /** 读满 n 字节，不足则超时返回已读到的部分。 */
    byte[] readExactly(int n, long timeoutMs) throws IOException;

    /** 读一行（以 \n 结束），超时返回 null。 */
    String readLine(long timeoutMs) throws IOException;

    HttpResponse httpGet(String path, Map<String, String> headers) throws IOException;

    HttpResponse httpPost(String path, Map<String, String> form) throws IOException;

    @Override
    void close();
}
