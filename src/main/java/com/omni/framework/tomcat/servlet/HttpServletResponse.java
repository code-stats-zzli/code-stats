package com.omni.framework.tomcat.servlet;

import java.io.FileInputStream;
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

    /**
     * 开启流式响应（SSE）：写出响应头并立即提交，不设置 Content-Length。
     * 调用后必须通过 writeStream 分块写出数据，请求结束时连接关闭即代表流结束。
     */
    void beginStream(String contentType) throws IOException;

    /** 写出一段流式数据并立即 flush 到客户端 */
    void writeStream(String text) throws IOException;

    /** 结束流式响应（flush 缓冲区） */
    void endStream() throws IOException;
    // ... 可继续添加
}