package com.omni.business.assistance.transfer.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.transfer.model.ParsedRequest;
import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.framework.spring.annotation.Service;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 请求识别导入：把复制到的 curl / HAR / Postman / fetch / JSON / 原始 HTTP 请求
 * 解析成可直接填入「下载配置 / 上传配置 / Web 连接器」的字段补丁。
 *
 * <pre>
 * 支持格式：
 *   1. curl（浏览器 DevTools「Copy as cURL」、Windows ^ 续行、PowerShell ` 续行）
 *   2. HAR（浏览器 Network 面板导出）
 *   3. Postman Collection v2.x（Collection → Export）
 *   4. fetch / Node.js fetch 代码片段
 *   5. JSON 请求描述 {url, method, headers, body}
 *   6. 原始 HTTP 报文（请求行 + 请求头 + 请求体）
 *   7. key=value / header: value 纯文本
 * </pre>
 *
 * <p>解析是纯本地文本处理，不会发起任何网络请求。</p>
 */
@Service
public class RequestImportService {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private static final Pattern URL_PATTERN = Pattern.compile(
            "^([a-zA-Z][a-zA-Z0-9+.-]*://)?([^/?#]+)([^?#]*)(?:\\?([^#]*))?(?:#.*)?$");
    private static final Pattern HTTP_LINE = Pattern.compile(
            "^(GET|POST|PUT|DELETE|PATCH|HEAD|OPTIONS)\\s+(\\S+)\\s+HTTP/", Pattern.CASE_INSENSITIVE);
    private static final Pattern TOKEN_KEY = Pattern.compile(
            "^(?:access[_-]?token|accessToken|token|jwt|auth|authorization|session|sessionid|jsessionid|sid|api[_-]?key|apikey|x-api-key)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern USER_KEY = Pattern.compile(
            "^(?:username|user|account|login[_-]?name|loginName|email)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PASS_KEY = Pattern.compile(
            "^(?:password|passwd|pwd|secret)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern TOKEN_FIELD = Pattern.compile(
            ".*(?:token|jwt|secret|key).*", Pattern.CASE_INSENSITIVE);

    /** 解析入口：返回识别格式、请求列表，以及每个请求对应的三类字段补丁 */
    public Map<String, Object> parse(String text) {
        if (text == null || text.trim().isEmpty()) throw new IllegalArgumentException("粘贴内容为空");
        String t = text.trim();
        List<ParsedRequest> requests;
        String format;

        if (isCurl(t)) {
            requests = parseCurl(t);
            format = "curl";
        } else if (t.startsWith("{") || t.startsWith("[")) {
            JsonNode root;
            try {
                root = MAPPER.readTree(t);
            } catch (Exception e) {
                throw new IllegalArgumentException("JSON 解析失败: " + brief(e));
            }
            if (isHar(root)) {
                requests = parseHar(root);
                format = "HAR";
            } else if (isPostman(root)) {
                requests = parsePostman(root);
                format = "Postman Collection";
            } else {
                requests = parseJsonDescriptor(root);
                format = "JSON";
            }
        } else if (t.contains("fetch(")) {
            requests = parseFetch(t);
            format = "fetch";
        } else if (HTTP_LINE.matcher(t).find()) {
            requests = new ArrayList<>();
            requests.add(parseRawHttp(t));
            format = "HTTP 报文";
        } else {
            requests = parseKeyValue(t);
            format = "key=value";
        }

        if (requests.isEmpty()) throw new IllegalArgumentException("未识别到有效请求");

        List<Map<String, Object>> patches = new ArrayList<>();
        for (ParsedRequest r : requests) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("download", buildConfigPatch(r, "download", requests));
            one.put("upload", buildConfigPatch(r, "upload", requests));
            one.put("connector", buildConnectorPatch(r, requests));
            patches.add(one);
        }

        List<Map<String, Object>> summaries = new ArrayList<>();
        for (ParsedRequest r : requests) summaries.add(r.summary());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.put("format", format);
        out.put("count", requests.size());
        out.put("requests", summaries);
        out.put("patches", patches);
        return out;
    }

    // ==================== 格式识别 ====================

    private static boolean isCurl(String t) {
        return t.regionMatches(true, 0, "curl", 0, 4) || t.regionMatches(true, 0, "curl.exe", 0, 8);
    }

    private static boolean isHar(JsonNode root) {
        return root.path("log").has("entries") && root.path("log").path("entries").isArray();
    }

    private static boolean isPostman(JsonNode root) {
        if (!root.has("item") || !root.path("item").isArray()) return false;
        String schema = root.path("info").path("schema").asText("");
        return schema.isEmpty() || schema.toLowerCase(Locale.ROOT).contains("postman");
    }

    // ==================== curl ====================

    private List<ParsedRequest> parseCurl(String cmd) {
        List<String> tokens = tokenizeShell(cmd);
        ParsedRequest r = new ParsedRequest();
        List<String> dataParts = new ArrayList<>();
        String contentType = null;

        for (int i = 0; i < tokens.size(); i++) {
            String a = tokens.get(i);
            if ("curl".equalsIgnoreCase(a) || "curl.exe".equalsIgnoreCase(a)) continue;

            if (a.startsWith("--url=")) { setUrl(r, a.substring(6)); continue; }
            if (a.equals("--url") && i + 1 < tokens.size()) { setUrl(r, tokens.get(++i)); continue; }
            if (a.startsWith("--request=")) { r.method = a.substring(10).toUpperCase(Locale.ROOT); continue; }
            if ((a.equals("-X") || a.equals("--request")) && i + 1 < tokens.size()) {
                r.method = tokens.get(++i).toUpperCase(Locale.ROOT); continue;
            }
            if (a.startsWith("--header=")) { applyHeaderLine(r, a.substring(9)); continue; }
            if ((a.equals("-H") || a.equals("--header")) && i + 1 < tokens.size()) {
                applyHeaderLine(r, tokens.get(++i)); continue;
            }
            if (a.equals("-A") || a.equals("--user-agent")) {
                if (i + 1 < tokens.size()) applyHeader(r, "User-Agent", tokens.get(++i));
                continue;
            }
            if (a.equals("-b") || a.equals("--cookie")) {
                if (i + 1 < tokens.size()) applyHeader(r, "Cookie", tokens.get(++i));
                continue;
            }
            if (a.startsWith("--cookie=")) { applyHeader(r, "Cookie", a.substring(9)); continue; }

            if ((a.equals("-d") || a.equals("--data") || a.equals("--data-raw")
                    || a.equals("--data-binary") || a.equals("--data-ascii")) && i + 1 < tokens.size()) {
                dataParts.add(tokens.get(++i)); continue;
            }
            for (String prefix : new String[]{"--data-raw=", "--data-binary=", "--data-ascii=", "--data="}) {
                if (a.startsWith(prefix)) { dataParts.add(a.substring(prefix.length())); break; }
            }
            if (a.startsWith("--data-raw=") || a.startsWith("--data-binary=")
                    || a.startsWith("--data-ascii=") || a.startsWith("--data=")) continue;

            if (a.equals("--data-urlencode") && i + 1 < tokens.size()) {
                String v = tokens.get(++i);
                int eq = v.indexOf('=');
                if (eq > 0) ParsedRequest.addParam(r.body, decode(v.substring(0, eq)), decode(v.substring(eq + 1)));
                continue;
            }
            if ((a.equals("-F") || a.equals("--form")) && i + 1 < tokens.size()) {
                parseFormField(r, tokens.get(++i)); continue;
            }
            if ((a.equals("-u") || a.equals("--user")) && i + 1 < tokens.size()) {
                String up = tokens.get(++i);
                int colon = up.indexOf(':');
                r.loginUsername = colon > 0 ? up.substring(0, colon) : up;
                r.loginPassword = colon > 0 ? up.substring(colon + 1) : "";
                r.notes.add("识别到 Basic 认证账号密码，如需换 token 请补充登录地址");
                continue;
            }
            if ((a.equals("-o") || a.equals("--output")) && i + 1 < tokens.size()) {
                String f = tokens.get(++i);
                r.filename = f.substring(Math.max(f.lastIndexOf('/'), f.lastIndexOf('\\')) + 1);
                continue;
            }
            if (a.startsWith("http://") || a.startsWith("https://")) { setUrl(r, a); continue; }
        }

        contentType = findHeader(r, "Content-Type");
        if (!dataParts.isEmpty()) {
            parseBody(r, String.join("&", dataParts), contentType);
            if ("GET".equals(r.method) && r.bodyType.toLowerCase(Locale.ROOT).contains("form")) r.method = "POST";
        }
        r.name = r.url.isEmpty() ? "curl 请求" : r.url;
        finalizeRequest(r);
        List<ParsedRequest> out = new ArrayList<>();
        out.add(r);
        return out;
    }

    /** shell 风格分词：支持单引号、双引号、反斜杠转义，以及 \ / ^ / ` 续行 */
    private static List<String> tokenizeShell(String cmd) {
        String s = cmd.replace("\r\n", "\n").replace('\r', '\n');
        s = s.replaceAll("[\\\\^`][ \\t]*\\n", " ");
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean started = false, inSingle = false, inDouble = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inSingle) {
                if (c == '\'') inSingle = false; else cur.append(c);
            } else if (inDouble) {
                if (c == '"') inDouble = false;
                else if (c == '\\' && i + 1 < s.length()) cur.append(s.charAt(++i));
                else cur.append(c);
            } else if (c == '\'') {
                inSingle = true; started = true;
            } else if (c == '"') {
                inDouble = true; started = true;
            } else if (c == '\\' && i + 1 < s.length()) {
                cur.append(s.charAt(++i)); started = true;
            } else if (Character.isWhitespace(c)) {
                if (started) { out.add(cur.toString()); cur.setLength(0); started = false; }
            } else {
                cur.append(c); started = true;
            }
        }
        if (started) out.add(cur.toString());
        return out;
    }

    private static void parseFormField(ParsedRequest r, String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        String v = raw.trim();
        int eq = v.indexOf('=');
        String name = eq > 0 ? v.substring(0, eq) : v;
        String value = eq > 0 ? v.substring(eq + 1) : "";
        if (value.startsWith("@")) {
            r.fileField = name;
            String path = value.substring(1).split(";")[0].trim();
            r.filename = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
            r.bodyType = "multipart";
        } else {
            ParsedRequest.addParam(r.body, name, decode(value));
            r.bodyType = "form";
        }
    }

    // ==================== HAR ====================

    private List<ParsedRequest> parseHar(JsonNode root) {
        List<ParsedRequest> out = new ArrayList<>();
        JsonNode entries = root.path("log").path("entries");
        for (JsonNode entry : entries) {
            JsonNode req = entry.path("request");
            ParsedRequest r = new ParsedRequest();
            setUrl(r, req.path("url").asText(""));
            r.method = req.path("method").asText("GET").toUpperCase(Locale.ROOT);

            JsonNode headers = req.path("headers");
            if (headers.isArray()) {
                for (JsonNode h : headers) applyHeader(r, h.path("name").asText(""), h.path("value").asText(""));
            }
            JsonNode qs = req.path("queryString");
            if (qs.isArray()) {
                for (JsonNode q : qs) ParsedRequest.addParam(r.query, q.path("name").asText(""), q.path("value").asText(""));
            }
            JsonNode post = req.path("postData");
            if (!post.isMissingNode()) {
                String ct = post.path("mimeType").asText("");
                JsonNode pp = post.path("params");
                if (pp.isArray() && pp.size() > 0) {
                    for (JsonNode p : pp) {
                        if (p.path("fileName").asText("").isEmpty()) {
                            ParsedRequest.addParam(r.body, p.path("name").asText(""), p.path("value").asText(""));
                        } else {
                            r.fileField = p.path("name").asText(r.fileField);
                            r.bodyType = "multipart";
                        }
                    }
                    r.bodyType = ct.toLowerCase(Locale.ROOT).contains("form") ? "form" : r.bodyType;
                } else if (!post.path("text").asText("").isEmpty()) {
                    parseBody(r, post.path("text").asText(""), ct);
                }
            }
            // 响应里的 token 可作为连接器 key 的候选
            String responseText = entry.path("response").path("content").path("text").asText("");
            if (!responseText.isEmpty() && r.token.isEmpty()) {
                String guessed = guessTokenFromResponse(responseText);
                if (guessed != null) {
                    r.token = guessed;
                    r.tokenField = guessTokenField(responseText);
                    r.notes.add("从 HAR 响应中提取到 token，请确认字段路径是否正确");
                }
            }
            r.name = req.path("url").asText("");
            finalizeRequest(r);
            out.add(r);
        }
        return out;
    }

    // ==================== Postman ====================

    private List<ParsedRequest> parsePostman(JsonNode root) {
        List<ParsedRequest> out = new ArrayList<>();
        walkPostman(root.path("item"), out);
        return out;
    }

    private void walkPostman(JsonNode items, List<ParsedRequest> out) {
        if (items == null || !items.isArray()) return;
        for (JsonNode item : items) {
            if (item.has("item")) {
                walkPostman(item.path("item"), out);
                continue;
            }
            JsonNode req = item.path("request");
            if (req.isMissingNode()) continue;
            ParsedRequest r = new ParsedRequest();
            r.name = item.path("name").asText("Postman 请求");

            JsonNode urlNode = req.path("url");
            if (urlNode.isTextual()) {
                setUrl(r, urlNode.asText());
            } else if (urlNode.isObject()) {
                String raw = urlNode.path("raw").asText("");
                if (!raw.isEmpty()) {
                    setUrl(r, raw);
                } else {
                    String host = joinPostmanParts(urlNode.path("host"), ".");
                    String scheme = urlNode.path("protocol").asText("http");
                    String path = joinPostmanParts(urlNode.path("path"), "/");
                    setUrl(r, scheme + "://" + host + (path.startsWith("/") ? path : "/" + path));
                }
                JsonNode q = urlNode.path("query");
                if (q.isArray()) {
                    for (JsonNode x : q) {
                        if (!x.path("disabled").asBoolean(false)) {
                            ParsedRequest.addParam(r.query, x.path("key").asText(""), x.path("value").asText(""));
                        }
                    }
                }
            }

            r.method = req.path("method").asText("GET").toUpperCase(Locale.ROOT);
            JsonNode headers = req.path("header");
            if (headers.isArray()) {
                for (JsonNode h : headers) {
                    if (h.path("disabled").asBoolean(false)) continue;
                    applyHeader(r, h.path("key").asText(""), h.path("value").asText(""));
                }
            }

            JsonNode body = req.path("body");
            if (!body.isMissingNode()) {
                String mode = body.path("mode").asText("");
                if ("raw".equals(mode)) {
                    parseBody(r, body.path("raw").asText(""), findHeader(r, "Content-Type"));
                } else if ("urlencoded".equals(mode) || "formdata".equals(mode)) {
                    JsonNode list = body.path(mode);
                    if (list.isArray()) {
                        for (JsonNode p : list) {
                            if (p.path("disabled").asBoolean(false)) continue;
                            String key = p.path("key").asText("");
                            String type = p.path("type").asText("");
                            if ("file".equals(type)) {
                                r.fileField = key;
                                r.bodyType = "multipart";
                            } else if (!p.path("src").asText("").isEmpty()) {
                                r.fileField = key;
                                r.filename = p.path("src").asText("");
                                r.bodyType = "multipart";
                            } else {
                                ParsedRequest.addParam(r.body, key, p.path("value").asText(""));
                                r.bodyType = "form";
                            }
                        }
                    }
                } else if ("file".equals(mode)) {
                    r.fileField = "file";
                    r.bodyType = "multipart";
                }
            }

            applyPostmanAuth(req.path("auth"), r);
            finalizeRequest(r);
            out.add(r);
        }
    }

    private static String joinPostmanParts(JsonNode node, String sep) {
        if (node == null || !node.isArray()) return "";
        StringBuilder sb = new StringBuilder();
        for (JsonNode n : node) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(n.asText(""));
        }
        return sb.toString();
    }

    private static void applyPostmanAuth(JsonNode auth, ParsedRequest r) {
        if (auth == null || auth.isMissingNode()) return;
        String type = auth.path("type").asText("");
        JsonNode list = auth.path(type);
        if (!list.isArray()) return;
        if ("bearer".equals(type)) {
            for (JsonNode x : list) {
                if ("token".equalsIgnoreCase(x.path("key").asText(""))) {
                    r.tokenPlacement = "header";
                    r.tokenName = "Authorization";
                    r.tokenPrefix = "Bearer ";
                    r.token = x.path("value").asText("");
                }
            }
        } else if ("apikey".equals(type)) {
            String name = "X-Api-Key", value = "";
            for (JsonNode x : list) {
                String k = x.path("key").asText("");
                if ("key".equals(k)) name = x.path("value").asText(name);
                if ("value".equals(k)) value = x.path("value").asText("");
                if ("in".equals(k) && "cookie".equalsIgnoreCase(x.path("value").asText(""))) r.tokenPlacement = "cookie";
            }
            r.tokenName = name;
            r.tokenPrefix = "";
            r.token = value;
        } else if ("basic".equals(type)) {
            for (JsonNode x : list) {
                if ("username".equals(x.path("key").asText(""))) r.loginUsername = x.path("value").asText("");
                if ("password".equals(x.path("key").asText(""))) r.loginPassword = x.path("value").asText("");
            }
        }
    }

    // ==================== fetch ====================

    private List<ParsedRequest> parseFetch(String text) {
        ParsedRequest r = new ParsedRequest();
        Matcher mu = Pattern.compile("fetch\\s*\\(\\s*(['\"`])([^'\"`]+)\\1").matcher(text);
        int urlEnd = 0;
        if (mu.find()) {
            setUrl(r, mu.group(2));
            urlEnd = mu.end();
        }

        int brace = text.indexOf('{', urlEnd);
        String opts = "";
        if (brace >= 0) {
            int end = balancedEnd(text, brace);
            opts = end > brace ? text.substring(brace, end + 1) : text.substring(brace);
        }
        Matcher mm = Pattern.compile("[\"']?method[\"']?\\s*:\\s*[\"']([A-Za-z]+)[\"']").matcher(opts);
        if (mm.find()) r.method = mm.group(1).toUpperCase(Locale.ROOT);

        Matcher mh = Pattern.compile("[\"']?headers[\"']?\\s*:\\s*\\{([^{}]*)\\}").matcher(opts);
        if (mh.find()) {
            Matcher pair = Pattern.compile("[\"']([^\"']+)[\"']\\s*:\\s*[\"']([^\"']*)[\"']").matcher(mh.group(1));
            while (pair.find()) applyHeader(r, pair.group(1), pair.group(2));
        }
        Matcher mb = Pattern.compile("[\"']?body[\"']?\\s*:\\s*(JSON\\.stringify\\s*\\()?").matcher(opts);
        if (mb.find()) {
            int start = mb.end();
            if (start < opts.length()) {
                char c = opts.charAt(start);
                if (c == '{' || c == '[') {
                    int end = balancedEnd(opts, start);
                    parseBody(r, end > start ? opts.substring(start, end + 1) : opts.substring(start), findHeader(r, "Content-Type"));
                } else if (c == '\'' || c == '"' || c == '`') {
                    int end = opts.indexOf(c, start + 1);
                    if (end > start) parseBody(r, opts.substring(start + 1, end), findHeader(r, "Content-Type"));
                }
            }
        }
        r.name = r.url.isEmpty() ? "fetch 请求" : r.url;
        finalizeRequest(r);
        List<ParsedRequest> out = new ArrayList<>();
        out.add(r);
        return out;
    }

    private static int balancedEnd(String s, int start) {
        char open = s.charAt(start);
        char close = open == '{' ? '}' : ']';
        char quote = 0;
        int depth = 0;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
                continue;
            }
            if (c == '\'' || c == '"' || c == '`') { quote = c; continue; }
            if (c == open) depth++;
            else if (c == close) {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    // ==================== 原始 HTTP 报文 ====================

    private ParsedRequest parseRawHttp(String text) {
        ParsedRequest r = new ParsedRequest();
        String[] lines = text.split("\\r?\\n", -1);
        Matcher first = HTTP_LINE.matcher(lines[0].trim());
        if (first.find()) {
            r.method = first.group(1).toUpperCase(Locale.ROOT);
            setUrl(r, first.group(2));
        }
        int i = 1;
        StringBuilder body = new StringBuilder();
        boolean bodyMode = false;
        for (; i < lines.length; i++) {
            String line = lines[i];
            if (!bodyMode && line.trim().isEmpty()) { bodyMode = true; continue; }
            if (bodyMode) { body.append(line).append('\n'); continue; }
            int colon = line.indexOf(':');
            if (colon > 0) applyHeader(r, line.substring(0, colon), line.substring(colon + 1));
        }
        if (r.host.isEmpty()) {
            String host = findHeader(r, "Host");
            if (!host.isEmpty() && r.url.startsWith("/")) setUrl(r, "http://" + host + r.url);
        }
        parseBody(r, body.toString(), findHeader(r, "Content-Type"));
        r.name = r.url.isEmpty() ? "HTTP 请求" : r.url;
        finalizeRequest(r);
        return r;
    }

    // ==================== JSON 描述 / key=value ====================

    private List<ParsedRequest> parseJsonDescriptor(JsonNode root) {
        List<ParsedRequest> out = new ArrayList<>();
        if (root.has("curl") && root.path("curl").isTextual()) {
            out.addAll(parseCurl(root.path("curl").asText()));
            return out;
        }
        JsonNode req = root.has("request") ? root.path("request") : root;
        ParsedRequest r = new ParsedRequest();

        String url = firstText(req, "url", "uri", "address");
        if (!url.isEmpty()) setUrl(r, url);
        r.method = firstText(req, "method", "verb");
        if (r.method.isEmpty()) r.method = "GET";
        r.name = firstText(req, "name");
        if (r.name.isEmpty()) r.name = r.url.isEmpty() ? "JSON 请求" : r.url;

        JsonNode headers = req.path("headers");
        if (headers.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = headers.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                applyHeader(r, e.getKey(), e.getValue().asText(""));
            }
        } else if (headers.isArray()) {
            for (JsonNode h : headers) {
                String n = firstText(h, "name", "key");
                applyHeader(r, n, firstText(h, "value"));
            }
        }

        for (String key : new String[]{"query", "queryString", "params", "parameters"}) {
            JsonNode p = req.path(key);
            if (!p.isArray()) continue;
            for (JsonNode x : p) {
                if (x.isObject()) ParsedRequest.addParam(r.query, firstText(x, "name", "key"), firstText(x, "value"));
                else ParsedRequest.addParam(r.query, key, x.asText(""));
            }
        }
        JsonNode body = req.path("body");
        if (!body.isMissingNode()) {
            if (body.isTextual()) parseBody(r, body.asText(), findHeader(r, "Content-Type"));
            else if (body.isObject()) parseBody(r, body.toString(), findHeader(r, "Content-Type"));
        } else {
            parseBody(r, firstText(req, "data"), findHeader(r, "Content-Type"));
        }
        applyPostmanAuth(req.path("auth"), r);
        finalizeRequest(r);
        out.add(r);
        return out;
    }

    private List<ParsedRequest> parseKeyValue(String text) {
        ParsedRequest r = new ParsedRequest();
        for (String line : text.split("\\r?\\n")) {
            String l = line.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            int eq = l.indexOf('=');
            if (eq > 0) {
                ParsedRequest.addParam(r.body, l.substring(0, eq).trim(), decode(l.substring(eq + 1)));
                r.bodyType = r.bodyType.isEmpty() ? "form" : r.bodyType;
            } else {
                int colon = l.indexOf(':');
                if (colon > 0) applyHeader(r, l.substring(0, colon), l.substring(colon + 1));
            }
        }
        r.name = "key=value";
        finalizeRequest(r);
        List<ParsedRequest> out = new ArrayList<>();
        out.add(r);
        return out;
    }

    private static String firstText(JsonNode node, String... keys) {
        if (node == null) return "";
        for (String k : keys) {
            JsonNode v = node.path(k);
            if (!v.isMissingNode() && !v.isNull()) return v.isValueNode() ? v.asText() : v.toString();
        }
        return "";
    }

    // ==================== 通用字段识别 ====================

    private static void setUrl(ParsedRequest r, String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        String url = raw.trim();
        r.originalUrl = url;
        Matcher m = URL_PATTERN.matcher(url);
        if (!m.matches()) {
            if (url.startsWith("/")) { r.path = url; r.url = url; }
            else r.url = url;
            return;
        }
        String scheme = m.group(1) == null ? "http" : m.group(1).replace("://", "");
        String authority = m.group(2);
        if (authority.contains("@")) authority = authority.substring(authority.lastIndexOf('@') + 1);
        String host = authority;
        int port = 0;
        if (authority.startsWith("[")) {
            int end = authority.indexOf(']');
            if (end > 0) {
                host = authority.substring(0, end + 1);
                if (end + 1 < authority.length() && authority.charAt(end + 1) == ':') {
                    port = parsePort(authority.substring(end + 2));
                }
            }
        } else {
            int colon = authority.lastIndexOf(':');
            if (colon > 0) {
                host = authority.substring(0, colon);
                port = parsePort(authority.substring(colon + 1));
            }
        }
        String path = m.group(3) == null ? "" : m.group(3);
        String qs = m.group(4) == null ? "" : m.group(4);
        r.scheme = scheme;
        r.host = host;
        r.port = port;
        r.path = path;
        r.queryString = qs;
        StringBuilder base = new StringBuilder(scheme).append("://").append(host);
        if (port > 0) base.append(':').append(port);
        base.append(path);
        r.url = base.toString();
        if (!qs.isEmpty()) {
            for (String pair : qs.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) ParsedRequest.addParam(r.query, decode(pair.substring(0, eq)), decode(pair.substring(eq + 1)));
                else if (!pair.isEmpty()) ParsedRequest.addParam(r.query, decode(pair), "");
            }
        }
    }

    private static int parsePort(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    private static void applyHeaderLine(ParsedRequest r, String line) {
        int colon = line.indexOf(':');
        if (colon > 0) applyHeader(r, line.substring(0, colon), line.substring(colon + 1));
    }

    private static void applyHeader(ParsedRequest r, String name, String value) {
        if (name == null || value == null) return;
        String n = name.trim();
        String v = value.trim();
        if (n.isEmpty()) return;
        String lower = n.toLowerCase(Locale.ROOT);
        if ("authorization".equals(lower)) { detectAuth(r, v); return; }
        if ("cookie".equals(lower)) { detectCookies(r, v); return; }
        if (TOKEN_KEY.matcher(n).matches()) {
            r.tokenPlacement = "header";
            r.tokenName = n;
            r.tokenPrefix = "";
            r.token = v;
            return;
        }
        if ("content-type".equals(lower)) {
            String lv = v.toLowerCase(Locale.ROOT);
            r.bodyType = lv.contains("json") ? "json" : lv.contains("form") ? "form"
                    : lv.contains("multipart") ? "multipart" : "raw";
        }
        if ("content-disposition".equals(lower)) {
            Matcher m = Pattern.compile("filename\\*?=(?:UTF-8''|\"?)([^\";]+)", Pattern.CASE_INSENSITIVE).matcher(v);
            if (m.find()) r.filename = decode(m.group(1).trim());
        }
        r.addHeader(n, v);
    }

    private static void detectAuth(ParsedRequest r, String value) {
        r.tokenPlacement = "header";
        r.tokenName = "Authorization";
        String v = value.trim();
        int space = v.indexOf(' ');
        if (space > 0) {
            r.tokenPrefix = v.substring(0, space + 1);
            r.token = v.substring(space + 1).trim();
        } else {
            r.tokenPrefix = "";
            r.token = v;
        }
        if ("Basic ".equalsIgnoreCase(r.tokenPrefix)) {
            try {
                String decoded = new String(java.util.Base64.getDecoder().decode(r.token), StandardCharsets.UTF_8);
                int colon = decoded.indexOf(':');
                if (colon >= 0) {
                    r.loginUsername = decoded.substring(0, colon);
                    r.loginPassword = decoded.substring(colon + 1);
                }
            } catch (Exception ignored) {
            }
            r.notes.add("Authorization 为 Basic 认证，已保留原始 token");
        }
    }

    private static void detectCookies(ParsedRequest r, String cookie) {
        List<String> rest = new ArrayList<>();
        for (String part : cookie.split(";")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            int eq = p.indexOf('=');
            String key = eq > 0 ? p.substring(0, eq).trim() : p;
            String value = eq > 0 ? p.substring(eq + 1).trim() : "";
            if (TOKEN_KEY.matcher(key).matches() && r.token.isEmpty()) {
                r.tokenPlacement = "cookie";
                r.tokenName = key;
                r.tokenPrefix = "";
                r.token = value;
            } else {
                rest.add(p);
            }
        }
        r.otherCookies = String.join("; ", rest);
    }

    private static void parseBody(ParsedRequest r, String raw, String contentType) {
        if (raw == null || raw.trim().isEmpty()) return;
        String text = raw.trim();
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (text.startsWith("{") || text.startsWith("[")) {
            JsonNode node = null;
            try {
                node = MAPPER.readTree(text);
            } catch (Exception ignored) {
                // fetch 代码片段常用 JS 对象字面量（单引号 / 无引号 key），规范化后重试
                try {
                    node = MAPPER.readTree(normalizeJsObject(text));
                } catch (Exception ignored2) {
                }
            }
            if (node != null && node.isObject()) {
                r.bodyType = "json";
                flattenJson(node, r.body);
                return;
            }
        }
        if (!text.isEmpty() && text.contains("=")) {
            r.bodyType = "form";
            for (String pair : text.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) ParsedRequest.addParam(r.body, decode(pair.substring(0, eq)), decode(pair.substring(eq + 1)));
            }
            if (!r.body.isEmpty()) return;
        }
        if (ct.contains("json")) r.bodyType = "json";
        else if (ct.contains("form")) r.bodyType = "form";
        else r.bodyType = "raw";
        r.bodyRaw = text;
    }

    /** JS 对象字面量 → 合法 JSON：单引号换双引号、无引号 key 加引号、去尾逗号 */
    private static String normalizeJsObject(String s) {
        String t = s.replace('\'', '"');
        t = t.replaceAll("([{,]\\s*)([A-Za-z_$][A-Za-z0-9_$]*)\\s*:", "$1\"$2\":");
        t = t.replaceAll(",\\s*([}\\]])", "$1");
        return t;
    }

    private static void flattenJson(JsonNode node, List<TransferConfig.Param> out) {
        Iterator<Map.Entry<String, JsonNode>> it = node.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            JsonNode v = e.getValue();
            String value;
            if (v.isValueNode()) value = v.asText();
            else {
                try { value = MAPPER.writeValueAsString(v); } catch (Exception ex) { value = v.toString(); }
            }
            ParsedRequest.addParam(out, e.getKey(), value);
        }
    }

    private static void finalizeRequest(ParsedRequest r) {
        boolean loginUrl = isLoginUrl(r.originalUrl.isEmpty() ? r.url : r.originalUrl);
        boolean credentials = false;
        for (TransferConfig.Param p : r.body) {
            String n = p.name == null ? "" : p.name.trim();
            if (USER_KEY.matcher(n).matches() && r.loginUsername.isEmpty()) r.loginUsername = p.value;
            if (PASS_KEY.matcher(n).matches() && r.loginPassword.isEmpty()) r.loginPassword = p.value;
        }
        credentials = !r.loginUsername.isEmpty() && !r.loginPassword.isEmpty();
        if (loginUrl || credentials) {
            r.loginRequest = true;
            if (r.loginUrl.isEmpty()) {
                r.loginUrl = r.originalUrl.isEmpty() ? r.url : r.originalUrl;
            }
        }
        for (TransferConfig.Param p : r.body) {
            String n = p.name == null ? "" : p.name.trim();
            String v = p.value == null ? "" : p.value;
            if (TOKEN_FIELD.matcher(n).matches() && !n.toLowerCase(Locale.ROOT).contains("password")) {
                if ("token".equals(r.tokenField) || r.tokenField.isEmpty()) r.tokenField = n;
                if (r.token.isEmpty() && v.length() > 8) {
                    r.token = v;
                    r.notes.add("从请求体字段 " + n + " 提取到 token");
                }
            }
        }
    }

    private static boolean isLoginUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        String u = url.toLowerCase(Locale.ROOT);
        return u.contains("login") || u.contains("signin") || u.contains("sign-in")
                || u.contains("/oauth/") || u.contains("gettoken") || u.contains("sso")
                || (u.contains("auth") && u.contains("token"));
    }

    private static String guessTokenFromResponse(String body) {
        Matcher m = Pattern.compile("\"(token|access_token|accessToken|jwt|key)\"\\s*:\\s*\"([^\"]{6,})\"").matcher(body);
        return m.find() ? m.group(2) : null;
    }

    private static String guessTokenField(String body) {
        Matcher m = Pattern.compile("\"([A-Za-z_]*(?:token|jwt|key)[A-Za-z_]*)\"\\s*:\\s*\"").matcher(body);
        return m.find() ? m.group(1) : "token";
    }

    // ==================== 字段补丁 ====================

    private Map<String, Object> buildConfigPatch(ParsedRequest r, String target, List<ParsedRequest> all) {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean hasQuery = !r.query.isEmpty() || !r.queryString.isEmpty();
        boolean hasBody = !r.body.isEmpty() || !r.bodyRaw.isEmpty();
        // 查询串与请求体同时存在时：查询串保留在 URL，请求体参数放进 params，避免互相覆盖
        String finalUrl = (hasQuery && hasBody && !r.originalUrl.isEmpty()) ? r.originalUrl : r.url;
        List<TransferConfig.Param> finalParams;
        String placement;
        if (hasQuery && !hasBody) {
            finalParams = r.query;
            placement = "query";
        } else {
            finalParams = r.body;
            placement = "body";
        }
        m.put("url", finalUrl);
        m.put("method", r.method);
        m.put("paramPlacement", placement);
        m.put("params", finalParams);
        m.put("headers", headersPatch(r));
        m.put("bodyType", r.bodyType);
        m.put("bodyRaw", r.bodyRaw);
        m.put("filename", r.filename);
        if (!r.token.isEmpty()) {
            m.put("tokenPlacement", r.tokenPlacement);
            m.put("tokenName", r.tokenName);
            m.put("tokenPrefix", r.tokenPrefix);
            m.put("token", r.token);
        }
        Map<String, Object> login = loginPatch(r, all);
        if (login != null) m.putAll(login);
        if ("upload".equals(target) && !r.fileField.isEmpty()) m.put("fileField", r.fileField);
        return m;
    }

    private Map<String, Object> buildConnectorPatch(ParsedRequest r, List<ParsedRequest> all) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ip", r.host.isEmpty() ? "" : r.scheme + "://" + r.host);
        m.put("port", r.port);

        String[] segs = r.path.isEmpty() ? new String[0] : r.path.replaceAll("^/+", "").split("/");
        if (segs.length > 0 && isLoginSegment(segs[segs.length - 1])) {
            StringBuilder addr = new StringBuilder();
            for (int i = 0; i < segs.length - 1; i++) addr.append('/').append(segs[i]);
            m.put("address", addr.toString());
            String login = "/" + segs[segs.length - 1] + (r.queryString.isEmpty() ? "" : "?" + r.queryString);
            m.put("loginUrl", r.originalUrl.isEmpty() ? login : r.originalUrl);
        } else {
            m.put("address", r.path.equals("/") ? "" : r.path);
            Map<String, Object> login = loginPatch(null, all);
            m.put("loginUrl", login == null ? "" : String.valueOf(login.get("loginUrl")));
        }
        Map<String, Object> login = loginPatch(r, all);
        if (login != null) {
            m.put("loginUrl", login.get("loginUrl"));
            m.put("loginUsername", login.get("loginUsername"));
            m.put("loginPassword", login.get("loginPassword"));
        }
        m.put("tokenField", r.tokenField);
        if (!r.token.isEmpty()) {
            m.put("key", r.token);
            m.put("keyName", r.tokenName);
            m.put("keyPlacement", r.tokenPlacement);
            m.put("keyPrefix", r.tokenPrefix);
        }
        m.put("headers", headersPatch(r));
        return m;
    }

    private static boolean isLoginSegment(String s) {
        if (s == null) return false;
        String l = s.toLowerCase(Locale.ROOT);
        return l.contains("login") || l.contains("signin") || l.contains("auth")
                || l.contains("token") || l.contains("sso") || l.contains("oauth");
    }

    private Map<String, Object> loginPatch(ParsedRequest primary, List<ParsedRequest> all) {
        ParsedRequest src = null;
        if (primary != null && primary.loginRequest && !primary.loginUrl.isEmpty()) src = primary;
        if (src == null) {
            for (ParsedRequest p : all) {
                if (p.loginRequest && !p.loginUrl.isEmpty()) { src = p; break; }
            }
        }
        if (src == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("loginUrl", src.loginUrl);
        m.put("loginUsername", src.loginUsername);
        m.put("loginPassword", src.loginPassword);
        m.put("loginTokenField", src.tokenField);
        return m;
    }

    private static List<Map<String, Object>> headersPatch(ParsedRequest r) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (TransferConfig.Param p : r.headers) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("enabled", true);
            h.put("name", p.name);
            h.put("value", p.value);
            out.add(h);
        }
        if (!r.otherCookies.isEmpty()) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("enabled", true);
            h.put("name", "Cookie");
            h.put("value", r.otherCookies);
            out.add(h);
        }
        return out;
    }

    private static String findHeader(ParsedRequest r, String name) {
        for (TransferConfig.Param p : r.headers) {
            if (p.name != null && name.equalsIgnoreCase(p.name.trim())) return p.value;
        }
        return "";
    }

    private static String decode(String s) {
        try { return URLDecoder.decode(s, StandardCharsets.UTF_8.name()); }
        catch (Exception e) { return s; }
    }

    private static String brief(Exception e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) m = e.getClass().getSimpleName();
        return m.length() > 200 ? m.substring(0, 200) : m;
    }
}
