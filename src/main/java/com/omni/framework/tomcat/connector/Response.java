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
    private boolean streamEnded = false;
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
    public boolean isCommitted() {
        return committed;
    }

    @Override
    public OutputStream getRawOutputStream() {
        return output;
    }

    @Override
    public void send() throws Exception {
        if (committed) return;
        byte[] bodyBytes = serializeBody();
        writeHeaders(statusCode, statusMessage, contentType, bodyBytes.length, false);
        if (bodyBytes.length > 0) {
            output.write(bodyBytes);
        }
        output.flush();
    }

    /** 把 responseBody 序列化为字节：JSON/String 原样写，其余交给 MessageConverters */
    private byte[] serializeBody() throws Exception {
        if (responseBody == null) return new byte[0];
        if (responseBody instanceof String) {
            String str = (String) responseBody;
            String trimmed = str.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                return str.getBytes(StandardCharsets.UTF_8);
            }
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        MessageConverters.writeToResponse(responseBody, baos, contentType);
        return baos.toByteArray();
    }

    @Override
    public void sendRedirect(String location) throws Exception {
        setStatus(302, "Found");
        setHeader("Location", location);
        send();
    }

    // ==================== 统一底层：输出响应头 ====================

    /**
     * 输出 HTTP 响应头（状态行 + Content-Type + Content-Length / Transfer-Encoding + 自定义头），并标记 committed。
     *
     * @param chunked true = Transfer-Encoding: chunked（流式，无 Content-Length）；false = 固定 Content-Length
     */
    private void writeHeaders(int status, String message, String type, long contentLength, boolean chunked) throws IOException {
        if (committed) return;
        this.statusCode = status;
        this.statusMessage = message;
        if (type != null && !type.isEmpty()) this.contentType = type;

        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(status).append(' ').append(message).append("\r\n");
        sb.append("Content-Type: ").append(contentType).append("\r\n");
        if (chunked) {
            sb.append("Transfer-Encoding: chunked\r\n");
        } else if (contentLength >= 0) {
            sb.append("Content-Length: ").append(contentLength).append("\r\n");
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            sb.append(entry.getKey()).append(": ").append(entry.getValue()).append("\r\n");
        }
        sb.append("\r\n");
        output.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        output.flush();
        committed = true;
    }

    // ==================== 二进制下载 ====================

    @Override
    public void sendStatic(InputStream inputStream, String contentType, long contentLength) throws IOException {
        if (committed) return;
        writeHeaders(200, "OK", contentType, contentLength, false);
        try (InputStream in = inputStream) {
            in.transferTo(output);
        }
        output.flush();
    }

    @Override
    public void sendBytes(byte[] data) throws IOException {
        if (committed) return;
        byte[] body = data == null ? new byte[0] : data;
        writeHeaders(200, "OK", contentType, body.length, false);
        output.write(body);
        output.flush();
    }

    @Override
    public void sendStream(InputStream input, long contentLength) throws IOException {
        if (committed) return;
        writeHeaders(200, "OK", contentType, contentLength, false);
        try (InputStream in = input) {
            in.transferTo(output);
        }
        output.flush();
    }

    // ==================== SSE / 流式 ====================

    /**
     * 开启 chunked 流式响应（SSE）：立即写出响应头并标记 committed。
     * 之后通过 {@link #writeSse(String, String)} / {@link #writeStream(String)} 写事件，
     * 结束时必须调用 {@link #endStream()} 发送 chunked 结束块。
     */
    @Override
    public void beginStream() {
        if (committed) return;
        try {
            writeHeaders(200, "OK", contentType, -1, true);
            streamEnded = false;
        } catch (IOException ignore) {
            // 客户端已断开，忽略
        }
    }

    /** 带 contentType 的开启流式响应（兼容另一套调用），语义与无参一致 */
    @Override
    public void beginStream(String type) throws IOException {
        if (type != null && !type.isEmpty()) this.contentType = type;
        beginStream();
    }

    /** 发送一个 SSE 事件（beginStream 之后调用），按 chunked 协议分帧 */
    @Override
    public void writeSse(String eventName, String data) {
        if (!committed) return;
        try {
            StringBuilder sb = new StringBuilder();
            if (eventName != null && !eventName.isEmpty()) {
                sb.append("event: ").append(eventName).append("\r\n");
            }
            if (data == null) data = "";
            for (String line : data.replace("\r\n", "\n").split("\n", -1)) {
                sb.append("data: ").append(line).append("\r\n");
            }
            sb.append("\r\n");
            writeChunk(sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignore) {
            // 客户端已断开，忽略
        }
    }

    /** 写出一段原始流式文本（不带 SSE data: 前缀），按 chunked 协议分帧并 flush */
    @Override
    public void writeStream(String text) throws IOException {
        if (!committed || text == null) return;
        try {
            writeChunk(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignore) {
            // 客户端已断开，忽略
        }
    }

    /** 发送 chunked 结束块（0\r\n\r\n），幂等；重复调用不会污染响应 */
    @Override
    public void endStream() {
        if (!committed || streamEnded) return;
        try {
            output.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            output.flush();
            streamEnded = true;
        } catch (Exception ignore) {
            // 客户端已断开，忽略
        }
    }

    /** 按 HTTP/1.1 chunked 协议写一个数据块 */
    private void writeChunk(byte[] data) throws IOException {
        if (data.length == 0) return;
        output.write((Integer.toHexString(data.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
        output.write(data);
        output.write("\r\n".getBytes(StandardCharsets.US_ASCII));
        output.flush();
    }
}
