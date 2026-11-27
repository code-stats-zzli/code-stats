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

    /** 发送二进制响应：输出完整 HTTP 头(含 Content-Length)+body，并标记已提交。下载端点必须用此方法。 */
    void sendBytes(byte[] data) throws IOException;

    /** 发送流式二进制响应：输出完整 HTTP 头后按流写入（大文件不占内存）。 */
    void sendStream(InputStream input, long contentLength) throws IOException;

    OutputStream getRawOutputStream();

    boolean isCommitted();

    // ==================== SSE / 流式（两套 API 并存，语义一致）====================

    /**
     * 开启流式响应（SSE）：按当前 contentType 写出 HTTP 头 + Transfer-Encoding: chunked 并立即提交。
     * 之后用 writeSse / writeStream 写数据，结束时调用 endStream 发送结束块。
     */
    void beginStream();

    /** 开启流式响应并指定 contentType（兼容旧调用方），语义与无参 beginStream 一致。 */
    void beginStream(String contentType) throws IOException;

    /** 发送一个 SSE 事件（event 名可为 null），按 chunked 协议分帧，立即 flush。 */
    void writeSse(String eventName, String data);

    /** 写出一段流式文本并立即 flush；非 SSE 流式（如纯文本推送）使用。 */
    void writeStream(String text) throws IOException;

    /** 结束流式响应（发送 chunked 结束块并 flush），幂等。 */
    void endStream();
}
