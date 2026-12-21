package com.omni.framework.ext.zprobe.fingerprint;

import com.omni.framework.ext.zprobe.conn.HttpResponse;
import com.omni.framework.ext.zprobe.conn.ProbeConnection;
import com.omni.framework.ext.zprobe.model.ProbeKind;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Web 类探针：Elasticsearch 专用在前，通用 HTTP 兜底在后。 */
public final class WebProbes {

    private WebProbes() {}

    /** Elasticsearch：GET / 的 X-Pack / tagline 信号。 */
    public static final class ElasticsearchProbe implements ProtocolProbe {
        @Override public String protocol() { return "elasticsearch"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_READ; }
        @Override public int defaultPort() { return 9200; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            HttpResponse resp = conn.httpGet("/", Map.of());
            String body = resp.body();
            String lower = body.toLowerCase();
            if (!lower.contains("\"tagline\"") && !lower.contains("x-pack")
                    && !lower.contains("you know, for search")) {
                return ProbeMatch.no();
            }
            String version = DatabaseProbes.between(body, "\"number\"", "\"build_flavor\"");
            if (version != null) {
                version = version.replaceAll("[^0-9.]", "");
            }
            boolean xpack = body.contains("X-Pack") || body.contains("xpack");
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("xpack", xpack);
            raw.put("version", version);
            return ProbeMatch.of(true, version == null ? "Elasticsearch" : "Elasticsearch " + version,
                    version, raw, "status=" + resp.status() + " body=" + body);
        }
    }

    /** 通用 HTTP：状态行 + Server 头即视为 http；实现与版本从 Server 解析。 */
    public static final class HttpProbe implements ProtocolProbe {
        @Override public String protocol() { return "http"; }
        @Override public ProbeKind kind() { return ProbeKind.ACTIVE_READ; }
        @Override public int defaultPort() { return 80; }

        @Override
        public ProbeMatch match(ProbeConnection conn) throws IOException {
            HttpResponse resp = conn.httpGet("/", Map.of());
            if (resp.status() < 100 || resp.status() > 599) {
                return ProbeMatch.no();
            }
            String server = resp.header("Server");
            String powered = resp.header("X-Powered-By");
            String implementation = server != null ? server : "http";
            String version = null;
            if (server != null) {
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("([0-9]+\\.[0-9]+(?:\\.[0-9]+)?)").matcher(server);
                if (m.find()) {
                    version = m.group(1);
                }
            }
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("status", resp.status());
            raw.put("server", server);
            raw.put("xPoweredBy", powered);
            raw.put("headers", resp.headers());
            raw.put("body", resp.body());
            return ProbeMatch.of(true, implementation, version, raw,
                    "HTTP " + resp.status() + " Server=" + server + " body=" + resp.body());
        }
    }
}
