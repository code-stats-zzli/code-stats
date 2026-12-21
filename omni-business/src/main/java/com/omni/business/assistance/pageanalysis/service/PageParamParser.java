package com.omni.business.assistance.pageanalysis.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.pageanalysis.model.NameValue;
import com.omni.business.assistance.pageanalysis.model.PageApi;
import com.omni.business.assistance.pageanalysis.model.ParamDetail;
import com.omni.framework.ext.crawler.UrlParam;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 页面分析的参数解析器：URL、JSON、表单、multipart、请求头、Cookie。
 *
 * <p>敏感字段只展示脱敏值；multipart 会按 part 拆出文件名与文件字段名。</p>
 */
public final class PageParamParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern BOUNDARY = Pattern.compile("boundary=(?:\"([^\"]+)\"|([^;]+))", Pattern.CASE_INSENSITIVE);
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?i)(token|secret|password|passwd|authorization|cookie|session|api[-_]?key|access[-_]?key|private[-_]?key)");

    private PageParamParser() {}

    /** 解析 URL 中的 query 与 path 参数 */
    public static void parseUrl(PageApi api, String url) {
        if (api == null || url == null || url.isEmpty()) return;
        try {
            URI uri = URI.create(url);
            String rawQuery = uri.getRawQuery();
            if (rawQuery != null && !rawQuery.isEmpty()) {
                for (String pair : rawQuery.split("&")) {
                    if (pair.isEmpty()) continue;
                    int eq = pair.indexOf('=');
                    String name = eq < 0 ? pair : pair.substring(0, eq);
                    String value = eq < 0 ? "" : pair.substring(eq + 1);
                    try {
                        name = URLDecoder.decode(name, StandardCharsets.UTF_8);
                        value = URLDecoder.decode(value, StandardCharsets.UTF_8);
                    } catch (Exception ignored) {
                    }
                    if (name.isEmpty()) continue;
                    ParamDetail p = new ParamDetail(name, "query", mask(name, value), "URL", "HIGH");
                    p.required = "YES";
                    api.addParam(p);
                }
            }
            String path = uri.getPath();
            if (path != null && !path.isEmpty()) {
                String prev = "";
                for (String seg : path.split("/")) {
                    if (seg.isEmpty()) continue;
                    if ((seg.startsWith("{") && seg.endsWith("}")) || seg.startsWith(":")) {
                        String name = seg.startsWith(":") ? seg.substring(1) : seg.substring(1, seg.length() - 1);
                        ParamDetail p = new ParamDetail(name, "path", seg, "PATH_TEMPLATE", "HIGH");
                        p.required = "YES";
                        api.addParam(p);
                    } else if (isVariableSegment(seg)) {
                        String name = prev.isEmpty() || isVariableSegment(prev) ? "id" : singular(prev);
                        ParamDetail p = new ParamDetail(name, "path", truncate(seg, 80), "PATH_GUESS", "LOW");
                        p.required = "UNKNOWN";
                        api.addParam(p);
                    }
                    if (!isVariableSegment(seg)) prev = seg;
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** 把静态解析得到的 UrlParam 转成 ParamDetail */
    public static void addStaticParams(PageApi api, List<UrlParam> params, String source, String confidence) {
        if (api == null || params == null) return;
        for (UrlParam p : params) {
            if (p == null || p.name == null || p.name.isEmpty()) continue;
            String loc = p.location == null || p.location.isEmpty() ? "query" : p.location;
            ParamDetail d = new ParamDetail(p.name, loc, mask(p.name, p.sample), source, confidence);
            d.required = "UNKNOWN";
            api.addParam(d);
        }
    }

    /** 解析请求体（JSON / urlencoded / multipart） */
    public static void parseBody(PageApi api, String postData, String contentType) {
        if (api == null || postData == null || postData.trim().isEmpty()) return;
        String body = postData.trim();
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);

        if (ct.contains("multipart/form-data") || body.startsWith("--")) {
            parseMultipart(api, postData, contentType);
            return;
        }
        if (ct.contains("json") || body.startsWith("{") || body.startsWith("[")) {
            try {
                JsonNode root = MAPPER.readTree(body);
                collectJson(api, root, "", 0);
                api.postDataRaw = truncate(body, 2000);
            } catch (Exception e) {
                api.postDataRaw = truncate(body, 2000);
            }
            return;
        }
        if (ct.contains("x-www-form-urlencoded") || body.contains("=")) {
            for (String pair : body.split("&")) {
                if (pair.isEmpty() || !pair.contains("=")) continue;
                int eq = pair.indexOf('=');
                try {
                    String name = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                    String value = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                    if (name.isEmpty()) continue;
                    ParamDetail p = new ParamDetail(name, "body", mask(name, value), "FORM", "HIGH");
                    p.required = "UNKNOWN";
                    api.addParam(p);
                } catch (Exception ignored) {
                }
            }
            api.postDataRaw = truncate(body, 2000);
            return;
        }
        api.postDataRaw = truncate(body, 2000);
    }

    /** 解析请求头，并把 Cookie 拆成参数 */
    public static void parseHeaders(PageApi api, Map<String, String> headers) {
        if (api == null || headers == null) return;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            String name = e.getKey();
            if (name == null || name.isEmpty()) continue;
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.equals("host") || lower.equals("content-length") || lower.equals("connection")
                    || lower.equals("accept-encoding")) continue;
            String value = e.getValue() == null ? "" : e.getValue();
            api.headers.add(new NameValue(name, mask(name, value)));
            if (lower.equals("cookie") || lower.equals("set-cookie")) {
                for (String pair : value.split(";")) {
                    int eq = pair.indexOf('=');
                    if (eq <= 0) continue;
                    String cn = pair.substring(0, eq).trim();
                    String cv = pair.substring(eq + 1).trim();
                    if (cn.isEmpty()) continue;
                    ParamDetail p = new ParamDetail(cn, "cookie", mask(cn, cv), "HEADER", "HIGH");
                    p.required = "UNKNOWN";
                    api.addParam(p);
                }
            }
        }
    }

    private static void parseMultipart(PageApi api, String body, String contentType) {
        String boundary = null;
        Matcher m = BOUNDARY.matcher(contentType == null ? "" : contentType);
        if (m.find()) boundary = m.group(1) != null ? m.group(1) : m.group(2);
        if (boundary == null || boundary.trim().isEmpty()) {
            api.postDataRaw = truncate(body, 2000);
            api.addNote("multipart 缺少 boundary，仅保留原始请求体");
            return;
        }
        String[] parts = body.split(Pattern.quote("--" + boundary.trim()));
        int index = 0;
        for (String raw : parts) {
            String part = stripLeadingCrlf(raw);
            if (part.isEmpty() || part.equals("--") || part.startsWith("--")) continue;
            int sep = separatorIndex(part);
            if (sep < 0) continue;
            String head = part.substring(0, sep);
            String value = part.substring(sep).trim();
            String name = null;
            String filename = null;
            String partType = "";
            for (String line : head.split("\\r?\\n")) {
                String lower = line.toLowerCase(Locale.ROOT);
                if (lower.startsWith("content-disposition:")) {
                    name = attr(line, "name");
                    filename = attr(line, "filename");
                } else if (lower.startsWith("content-type:")) {
                    partType = line.substring(line.indexOf(':') + 1).trim();
                }
            }
            if (name == null || name.isEmpty()) continue;
            index++;
            ParamDetail p = new ParamDetail(name, "multipart",
                    filename == null ? truncate(value, 200) : filename,
                    "MULTIPART", "HIGH");
            p.partIndex = index;
            p.required = "UNKNOWN";
            if (filename != null) {
                p.type = "file";
                p.fileName = filename;
                p.contentType = partType;
                p.sample = filename;
            } else {
                p.sample = mask(name, value);
                p.contentType = partType;
            }
            api.addParam(p);
        }
        api.postDataRaw = truncate(body, 2000);
        if (index == 0) api.addNote("multipart 未解析到 part，仅保留原始请求体");
    }

    private static void collectJson(PageApi api, JsonNode node, String prefix, int depth) {
        if (node == null || depth > 6) return;
        if (node.isObject()) {
            Iterator<String> it = node.fieldNames();
            while (it.hasNext()) {
                String field = it.next();
                JsonNode child = node.get(field);
                String full = prefix.isEmpty() ? field : prefix + "." + field;
                if (child != null && (child.isObject() || child.isArray())) {
                    if (child.isArray() && child.size() > 0) collectJson(api, child.get(0), full + "[]", depth + 1);
                    else collectJson(api, child, full, depth + 1);
                } else {
                    String v = child == null || child.isNull() ? "" : child.asText();
                    ParamDetail p = new ParamDetail(full, "body", mask(field, v), "JSON", "HIGH");
                    p.required = "UNKNOWN";
                    api.addParam(p);
                }
            }
        } else if (node.isArray() && node.size() > 0) {
            collectJson(api, node.get(0), prefix + "[]", depth + 1);
        }
    }

    private static boolean isVariableSegment(String s) {
        if (s == null || s.isEmpty()) return false;
        return s.matches("\\d+")
                || s.matches("[0-9a-fA-F-]{16,}")
                || s.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-.*");
    }

    private static String singular(String s) {
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.endsWith("ies") && lower.length() > 3) return s.substring(0, s.length() - 3) + "y";
        if (lower.endsWith("s") && lower.length() > 2 && !lower.endsWith("ss")) return s.substring(0, s.length() - 1);
        return s;
    }

    private static int separatorIndex(String s) {
        int a = s.indexOf("\r\n\r\n");
        int b = s.indexOf("\n\n");
        if (a >= 0 && b >= 0) return Math.min(a + 4, b + 2);
        if (a >= 0) return a + 4;
        if (b >= 0) return b + 2;
        return -1;
    }

    private static String stripLeadingCrlf(String s) {
        if (s == null) return "";
        int start = 0;
        while (start < s.length() && (s.charAt(start) == '\r' || s.charAt(start) == '\n')) start++;
        return s.substring(start);
    }

    private static String attr(String line, String key) {
        Matcher m = Pattern.compile("(?i)\\b" + Pattern.quote(key) + "\\s*=\\s*\"([^\"]*)\"").matcher(line);
        if (m.find()) return m.group(1);
        m = Pattern.compile("(?i)\\b" + Pattern.quote(key) + "\\s*=\\s*([^;]+)").matcher(line);
        return m.find() ? m.group(1).trim() : null;
    }

    private static String mask(String name, String value) {
        if (value == null) return "";
        String v = truncate(value, 200);
        if (name != null && SENSITIVE.matcher(name).find()) {
            if (v.length() <= 8) return "******";
            return v.substring(0, 3) + "****" + v.substring(v.length() - 3);
        }
        return v;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
