package com.omni.framework.ext.zprobe.conn;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 离线回放连接：按交互脚本返回录制字节，全程不联网。
 * 用于 demo 默认展示、回归测试与「结果可复现」基线。
 */
public final class ReplayProbeConnection implements ProbeConnection {

    private final String host;
    private final int port;
    private final List<ReplayExchange> exchanges;
    private final StringBuilder written = new StringBuilder();
    private int cursor = 0;

    public ReplayProbeConnection(String host, int port, List<ReplayExchange> exchanges) {
        this.host = host;
        this.port = port;
        this.exchanges = exchanges == null ? List.of() : exchanges;
    }

    @Override public String host() { return host; }
    @Override public int port() { return port; }

    @Override
    public void write(byte[] data) {
        written.append(new String(data, StandardCharsets.ISO_8859_1));
    }

    @Override
    public byte[] readSome(long timeoutMs) {
        byte[] next = nextResponse();
        return next == null ? new byte[0] : next;
    }

    @Override
    public byte[] readExactly(int n, long timeoutMs) {
        byte[] next = nextResponse();
        if (next == null) {
            return new byte[0];
        }
        if (next.length <= n) {
            return next;
        }
        byte[] cut = new byte[n];
        System.arraycopy(next, 0, cut, 0, n);
        return cut;
    }

    @Override
    public String readLine(long timeoutMs) {
        byte[] next = nextResponse();
        if (next == null) {
            return null;
        }
        String text = new String(next, StandardCharsets.ISO_8859_1);
        int lf = text.indexOf('\n');
        return (lf < 0 ? text : text.substring(0, lf)).replace("\r", "");
    }

    @Override
    public HttpResponse httpGet(String path, Map<String, String> headers) {
        written.append("GET ").append(path).append(" HTTP/1.1\r\n");
        byte[] next = nextResponse();
        return next == null ? HttpResponse.of(0, "") : HttpUtil.parse(next);
    }

    @Override
    public HttpResponse httpPost(String path, Map<String, String> form) {
        written.append("POST ").append(path).append(" HTTP/1.1\r\n");
        byte[] next = nextResponse();
        return next == null ? HttpResponse.of(0, "") : HttpUtil.parse(next);
    }

    /** 找到第一个未消费且写入条件满足的交互；expect 为 null 表示被动响应，直接命中。 */
    private byte[] nextResponse() {
        String w = written.toString();
        for (int i = cursor; i < exchanges.size(); i++) {
            ReplayExchange exchange = exchanges.get(i);
            String expect = exchange.expectWriteContains();
            boolean matched = expect == null || expect.isEmpty()
                    || w.toUpperCase(Locale.ROOT).contains(expect.toUpperCase(Locale.ROOT));
            if (matched) {
                cursor = i + 1;
                return exchange.response();
            }
        }
        return null;
    }

    public List<String> writtenLog() {
        return List.of(written.toString());
    }

    @Override
    public void close() { /* 无资源 */ }

    public static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    public static Map<String, String> form(Object... kv) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), String.valueOf(kv[i + 1]));
        }
        return map;
    }
}
