package com.omni.framework.tomcat.connector;

import com.omni.framework.spring.mvc.MessageConverters;
import com.omni.framework.tomcat.servlet.HttpServletResponse;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public class Response implements HttpServletResponse {
    private final OutputStream output;
    private int statusCode = 200;
    private String statusMessage = "OK";
    private Object responseBody;
    private String contentType = "text/html; charset=utf-8";
    private final Map<String, String> headers = new HashMap<>();
    private boolean committed = false;
    private PrintWriter writer;

    public Response(OutputStream output) {
        this.output = output;
    }

    @Override
    public void setContentType(String type) {
        this.contentType = type;
    }

    @Override
    public String getContentType() {
        return contentType;
    }

    @Override
    public void setHeader(String name, String value) {
        headers.put(name, value);
    }

    @Override
    public String getHeader(String name) {
        return headers.get(name);
    }

    @Override
    public OutputStream getOutputStream() {
        return output;
    }

    @Override
    public PrintWriter getWriter() {
        if (writer == null) {
            writer = new PrintWriter(output, true);
        }
        return writer;
    }

    @Override
    public void setStatus(int code, String message) {
        this.statusCode = code;
        this.statusMessage = message;
    }

    @Override
    public void write(String text) {
        this.responseBody = text;
    }

    @Override
    public void setResponseBody(Object obj) {
        this.responseBody = obj;
    }

    @Override
    public void send() throws Exception {
        if (committed) return;

        byte[] bodyBytes;
        if (responseBody != null) {
            if (responseBody instanceof String) {
                String str = (String) responseBody;
                String trimmed = str.trim();
                if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                    bodyBytes = str.getBytes(StandardCharsets.UTF_8);
                } else {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    MessageConverters.writeToResponse(responseBody, baos, contentType);
                    bodyBytes = baos.toByteArray();
                }
            } else {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                MessageConverters.writeToResponse(responseBody, baos, contentType);
                bodyBytes = baos.toByteArray();
            }
        } else {
            bodyBytes = new byte[0];
        }

        // 输出响应头：必须使用 PrintWriter，但绝不能关闭它（否则会关闭底层输出流）
        PrintWriter pw = new PrintWriter(output, true);
        pw.print("HTTP/1.1 " + statusCode + " " + statusMessage + "\r\n");
        pw.print("Content-Type: " + contentType + "\r\n");
        pw.print("Content-Length: " + bodyBytes.length + "\r\n");
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            pw.print(entry.getKey() + ": " + entry.getValue() + "\r\n");
        }
        pw.print("\r\n");
        pw.flush();          // 只刷新，不关闭

        // 输出响应体
        output.write(bodyBytes);
        output.flush();

        committed = true;
    }

    @Override
    public void sendRedirect(String location) throws Exception {
        setStatus(302, "Found");
        setHeader("Location", location);
        send();
    }

    public OutputStream getRawOutputStream() {
        return output;
    }

    /**
     * 开启 SSE 流式响应：写出 HTTP 头（不设置 Content-Length，使用 chunked）、标记 committed。
     * 每个请求一个 socket，请求处理完毕后 socket 关闭即代表流结束，浏览器可正常解析 SSE。
     */
    public void beginStream(String type) throws IOException {
        if (committed) return;
        if (type != null && !type.isEmpty()) this.contentType = type;
        PrintWriter pw = new PrintWriter(new java.io.OutputStreamWriter(output, StandardCharsets.UTF_8), false);
        pw.print("HTTP/1.1 200 OK\r\n");
        pw.print("Content-Type: " + contentType + "\r\n");
        pw.print("Cache-Control: no-cache, no-transform\r\n");
        pw.print("Connection: close\r\n");
        pw.print("X-Accel-Buffering: no\r\n");
        pw.print("\r\n");
        pw.flush();
        committed = true;
    }

    /** 写出一段流式数据（SSE 帧）并立即 flush */
    public void writeStream(String text) throws IOException {
        if (text == null) return;
        output.write(text.getBytes(StandardCharsets.UTF_8));
        output.flush();
    }

    /** 结束流式响应 */
    public void endStream() throws IOException {
        output.flush();
    }

    @Override
    public void sendStatic(InputStream inputStream, String contentType, long contentLength) throws IOException {
        writeHeaders(200, "OK", contentType, contentLength);
        try (InputStream in = inputStream) {
            in.transferTo(output);
        }
        output.flush();
    }

    /**
     * 发送二进制响应（byte[]）：先输出完整 HTTP 响应头，再写 body 并置 committed。
     * 下载端点必须用这个方法，不能只 setHeader + getRawOutputStream().write()——
     * 那样不会输出状态行/Content-Type/Content-Length，客户端按 HTTP 解析会直接断开连接。
     */
    public void sendBytes(byte[] data) throws IOException {
        if (committed) return;
        byte[] body = data == null ? new byte[0] : data;
        writeHeaders(200, "OK", contentType, body.length);
        output.write(body);
        output.flush();
    }

    /**
     * 发送流式二进制响应：输出完整响应头后按流写入（大文件不占内存）。
     */
    public void sendStream(InputStream inputStream, long contentLength) throws IOException {
        if (committed) return;
        writeHeaders(200, "OK", contentType, contentLength);
        try (InputStream in = inputStream) {
            in.transferTo(output);
        }
        output.flush();
    }

    /** 输出响应头（状态行 + Content-Type + Content-Length + 自定义头），并标记 committed */
    private void writeHeaders(int status, String message, String type, long contentLength) throws IOException {
        if (committed) return;
        this.statusCode = status;
        this.statusMessage = message;
        if (type != null && !type.isEmpty()) this.contentType = type;

        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(status).append(' ').append(message).append("\r\n");
        sb.append("Content-Type: ").append(this.contentType).append("\r\n");
        if (contentLength >= 0) sb.append("Content-Length: ").append(contentLength).append("\r\n");
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            sb.append(entry.getKey()).append(": ").append(entry.getValue()).append("\r\n");
        }
        sb.append("\r\n");
        output.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        committed = true;
    }

    public boolean isCommitted() {
        return committed;
    }
}