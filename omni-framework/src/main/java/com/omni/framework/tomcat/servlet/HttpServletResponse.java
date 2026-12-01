package com.omni.framework.tomcat.servlet;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public interface HttpServletResponse extends ServletResponse {
    // 重定向
    void sendRedirect(String location) throws Exception;

    // 状态码常量（可选）
    int SC_OK = 200;
    int SC_NOT_FOUND = 404;
    int SC_INTERNAL_SERVER_ERROR = 500;

    void sendStatic(InputStream fis, String contentType, long length) throws IOException;

    OutputStream getRawOutputStream();

    boolean isCommitted();

    /** 直接写出字节响应体（对应 codestats 原版 Response.sendBytes） */
    default void sendBytes(byte[] data) throws IOException {
        OutputStream out = getRawOutputStream();
        if (out != null && data != null) { out.write(data); out.flush(); }
    }

    /** 直接写出流响应体（对应 codestats 原版 Response.sendStream） */
    default void sendStream(InputStream input, long contentLength) throws IOException {
        OutputStream out = getRawOutputStream();
        if (out != null && input != null) { input.transferTo(out); out.flush(); }
    }

    /** 开启 chunked/SSE 流式响应 */
    default void beginStream() throws IOException { /* 由实现类覆盖 */ }
    default void beginStream(String type) throws IOException { beginStream(); }

    /** 写一个 SSE 事件 */
    default void writeSse(String eventName, String data) { /* 由实现类覆盖 */ }

    /** 写出一段原始流式文本 */
    default void writeStream(String text) { /* 由实现类覆盖 */ }

    /** 结束流式响应 */
    default void endStream() { /* 由实现类覆盖 */ }
    // ... 可继续添加
}