package com.omni.framework.ext.zprobe.conn;

/** 一段录制好的字节交互：当累积写入包含 expect 时，下一次读返回 response。 */
public record ReplayExchange(String expectWriteContains, byte[] response) {

    public static ReplayExchange passive(byte[] response) {
        return new ReplayExchange(null, response);
    }

    public static ReplayExchange on(String written, byte[] response) {
        return new ReplayExchange(written, response);
    }
}
