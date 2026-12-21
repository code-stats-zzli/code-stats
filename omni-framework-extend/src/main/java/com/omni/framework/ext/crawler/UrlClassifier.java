package com.omni.framework.ext.crawler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * URL 分类 / 分组 / 参数解析。
 *
 * <p>把爬取到的任意地址归入页面、接口、表单、脚本、样式、静态资源、文件、
 * WebSocket、外部链接等类别，并按路径模块聚合成分组，供前端分类展示。</p>
 */
public final class UrlClassifier {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> VERSION_WORDS = Set.of("v1", "v2", "v3", "v4", "v5", "v0", "api", "rest");
    private static final Set<String> CONTEXT_WORDS = Set.of("omni", "demo", "web", "app", "www", "portal");

    private UrlClassifier() {}

    // ==================== URL 基础处理 ====================

    public static String normalize(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (s.startsWith("//")) s = "http:" + s;
        if (s.startsWith("javascript:") || s.startsWith("mailto:") || s.startsWith("tel:")
                || s.startsWith("data:") || s.startsWith("blob:") || s.equals("#")) return "";
        s = s.replace(" ", "%20");
        try {
            URI u = URI.create(s);
            if (u.getScheme() == null || u.getHost() == null) return "";
            String scheme = u.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https") && !scheme.equals("ws") && !scheme.equals("wss")) {
                return "";
            }
            String path = u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath();
            String query = u.getRawQuery();
            int port = u.getPort();
            if ((scheme.equals("http") && port == 80) || (scheme.equals("https") && port == 443)) port = -1;
            StringBuilder sb = new StringBuilder(scheme).append("://").append(u.getHost().toLowerCase(Locale.ROOT));
            if (port > 0) sb.append(':').append(port);
            sb.append(path);
            if (query != null && !query.isEmpty()) sb.append('?').append(query);
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static String origin(String url) {
        try {
            URI u = URI.create(url);
            if (u.getHost() == null) return "";
            int port = u.getPort();
            if ((u.getScheme().equals("http") && port == 80) || (u.getScheme().equals("https") && port == 443)) port = -1;
            return u.getScheme() + "://" + u.getHost() + (port > 0 ? ":" + port : "");
        } catch (Exception e) {
            return "";
        }
    }

    public static String path(String url) {
        try {
            String p = URI.create(url).getPath();
            return p == null || p.isEmpty() ? "/" : p;
        } catch (Exception e) {
            return "/";
        }
    }

    public static boolean isApiLike(String url, String method, String source, String contentType) {
        String p = path(url).toLowerCase(Locale.ROOT);
        if ("network".equalsIgnoreCase(source)) return true;
        if (method != null && !method.equalsIgnoreCase("GET")) return true;
        if (contentType != null) {
            String ct = contentType.toLowerCase(Locale.ROOT);
            if (ct.contains("application/json") || ct.contains("application/xml")) return true;
        }
        if (p.contains("/api/") || p.endsWith("/api") || p.contains("/rest/") || p.contains("/graphql")
                || p.contains("/rpc/") || p.contains("/openapi")) return true;
        return p.endsWith(".json") || p.endsWith(".do") || p.endsWith(".action")
                || p.endsWith(".ashx") || p.endsWith(".cgi") || p.endsWith(".jsp")
                || p.endsWith(".php") || p.endsWith(".aspx");
    }

    // ==================== 分类与分组 ====================

    public static DiscoveredUrl build(String rawUrl, String method, String source, String referer) {
        String url = normalize(rawUrl);
        DiscoveredUrl d = new DiscoveredUrl();
        d.url = url;
        d.origin = origin(url);
        d.path = path(url);
        d.method = method == null || method.isEmpty() ? "GET" : method.toUpperCase(Locale.ROOT);
        d.source = source == null ? "LINK" : source;
        d.referer = referer == null ? "" : referer;
        classify(d, null);
        extractAllParams(d, null, null);
        return d;
    }

    /** 依据 URL/方法/来源先分类；拿到响应头后可用 contentType 再精修 */
    public static void classify(DiscoveredUrl d, String contentType) {
        String url = d.url == null ? "" : d.url;
        String p = d.path == null ? path(url) : d.path;
        String lower = p.toLowerCase(Locale.ROOT);
        String scheme = url.startsWith("wss://") || url.startsWith("ws://") ? "ws" : "http";
        String ext = extensionOf(lower);

        if (scheme.equals("ws")) {
            setKind(d, "WS", "实时通信", "实时 · " + safeModule(moduleOf(d.path)));
        } else if (ext.equals("js") || ext.equals("mjs")) {
            setKind(d, "SCRIPT", "脚本", "脚本 · " + originLabel(d.origin));
        } else if (ext.equals("css") || ext.equals("scss") || ext.equals("less")) {
            setKind(d, "STYLE", "样式", "样式 · " + originLabel(d.origin));
        } else if (isAssetExt(ext)) {
            setKind(d, "ASSET", "静态资源", "资源 · " + assetLabel(ext));
        } else if (isFileExt(ext)) {
            setKind(d, "FILE", "文件下载", "文件 · " + ext.toUpperCase(Locale.ROOT));
        } else if ("FORM".equalsIgnoreCase(d.source)) {
            String module = moduleOf(d.path);
            setKind(d, "FORM", "表单", "表单 · " + module);
        } else if (isApiLike(url, d.method, d.source, contentType)) {
            String module = moduleOf(d.path);
            setKind(d, "API", "接口", "接口 · " + module);
        } else if ("EXTERNAL".equalsIgnoreCase(d.source)) {
            setKind(d, "EXTERNAL", "外部链接", "外部 · " + originLabel(d.origin));
        } else {
            setKind(d, "PAGE", "页面", "页面 · " + moduleOf(d.path));
        }
    }

    private static void setKind(DiscoveredUrl d, String kind, String category, String group) {
        d.kind = kind;
        d.category = category;
        d.group = group;
    }

    private static String originLabel(String originUrl) {
        try {
            String host = URI.create(originUrl).getHost();
            return host == null ? "本站" : host;
        } catch (Exception e) {
            return "本站";
        }
    }

    private static String extensionOf(String pathLower) {
        int slash = pathLower.lastIndexOf('/');
        int dot = pathLower.lastIndexOf('.');
        if (dot <= slash || dot < 0) return "";
        String ext = pathLower.substring(dot + 1);
        return ext.length() > 8 ? "" : ext;
    }

    private static boolean isAssetExt(String ext) {
        return switch (ext) {
            case "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "bmp", "avif",
                 "woff", "woff2", "ttf", "otf", "eot",
                 "mp4", "webm", "mp3", "wav", "ogg", "m3u8", "ts" -> true;
            default -> false;
        };
    }

    private static boolean isFileExt(String ext) {
        return switch (ext) {
            case "pdf", "zip", "rar", "7z", "tar", "gz", "doc", "docx", "xls", "xlsx",
                 "ppt", "pptx", "txt", "csv", "apk", "exe", "dmg", "iso" -> true;
            default -> false;
        };
    }

    private static String assetLabel(String ext) {
        return switch (ext) {
            case "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "bmp", "avif" -> "图片";
            case "woff", "woff2", "ttf", "otf", "eot" -> "字体";
            case "mp4", "webm", "m3u8", "ts" -> "视频";
            case "mp3", "wav", "ogg" -> "音频";
            default -> "其它";
        };
    }

    /** 从路径中提取模块名，作为分组依据 */
    public static String moduleOf(String path) {
        if (path == null || path.isEmpty() || path.equals("/")) return "首页";
        String[] segs = path.split("/");
        List<String> clean = new ArrayList<>();
        for (String s : segs) if (!s.isEmpty()) clean.add(s);
        if (clean.isEmpty()) return "首页";

        int apiIdx = -1;
        for (int i = 0; i < clean.size(); i++) {
            if (clean.get(i).equalsIgnoreCase("api")) {
                apiIdx = i;
                break;
            }
        }
        if (apiIdx >= 0) {
            if (apiIdx > 0) {
                String prev = clean.get(apiIdx - 1);
                if (!CONTEXT_WORDS.contains(prev.toLowerCase(Locale.ROOT)) && !isVariable(prev)) {
                    return trimExt(prev);
                }
            }
            for (int i = apiIdx + 1; i < clean.size(); i++) {
                String s = clean.get(i);
                if (VERSION_WORDS.contains(s.toLowerCase(Locale.ROOT)) || isVariable(s)) continue;
                return trimExt(s);
            }
            return "root";
        }
        for (String s : clean) {
            if (isVariable(s)) continue;
            if (CONTEXT_WORDS.contains(s.toLowerCase(Locale.ROOT))) continue;
            return trimExt(s);
        }
        return "首页";
    }

    private static String trimExt(String s) {
        int dot = s.lastIndexOf('.');
        return dot > 0 ? s.substring(0, dot) : s;
    }

    private static boolean isVariable(String s) {
        if (s == null || s.isEmpty()) return true;
        return s.matches("\\d+")
                || s.matches("[0-9a-fA-F]{8,}")
                || s.matches("[0-9a-fA-F-]{16,}")
                || s.startsWith("{") || s.startsWith(":")
                || s.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-.*");
    }

    private static String safeModule(String m) {
        return m == null || m.isEmpty() ? "默认" : m;
    }

    // ==================== 参数解析 ====================

    public static void extractAllParams(DiscoveredUrl d, String postData, String contentType) {
        Set<String> seen = new LinkedHashSet<>();
        d.params.clear();
        for (UrlParam p : queryParams(d.url)) {
            String key = p.location + "|" + p.name;
            if (seen.add(key)) d.params.add(p);
        }
        for (UrlParam p : pathParams(d.path)) {
            String key = p.location + "|" + p.name;
            if (seen.add(key)) d.params.add(p);
        }
        if (postData != null && !postData.isEmpty()) {
            List<UrlParam> body = bodyParams(postData, contentType);
            for (UrlParam p : body) {
                String key = p.location + "|" + p.name;
                if (seen.add(key)) d.params.add(p);
            }
        }
    }

    public static List<UrlParam> queryParams(String url) {
        List<UrlParam> out = new ArrayList<>();
        try {
            String q = URI.create(url).getRawQuery();
            if (q == null || q.isEmpty()) return out;
            for (String pair : q.split("&")) {
                if (pair.isEmpty()) continue;
                int eq = pair.indexOf('=');
                String name = eq < 0 ? pair : pair.substring(0, eq);
                String val = eq < 0 ? "" : pair.substring(eq + 1);
                name = URLDecoder.decode(name, StandardCharsets.UTF_8);
                val = URLDecoder.decode(val, StandardCharsets.UTF_8);
                if (name.isEmpty()) continue;
                out.add(new UrlParam(name, "query", truncate(val, 120)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static List<UrlParam> pathParams(String path) {
        List<UrlParam> out = new ArrayList<>();
        if (path == null) return out;
        String[] segs = path.split("/");
        String prev = "";
        for (String seg : segs) {
            if (seg.isEmpty()) continue;
            if (seg.startsWith("{") && seg.endsWith("}")) {
                out.add(new UrlParam(seg.substring(1, seg.length() - 1), "path", seg));
            } else if (seg.startsWith(":")) {
                out.add(new UrlParam(seg.substring(1), "path", seg));
            } else if (isVariable(seg)) {
                String name = prev.isEmpty() || isVariable(prev) ? "id" : singular(prev);
                out.add(new UrlParam(name, "path", truncate(seg, 60)));
            }
            if (!isVariable(seg)) prev = seg;
        }
        return out;
    }

    private static String singular(String s) {
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.endsWith("ies") && lower.length() > 3) return s.substring(0, s.length() - 3) + "y";
        if (lower.endsWith("s") && lower.length() > 2 && !lower.endsWith("ss")) return s.substring(0, s.length() - 1);
        return s;
    }

    public static List<UrlParam> bodyParams(String body, String contentType) {
        List<UrlParam> out = new ArrayList<>();
        if (body == null) return out;
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        String trimmed = body.trim();
        boolean looksJson = ct.contains("json") || trimmed.startsWith("{") || trimmed.startsWith("[");
        if (looksJson) {
            try {
                JsonNode root = MAPPER.readTree(trimmed);
                if (root != null) collectJson(root, "", out, 0);
            } catch (Exception ignored) {
            }
            return out;
        }
        if (ct.contains("x-www-form-urlencoded") || trimmed.contains("=")) {
            for (String pair : trimmed.split("&")) {
                if (pair.isEmpty() || !pair.contains("=")) continue;
                int eq = pair.indexOf('=');
                try {
                    String name = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                    String val = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                    if (!name.isEmpty()) out.add(new UrlParam(name, "body", truncate(val, 120)));
                } catch (Exception ignored) {
                }
            }
        }
        return out;
    }

    private static void collectJson(JsonNode node, String prefix, List<UrlParam> out, int depth) {
        if (node == null || depth > 2) return;
        if (node.isObject()) {
            Iterator<String> it = node.fieldNames();
            while (it.hasNext()) {
                String name = it.next();
                JsonNode child = node.get(name);
                String full = prefix.isEmpty() ? name : prefix + "." + name;
                if (child != null && (child.isObject() || child.isArray())) {
                    if (child.isArray() && child.size() > 0 && child.get(0).isObject()) {
                        collectJson(child.get(0), full + "[]", out, depth + 1);
                    } else {
                        collectJson(child, full, out, depth + 1);
                    }
                } else {
                    String sample = child == null || child.isNull() ? "" : child.asText();
                    out.add(new UrlParam(full, "body", truncate(sample, 120)));
                }
            }
        } else if (node.isArray() && node.size() > 0 && node.get(0).isObject()) {
            collectJson(node.get(0), prefix + "[]", out, depth + 1);
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
