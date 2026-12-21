package com.omni.framework.ext.zprobe.conn;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** 真实 TCP 连接：手写字节探针，不引入任何协议驱动。 */
public final class SocketProbeConnection implements ProbeConnection {

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;

    public SocketProbeConnection(String host, int port, int connectTimeoutMs) throws IOException {
        this.socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), connectTimeoutMs);
        socket.setSoTimeout(connectTimeoutMs);
        this.in = socket.getInputStream();
        this.out = socket.getOutputStream();
    }

    @Override public String host() { return socket.getInetAddress().getHostAddress(); }
    @Override public int port() { return socket.getPort(); }

    @Override
    public void write(byte[] data) throws IOException {
        out.write(data);
        out.flush();
    }

    @Override
    public byte[] readSome(long timeoutMs) throws IOException {
        socket.setSoTimeout((int) Math.max(50, timeoutMs));
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        try {
            int n = in.read(chunk);
            if (n > 0) {
                buf.write(chunk, 0, n);
            }
        } catch (SocketTimeoutException ignored) {
            // 服务不主动说话（Redis/MySQL 等）属于正常情况
        }
        return buf.toByteArray();
    }

    @Override
    public byte[] readExactly(int n, long timeoutMs) throws IOException {
        socket.setSoTimeout((int) Math.max(50, timeoutMs));
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        while (buf.size() < n) {
            try {
                byte[] chunk = new byte[n - buf.size()];
                int read = in.read(chunk);
                if (read < 0) {
                    break;
                }
                buf.write(chunk, 0, read);
            } catch (SocketTimeoutException e) {
                break;
            }
        }
        return buf.toByteArray();
    }

    @Override
    public String readLine(long timeoutMs) throws IOException {
        socket.setSoTimeout((int) Math.max(50, timeoutMs));
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try {
            int c;
            while ((c = in.read()) != -1) {
                if (c == '\n') {
                    break;
                }
                buf.write(c);
            }
        } catch (SocketTimeoutException e) {
            return null;
        }
        if (buf.size() == 0) {
            return null;
        }
        return buf.toString(StandardCharsets.ISO_8859_1).replace("\r", "");
    }

    @Override
    public HttpResponse httpGet(String path, Map<String, String> headers) throws IOException {
        return http("GET", path, headers, null);
    }

    @Override
    public HttpResponse httpPost(String path, Map<String, String> form) throws IOException {
        String body = encodeForm(form);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        headers.put("Content-Length", String.valueOf(body.getBytes(StandardCharsets.ISO_8859_1).length));
        return http("POST", path, headers, body);
    }

    private HttpResponse http(String method, String path, Map<String, String> headers, String body)
            throws IOException {
        StringBuilder req = new StringBuilder();
        req.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
        req.append("Host: ").append(host()).append(':').append(port()).append("\r\n");
        req.append("User-Agent: zprobe/0.1\r\n");
        req.append("Connection: close\r\n");
        if (headers != null) {
            headers.forEach((k, v) -> req.append(k).append(": ").append(v).append("\r\n"));
        }
        req.append("\r\n");
        if (body != null) {
            req.append(body);
        }
        write(req.toString().getBytes(StandardCharsets.ISO_8859_1));
        return HttpUtil.readResponse(this, 6000);
    }

    static String encodeForm(Map<String, String> form) {
        if (form == null || form.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        form.forEach((k, v) -> {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(HttpUtil.urlEncode(k)).append('=').append(HttpUtil.urlEncode(v));
        });
        return sb.toString();
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // 幂等关闭
        }
    }
}
