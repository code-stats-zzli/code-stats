package com.omni.framework.ext.zprobe.conn;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** HTTP 报文解析与回放共用工具。 */
final class HttpUtil {

    private HttpUtil() {}

    static HttpResponse readResponse(ProbeConnection conn, long timeoutMs) throws java.io.IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            byte[] chunk = conn.readSome(500);
            if (chunk.length == 0) {
                break;
            }
            raw.write(chunk);
            if (containsHeaderEnd(raw.toByteArray())) {
                break;
            }
        }
        return parse(raw.toByteArray());
    }

    static HttpResponse parse(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        int sep = text.indexOf("\r\n\r\n");
        if (sep < 0) {
            sep = text.indexOf("\n\n");
        }
        String head = sep < 0 ? text : text.substring(0, sep);
        String body = sep < 0 ? "" : text.substring(sep + 4);
        String[] lines = head.split("\\r?\\n");
        int status = 0;
        Map<String, String> headers = new LinkedHashMap<>();
        for (int i = 0; i < lines.length; i++) {
            if (i == 0) {
                String[] parts = lines[i].trim().split("\\s+");
                if (parts.length >= 2) {
                    try { status = Integer.parseInt(parts[1]); } catch (NumberFormatException ignored) { }
                }
            } else {
                int colon = lines[i].indexOf(':');
                if (colon > 0) {
                    headers.put(lines[i].substring(0, colon).trim(), lines[i].substring(colon + 1).trim());
                }
            }
        }
        return new HttpResponse(status, headers, body);
    }

    private static boolean containsHeaderEnd(byte[] bytes) {
        for (int i = 0; i + 3 < bytes.length; i++) {
            if (bytes[i] == '\r' && bytes[i + 1] == '\n'
                    && bytes[i + 2] == '\r' && bytes[i + 3] == '\n') {
                return true;
            }
        }
        return false;
    }

    static String urlEncode(String value) {
        StringBuilder sb = new StringBuilder();
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.' || c == '~') {
                sb.append((char) c);
            } else {
                sb.append('%').append(String.format("%02X", c));
            }
        }
        return sb.toString();
    }
}
