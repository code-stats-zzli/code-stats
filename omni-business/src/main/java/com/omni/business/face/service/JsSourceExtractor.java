package com.omni.business.face.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class JsSourceExtractor {

    private JsSourceExtractor() {}

    // ==================== 主入口 ====================
    public static String extractSkeleton(String source) {
        if (source == null || source.isEmpty()) return "";
        String cleaned = SourceUtils.stripCommentsAndStrings(source);

        StringBuilder out = new StringBuilder();
        // 1) import / export ... from ... 原样保留
        Matcher imp = Pattern.compile(
                "(?m)^\\s*(?:import\\b[^;\\n]*;?|export\\s+(?:\\{[^}]*\\}|\\*)\\s+from\\s+['\"][^'\"]+['\"];?)\\s*$"
        ).matcher(cleaned);
        while (imp.find()) out.append(source, imp.start(), imp.end()).append('\n');

        // 2) 遍历所有"顶层"结构
        int i = 0, len = cleaned.length();
        while (i < len) {
            // 2.1 export const X = { ... } / export default { ... } / const X = { ... }
            Matcher objDef = Pattern.compile(
                    "(?m)(?:^|;)\\s*(?:(export\\s+(?:default|const|let|var))\\s+)?([A-Za-z_$][\\w$]*)?\\s*=\\s*\\{"
            ).matcher(cleaned);
            objDef.region(i, len);
            if (objDef.find() && objDef.start() < len) {
                int braceOpen = objDef.end() - 1;
                int braceClose = SourceUtils.findMatching(cleaned, braceOpen);
                if (braceClose > braceOpen) {
                    String objText = source.substring(braceOpen, braceClose + 1);
                    String processed = processObjectLiteral(objText);
                    out.append(source, objDef.start(), braceOpen).append(processed).append(";\n\n");
                    i = braceClose + 1;
                    continue;
                }
            }

            // 2.2 顶层 function f(...) {...}
            Matcher fnDef = Pattern.compile(
                    "(?m)(?:^|;)\\s*(?:export\\s+)?(?:async\\s+)?function\\s+([A-Za-z_$][\\w$]*)\\s*\\([^()]*\\)\\s*\\{"
            ).matcher(cleaned);
            fnDef.region(i, len);
            if (fnDef.find() && fnDef.start() < len) {
                int braceOpen = fnDef.end() - 1;
                int braceClose = SourceUtils.findMatching(cleaned, braceOpen);
                if (braceClose > braceOpen) {
                    out.append(source, fnDef.start(), braceOpen).append("{}\n\n");
                    i = braceClose + 1;
                    continue;
                }
            }

            // 2.3 顶层 const f = () => {...} 或 const f = x => {...}
            Matcher arrow = Pattern.compile(
                    "(?m)(?:^|;)\\s*(?:export\\s+)?const\\s+([A-Za-z_$][\\w$]*)\\s*=\\s*(?:\\([^()]*\\)|[A-Za-z_$][\\w$]*)\\s*=>\\s*\\{"
            ).matcher(cleaned);
            arrow.region(i, len);
            if (arrow.find() && arrow.start() < len) {
                int braceOpen = arrow.end() - 1;
                int braceClose = SourceUtils.findMatching(cleaned, braceOpen);
                if (braceClose > braceOpen) {
                    out.append(source, arrow.start(), braceOpen).append("{}\n\n");
                    i = braceClose + 1;
                    continue;
                }
            }

            // 2.4 class X { ... }
            Matcher clsDef = Pattern.compile(
                    "(?m)(?:^|;)\\s*(?:export\\s+)?class\\s+([A-Za-z_$][\\w$]*)[^{]*\\{"
            ).matcher(cleaned);
            clsDef.region(i, len);
            if (clsDef.find() && clsDef.start() < len) {
                int braceOpen = clsDef.end() - 1;
                int braceClose = SourceUtils.findMatching(cleaned, braceOpen);
                if (braceClose > braceOpen) {
                    out.append(source, clsDef.start(), braceOpen).append("{ /* methods */ }\n\n");
                    i = braceClose + 1;
                    continue;
                }
            }

            i++;
        }
        return out.length() > 0 ? out.toString() : source;
    }

    // ==================== 对象字面量处理 ====================

    /**
     * 输入 "  { a: 1, b() {...}, c: () => {...} }  "
     * 输出骨架版：a、b()、c()
     */
    private static String processObjectLiteral(String orig) {
        if (orig.length() < 2) return orig;
        StringBuilder out = new StringBuilder("{\n");

        int i = 1, end = orig.length() - 1;
        while (i < end) {
            // 跳过空白和逗号
            while (i < end && (Character.isWhitespace(orig.charAt(i)) || orig.charAt(i) == ',')) i++;
            if (i >= end) break;

            // 属性名：identifier / 'string' / "string" / [computed]
            int keyStart = i;
            String key;
            if (orig.charAt(i) == '\'' || orig.charAt(i) == '"') {
                char q = orig.charAt(i);
                i++;
                while (i < end && orig.charAt(i) != q) i++;
                // ★ 修复：kStart → keyStart
                key = orig.substring(keyStart, Math.min(i + 1, end));
                i++;
            } else if (orig.charAt(i) == '[') {
                int depth = 0;
                while (i < end) {
                    char c = orig.charAt(i);
                    if (c == '[') depth++;
                    else if (c == ']') { depth--; if (depth == 0) { i++; break; } }
                    i++;
                }
                key = orig.substring(keyStart, i);
            } else {
                int kEnd = i;
                while (kEnd < end && (Character.isLetterOrDigit(orig.charAt(kEnd))
                        || orig.charAt(kEnd) == '_' || orig.charAt(kEnd) == '$')) kEnd++;
                key = orig.substring(keyStart, kEnd);
                i = kEnd;
            }
            if (key == null || key.isEmpty()) { i++; continue; }

            // 跳过空白
            while (i < end && Character.isWhitespace(orig.charAt(i))) i++;
            char c = i < end ? orig.charAt(i) : 0;

            // 情形 A：方法简写 b() {...} 或 b(a,b) {...}
            if (c == '(') {
                int bodyOpen = findFnBodyOpen(orig, i);
                if (bodyOpen < 0) { out.append("    ").append(key).append("\n"); continue; }
                int bodyClose = SourceUtils.findMatching(orig, bodyOpen);
                if (bodyClose < 0) bodyClose = end - 1;
                out.append("    ").append(key).append("()\n");
                i = bodyClose + 1;
                continue;
            }

            // 情形 B：键值对 a: value
            if (c == ':') {
                i++;
                while (i < end && Character.isWhitespace(orig.charAt(i))) i++;
                char vc = i < end ? orig.charAt(i) : 0;

                // B1: 字符串值（template / style 特殊处理）
                String keyLower = key.replace("'", "").replace("\"", "");
                if (vc == '`' || vc == '\'' || vc == '"') {
                    char quote = vc;
                    int vStart = i;
                    i++;
                    while (i < end) {
                        char ch = orig.charAt(i);
                        if (ch == '\\' && i + 1 < end) { i += 2; continue; }
                        if (ch == quote) { i++; break; }
                        i++;
                    }
                    String val = orig.substring(vStart, Math.min(i, end));
                    String replacement = summarizeStringValue(keyLower, val);
                    out.append("    ").append(key).append(": ").append(replacement).append("\n");
                    while (i < end && (Character.isWhitespace(orig.charAt(i)) || orig.charAt(i) == ',')) i++;
                    continue;
                }

                // B2: 函数值 () => {...} / x => {...} / function() {...}
                if (vc == '(' || vc == 'f' || isIdentifierStart(vc)) {
                    int arrowPos = -1;
                    int scanEnd = Math.min(i + 200, end);
                    for (int k = i; k < scanEnd; k++) {
                        if (orig.startsWith("=>", k)) { arrowPos = k; break; }
                        if (orig.charAt(k) == '{') break;
                        if (orig.charAt(k) == ',' || orig.charAt(k) == '}') break;
                    }
                    if (arrowPos >= 0) {
                        int braceOpen = arrowPos + 2;
                        while (braceOpen < end && orig.charAt(braceOpen) != '{') braceOpen++;
                        if (braceOpen < end) {
                            int braceClose = SourceUtils.findMatching(orig, braceOpen);
                            if (braceClose < 0) braceClose = end - 1;
                            out.append("    ").append(key).append(": () => {}\n");
                            i = braceClose + 1;
                            while (i < end && (Character.isWhitespace(orig.charAt(i)) || orig.charAt(i) == ',')) i++;
                            continue;
                        }
                    }
                }

                // B3: 嵌套对象 { ... } —— 只保键名
                if (vc == '{') {
                    int braceClose = SourceUtils.findMatching(orig, i);
                    if (braceClose < 0) braceClose = end - 1;
                    String nested = orig.substring(i, braceClose + 1);
                    String nestedProcessed = extractKeysOnly(nested);
                    out.append("    ").append(key).append(": ").append(nestedProcessed).append("\n");
                    i = braceClose + 1;
                    while (i < end && (Character.isWhitespace(orig.charAt(i)) || orig.charAt(i) == ',')) i++;
                    continue;
                }

                // B4: 简单值 → 省略值，只留键名
                out.append("    ").append(key).append("\n");
                int depth = 0;
                while (i < end) {
                    char ch = orig.charAt(i);
                    if (ch == '{' || ch == '[' || ch == '(') depth++;
                    else if (ch == '}' || ch == ']' || ch == ')') { if (depth == 0) break; depth--; }
                    else if (ch == ',' && depth == 0) { i++; break; }
                    i++;
                }
                continue;
            }

            i++;
        }
        out.append("  }");
        return out.toString();
    }

    /**
     * 从嵌套对象中只提取顶层键名（去值）。
     * 例：{ totalPages() {...}, pagedFiles() {...}, overview() {...} }
     * →  { totalPages, pagedFiles, overview }
     */
    private static String extractKeysOnly(String objText) {
        if (objText == null || objText.length() < 2) return "{}";
        StringBuilder out = new StringBuilder("{ ");
        int i = 1, end = objText.length() - 1;
        boolean first = true;
        while (i < end) {
            while (i < end && (Character.isWhitespace(objText.charAt(i)) || objText.charAt(i) == ',')) i++;
            if (i >= end) break;
            int kStart = i;
            char c = objText.charAt(i);
            String key;
            if (c == '\'' || c == '"') {
                char q = c;
                i++;
                while (i < end && objText.charAt(i) != q) i++;
                i++;
                key = objText.substring(kStart, Math.min(i, end));
            } else if (c == '[') {
                int depth = 0;
                while (i < end) {
                    char ch = objText.charAt(i);
                    if (ch == '[') depth++;
                    else if (ch == ']') { depth--; if (depth == 0) { i++; break; } }
                    i++;
                }
                key = objText.substring(kStart, i);
            } else {
                while (i < end && (Character.isLetterOrDigit(objText.charAt(i))
                        || objText.charAt(i) == '_' || objText.charAt(i) == '$')) i++;
                key = objText.substring(kStart, i);
            }
            if (key.isEmpty()) { i++; continue; }

            if (!first) out.append(", ");
            out.append(key);
            first = false;

            // 跳过这个键的值（到下一个顶层逗号）
            while (i < end && Character.isWhitespace(objText.charAt(i))) i++;
            if (i < end && objText.charAt(i) == ':') i++;
            int depth = 0;
            while (i < end) {
                char ch = objText.charAt(i);
                if (ch == '{' || ch == '[' || ch == '(') depth++;
                else if (ch == '}' || ch == ']' || ch == ')') {
                    if (depth == 0) break;
                    depth--;
                } else if (ch == ',' && depth == 0) { i++; break; }
                i++;
            }
        }
        out.append(" }");
        return out.toString();
    }

    /**
     * 字符串值摘要：
     *   template: `<section>...200行...</section>` → `<section class="xxx">…` /* ~200 行 HTML
     *   style:    `.a{...}.b{...}`               → /* 选择器: .a, .b */ /* ~100 行 CSS
     */
    private static String summarizeStringValue(String keyName, String val) {
        String lower = keyName.toLowerCase();
        if (lower.equals("template") || lower.equals("html") || lower.equals("render")) {
            String inner = val;
            if (inner.length() > 2) inner = inner.substring(1, inner.length() - 1); // 去引号
            int firstTag = inner.indexOf('<');
            if (firstTag >= 0) {
                int endTag = inner.indexOf('>', firstTag);
                if (endTag >= 0) {
                    String rootTag = inner.substring(firstTag, endTag + 1);
                    int lines = inner.split("\n", -1).length;
                    return "`" + rootTag + "…` /* ~" + lines + " 行 HTML */";
                }
            }
            return "`…` /* 模板已省略 */";
        }
        if (lower.equals("style") || lower.equals("css")) {
            List<String> selectors = new ArrayList<>();
            Matcher m = Pattern.compile("([^{}]+)\\{").matcher(val);
            while (m.find()) {
                String sel = m.group(1).trim();
                if (sel.isEmpty() || sel.startsWith("@") || sel.startsWith("/*")) continue;
                if (sel.length() > 40) sel = sel.substring(0, 40) + "…";
                selectors.add(sel);
                if (selectors.size() >= 15) { selectors.add("…"); break; }
            }
            int lines = val.split("\n", -1).length;
            return "/* 选择器: " + String.join(", ", selectors) + " */ /* ~" + lines + " 行 CSS */";
        }
        // 其他字符串：过长则截断
        if (val.length() > 80) return val.substring(0, 50) + "…" + val.charAt(val.length() - 1);
        return val;
    }

    private static int findFnBodyOpen(String src, int from) {
        int depth = 0;
        for (int i = from; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') {
                depth--;
                if (depth == 0) {
                    for (int k = i + 1; k < src.length(); k++) {
                        char kc = src.charAt(k);
                        if (Character.isWhitespace(kc)) continue;
                        return kc == '{' ? k : -1;
                    }
                    return -1;
                }
            }
        }
        return -1;
    }

    private static boolean isIdentifierStart(char c) {
        return Character.isLetter(c) || c == '_' || c == '$';
    }
}