package com.omni.business.face.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * JS / TS 方法级骨架提取。
 *
 * 输出合法 JS（每个属性带逗号/冒号）。
 *
 * ★ 本次修复：
 *   - re-export 检测：改为逐行判断，正确识别只有 import/export 的文件（如 vue/index.js）
 *   - const 常量字典（LANG_MAP / DEFAULT_IMPL_MAP 等）只保留前 5 键 + 总数
 *   - template 摘要精简：只留根标签（≤30 字符）+ 行数
 *   - style 摘要精简：只报数量 + 行数，不列选择器
 */
public final class JsSourceExtractor {

    private JsSourceExtractor() {}

    private static final Pattern P_OBJ = Pattern.compile(
            "(?m)^\\s*(?:export\\s+)?(?:default\\s+|const\\s+|let\\s+|var\\s+)?(?:[A-Za-z_$][\\w$]*\\s*)?=\\s*\\{"
    );
    private static final Pattern P_FN = Pattern.compile(
            "(?m)^\\s*(?:export\\s+)?(?:async\\s+)?function\\s+[A-Za-z_$][\\w$]*\\s*\\([^()]*\\)\\s*\\{"
    );
    private static final Pattern P_ARROW = Pattern.compile(
            "(?m)^\\s*(?:export\\s+)?const\\s+[A-Za-z_$][\\w$]*\\s*=\\s*(?:\\([^()]*\\)|[A-Za-z_$][\\w$]*)\\s*=>\\s*\\{"
    );
    private static final Pattern P_CLS = Pattern.compile(
            "(?m)^\\s*(?:export\\s+)?class\\s+[A-Za-z_$][\\w$]*[^{]*\\{"
    );
    private static final Pattern P_IMPORT = Pattern.compile(
            "(?m)^\\s*(?:import\\b[^;\\n]*;|export\\s+(?:\\{[^}]*\\}|\\*)\\s+from\\s+['\"][^'\"]+['\"];)\\s*$"
    );

    // const 变量名提取
    private static final Pattern P_CONST_NAME = Pattern.compile(
            "\\bconst\\s+([A-Za-z_$][\\w$]*)\\s*=");

    public static String extractSkeleton(String source) {
        if (source == null || source.isEmpty()) return "";
        String cleaned = SourceUtils.stripCommentsAndStrings(source);

        // ★ re-export-only 文件跳过（逐行判断）
        if (isReExportOnly(cleaned)) {
            int lines = source.split("\n", -1).length;
            return "// [re-export only] " + lines + " 行 import/export，无实质内容\n";
        }

        StringBuilder out = new StringBuilder();

        // 1) import 段
        Matcher imp = P_IMPORT.matcher(cleaned);
        int lastImportEnd = 0;
        while (imp.find()) {
            out.append(source, imp.start(), imp.end()).append('\n');
            lastImportEnd = imp.end();
        }
        if (lastImportEnd > 0) out.append('\n');

        // 2) 主循环
        int i = lastImportEnd, len = cleaned.length();
        while (i < len) {
            Matcher bestM = null;
            String kind = null;
            int minStart = Integer.MAX_VALUE;

            Matcher m;
            m = P_OBJ.matcher(cleaned); m.region(i, len);
            if (m.find() && m.start() < minStart) { minStart = m.start(); bestM = m; kind = "obj"; }

            m = P_FN.matcher(cleaned); m.region(i, len);
            if (m.find() && m.start() < minStart) { minStart = m.start(); bestM = m; kind = "fn"; }

            m = P_ARROW.matcher(cleaned); m.region(i, len);
            if (m.find() && m.start() < minStart) { minStart = m.start(); bestM = m; kind = "arrow"; }

            m = P_CLS.matcher(cleaned); m.region(i, len);
            if (m.find() && m.start() < minStart) { minStart = m.start(); bestM = m; kind = "cls"; }

            if (bestM == null) break;

            int declStart = bestM.start();
            int braceOpen = bestM.end() - 1;
            int braceClose = SourceUtils.findMatching(cleaned, braceOpen);
            if (braceClose <= braceOpen) { i = declStart + 1; continue; }

            if ("obj".equals(kind)) {
                String bodyOrig = source.substring(braceOpen + 1, braceClose);
                String bodyCleaned = cleaned.substring(braceOpen + 1, braceClose);
                String prefix = source.substring(declStart, braceOpen);
                out.append(source, declStart, braceOpen);
                // ★ const 常量字典精简
                if (isConstDictDecl(prefix)) {
                    out.append(processConstDictOnly(bodyOrig));
                } else {
                    out.append(processObjectBody(bodyOrig, bodyCleaned));
                }
                out.append(";\n\n");
            } else if ("fn".equals(kind) || "arrow".equals(kind)) {
                out.append(source, declStart, braceOpen);
                out.append("{}\n\n");
            } else {
                out.append(source, declStart, braceOpen);
                out.append("{ /* methods */ }\n\n");
            }
            i = braceClose + 1;
        }

        return out.length() > 0 ? out.toString() : source;
    }

    // ============================================================
    // re-export 检测（逐行判断，更稳健）
    // ============================================================

    private static boolean isReExportOnly(String cleaned) {
        String[] lines = cleaned.split("\n", -1);
        boolean hasAny = false;
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty() || t.equals(";")) continue;
            hasAny = true;
            // import ...; / import * as X from '...'; / import { X } from '...';
            if (t.matches("^import\\b.*;?$")) continue;
            // export { X } from '...'; / export * from '...';
            if (t.matches("^export\\s+(?:\\{[^}]*\\}|\\*)\\s+from\\s+['\"][^'\"]+['\"];?$")) continue;
            // export { X };（无 from，纯导出别名）
            if (t.matches("^export\\s+\\{[^}]*\\};?$")) continue;
            // 其他任何内容 → 不是纯 re-export
            return false;
        }
        return hasAny;
    }

    // ============================================================
    // const 常量字典：{ LANG_MAP: { ... }, MESSAGE_TYPES: { ... } }
    // ============================================================

    private static boolean isConstDictDecl(String prefix) {
        if (prefix.contains("export")) return false;
        Matcher m = P_CONST_NAME.matcher(prefix);
        if (!m.find()) return false;
        String name = m.group(1);
        // 全大写 SNAKE_CASE 或含特定后缀
        if (name.matches("[A-Z][A-Z0-9_]*")) return true;
        if (name.matches(".*_(MAP|DICT|CONFIG|TO|LIST|SET|REGISTRY|CACHE)$")) return true;
        return false;
    }

    private static String processConstDictOnly(String bodyOrig) {
        if (bodyOrig == null || bodyOrig.isEmpty()) return "{}";
        List<String> keys = new ArrayList<>();
        int total = 0;
        int i = 0, end = bodyOrig.length();
        while (i < end) {
            while (i < end && (Character.isWhitespace(bodyOrig.charAt(i)) || bodyOrig.charAt(i) == ',')) i++;
            if (i >= end) break;
            int kStart = i;
            char c = bodyOrig.charAt(i);
            String key;
            if (c == '\'' || c == '"') {
                char q = c; i++;
                while (i < end && bodyOrig.charAt(i) != q) i++;
                if (i < end) i++;
                key = bodyOrig.substring(kStart, i);
            } else {
                while (i < end && (Character.isLetterOrDigit(bodyOrig.charAt(i))
                        || bodyOrig.charAt(i) == '_' || bodyOrig.charAt(i) == '$')) i++;
                key = bodyOrig.substring(kStart, i);
            }
            if (key.isEmpty()) { i++; continue; }
            total++;
            if (keys.size() < 5) keys.add(key);
            // 跳值
            int depth = 0;
            while (i < end) {
                char ch = bodyOrig.charAt(i);
                if (ch == '{' || ch == '[' || ch == '(') depth++;
                else if (ch == '}' || ch == ']' || ch == ')') { if (depth == 0) break; depth--; }
                else if (ch == ',' && depth == 0) { i++; break; }
                i++;
            }
        }
        if (total == 0) return "{}";
        String joined = String.join(", ", keys);
        if (total > 5) joined += ", … /* 共 " + total + " 项 */";
        return "{ " + joined + " }";
    }

    // ============================================================
    // 对象字面量处理（输出合法 JS）
    // ============================================================

    private static String processObjectBody(String orig, String cleaned) {
        if (orig == null || orig.isEmpty()) return "{}";
        List<String> entries = new ArrayList<>();

        int i = 0, end = orig.length();
        while (i < end) {
            while (i < end && (Character.isWhitespace(orig.charAt(i)) || orig.charAt(i) == ',')) i++;
            if (i >= end) break;

            int keyStart = i;
            char c0 = orig.charAt(i);
            String key;
            if (c0 == '\'' || c0 == '"') {
                char q = c0; i++;
                while (i < end && orig.charAt(i) != q) i++;
                if (i < end) i++;
                key = orig.substring(keyStart, i);
            } else if (c0 == '[') {
                int depth = 0;
                while (i < end) {
                    char ch = orig.charAt(i);
                    if (ch == '[') depth++;
                    else if (ch == ']') { depth--; if (depth == 0) { i++; break; } }
                    i++;
                }
                key = orig.substring(keyStart, i);
            } else if (c0 == '.') {
                i++;
                while (i < end && orig.charAt(i) != ',' && orig.charAt(i) != '}') i++;
                key = orig.substring(keyStart, i);
            } else {
                while (i < end && (Character.isLetterOrDigit(orig.charAt(i))
                        || orig.charAt(i) == '_' || orig.charAt(i) == '$')) i++;
                key = orig.substring(keyStart, i);
            }
            if (key.isEmpty()) { i++; continue; }

            // 跳过修饰符 async / get / set / static
            while (isModifier(key)) {
                while (i < end && Character.isWhitespace(orig.charAt(i))) i++;
                if (i >= end) { key = ""; break; }
                int ks = i;
                if (orig.charAt(i) == '\'' || orig.charAt(i) == '"') {
                    char q = orig.charAt(i); i++;
                    while (i < end && orig.charAt(i) != q) i++;
                    if (i < end) i++;
                    key = orig.substring(ks, i);
                } else {
                    while (i < end && (Character.isLetterOrDigit(orig.charAt(i))
                            || orig.charAt(i) == '_' || orig.charAt(i) == '$')) i++;
                    key = orig.substring(ks, i);
                }
            }
            if (key.isEmpty()) { i++; continue; }

            while (i < end && Character.isWhitespace(orig.charAt(i))) i++;
            if (i >= end) break;
            char c = orig.charAt(i);

            // 情形 A：方法简写 name(...) {...}
            if (c == '(') {
                int bodyOpen = findFnBodyOpen(orig, i);
                if (bodyOpen < 0) { i++; entries.add(key + "() {}"); continue; }
                int bodyClose = SourceUtils.findMatching(orig, bodyOpen);
                if (bodyClose < 0) bodyClose = end - 1;

                if ("data".equals(key)) {
                    String body = orig.substring(bodyOpen + 1, bodyClose);
                    entries.add(key + "() { return " + extractDataReturn(body) + "; }");
                } else {
                    entries.add(key + "() {}");
                }
                i = bodyClose + 1;
                continue;
            }

            // 情形 B：键值对 name: value
            if (c == ':') {
                i++;
                while (i < end && Character.isWhitespace(orig.charAt(i))) i++;
                if (i >= end) break;
                char vc = orig.charAt(i);

                // B1：字符串值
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
                    entries.add(key + ": " + summarizeStringValue(key, val));
                    while (i < end && (Character.isWhitespace(orig.charAt(i)) || orig.charAt(i) == ',')) i++;
                    continue;
                }

                // B2：函数值
                if (vc == '(' || vc == 'f' || isIdentifierStart(vc)) {
                    int arrowPos = -1;
                    int braceOpenScan = -1;
                    int scanEnd = Math.min(i + 300, end);
                    for (int k = i; k < scanEnd; k++) {
                        char ch = orig.charAt(k);
                        if (ch == '=' && k + 1 < scanEnd && orig.charAt(k + 1) == '>') { arrowPos = k; break; }
                        if (ch == '{') { braceOpenScan = k; break; }
                        if (ch == ',' || ch == '}' || ch == ';') break;
                    }
                    if (arrowPos >= 0) {
                        int bOpen = arrowPos + 2;
                        while (bOpen < end && orig.charAt(bOpen) != '{') bOpen++;
                        if (bOpen < end) {
                            int bClose = SourceUtils.findMatching(orig, bOpen);
                            if (bClose < 0) bClose = end - 1;
                            entries.add(key + ": () => {}");
                            i = bClose + 1;
                            while (i < end && (Character.isWhitespace(orig.charAt(i)) || orig.charAt(i) == ',')) i++;
                            continue;
                        }
                    }
                    if (braceOpenScan >= 0) {
                        int bClose = SourceUtils.findMatching(orig, braceOpenScan);
                        if (bClose < 0) bClose = end - 1;
                        entries.add(key + ": function() {}");
                        i = bClose + 1;
                        while (i < end && (Character.isWhitespace(orig.charAt(i)) || orig.charAt(i) == ',')) i++;
                        continue;
                    }
                }

                // B3：嵌套对象
                if (vc == '{') {
                    int bClose = SourceUtils.findMatching(orig, i);
                    if (bClose < 0) bClose = end - 1;
                    String nested = orig.substring(i + 1, bClose);
                    entries.add(key + ": " + extractNestedKeys(nested));
                    i = bClose + 1;
                    while (i < end && (Character.isWhitespace(orig.charAt(i)) || orig.charAt(i) == ',')) i++;
                    continue;
                }

                // B4：简单值
                int valStart = i;
                int depth = 0;
                while (i < end) {
                    char ch = orig.charAt(i);
                    if (ch == '{' || ch == '[' || ch == '(') depth++;
                    else if (ch == '}' || ch == ']' || ch == ')') { if (depth == 0) break; depth--; }
                    else if (ch == ',' && depth == 0) { i++; break; }
                    i++;
                }
                String valText = orig.substring(valStart, Math.min(i, end)).trim();
                if (valText.isEmpty()) valText = "null";
                else if (valText.length() > 60) valText = valText.substring(0, 60) + "...";
                entries.add(key + ": " + valText);
                continue;
            }

            // 情形 C：简写属性 { name }
            if (c == ',' || c == '}') {
                entries.add(key);
                continue;
            }

            i++;
        }

        if (entries.isEmpty()) return "{}";
        StringBuilder out = new StringBuilder("{\n");
        for (int k = 0; k < entries.size(); k++) {
            out.append("    ").append(entries.get(k));
            if (k < entries.size() - 1) out.append(',');
            out.append('\n');
        }
        out.append("}");
        return out.toString();
    }

    // ============================================================
    // 嵌套对象 → 键名列表
    // ============================================================

    private static String extractNestedKeys(String inner) {
        if (inner == null || inner.isEmpty()) return "{}";
        List<String> keys = new ArrayList<>();
        int i = 0, end = inner.length();
        while (i < end) {
            while (i < end && (Character.isWhitespace(inner.charAt(i)) || inner.charAt(i) == ',')) i++;
            if (i >= end) break;
            int kStart = i;
            char c = inner.charAt(i);
            String key;
            if (c == '\'' || c == '"') {
                char q = c; i++;
                while (i < end && inner.charAt(i) != q) i++;
                if (i < end) i++;
                key = inner.substring(kStart, i);
            } else if (c == '[') {
                int depth = 0;
                while (i < end) {
                    char ch = inner.charAt(i);
                    if (ch == '[') depth++;
                    else if (ch == ']') { depth--; if (depth == 0) { i++; break; } }
                    i++;
                }
                key = inner.substring(kStart, i);
            } else if (c == '.') {
                i++;
                while (i < end && inner.charAt(i) != ',' && inner.charAt(i) != '}') i++;
                key = inner.substring(kStart, i);
            } else {
                while (i < end && (Character.isLetterOrDigit(inner.charAt(i))
                        || inner.charAt(i) == '_' || inner.charAt(i) == '$')) i++;
                key = inner.substring(kStart, i);
            }
            if (key.isEmpty()) { i++; continue; }

            while (isModifier(key)) {
                while (i < end && Character.isWhitespace(inner.charAt(i))) i++;
                if (i >= end) { key = ""; break; }
                int ks = i;
                if (inner.charAt(i) == '\'' || inner.charAt(i) == '"') {
                    char q = inner.charAt(i); i++;
                    while (i < end && inner.charAt(i) != q) i++;
                    if (i < end) i++;
                    key = inner.substring(ks, i);
                } else {
                    while (i < end && (Character.isLetterOrDigit(inner.charAt(i))
                            || inner.charAt(i) == '_' || inner.charAt(i) == '$')) i++;
                    key = inner.substring(ks, i);
                }
            }
            if (key.isEmpty()) { i++; continue; }

            int saveI = i;
            while (i < end && Character.isWhitespace(inner.charAt(i))) i++;
            if (i < end && inner.charAt(i) == '(') {
                keys.add(key + "()");
                int bodyOpen = findFnBodyOpen(inner, i);
                if (bodyOpen >= 0) {
                    int bodyClose = SourceUtils.findMatching(inner, bodyOpen);
                    if (bodyClose > bodyOpen) i = bodyClose + 1;
                }
            } else {
                keys.add(key);
                i = saveI;
            }

            int depth = 0;
            while (i < end) {
                char ch = inner.charAt(i);
                if (ch == '{' || ch == '[' || ch == '(') depth++;
                else if (ch == '}' || ch == ']' || ch == ')') { if (depth == 0) break; depth--; }
                else if (ch == ',' && depth == 0) { i++; break; }
                i++;
            }
        }
        return "{ " + String.join(", ", keys) + " }";
    }

    // ============================================================
    // data() 特判
    // ============================================================

    private static String extractDataReturn(String body) {
        if (body == null || body.isEmpty()) return "{}";
        int retIdx = body.indexOf("return");
        if (retIdx < 0) return "{}";
        int braceOpen = -1;
        for (int k = retIdx; k < body.length(); k++) {
            if (body.charAt(k) == '{') { braceOpen = k; break; }
            if (body.charAt(k) == ';') break;
        }
        if (braceOpen < 0) return "{}";
        int braceClose = SourceUtils.findMatching(body, braceOpen);
        if (braceClose < 0) return "{}";
        return extractNestedKeys(body.substring(braceOpen + 1, braceClose));
    }

    // ============================================================
    // 字符串值摘要（★ 再精简）
    // ============================================================

    private static String summarizeStringValue(String keyName, String val) {
        String lower = keyName.replace("'", "").replace("\"", "").toLowerCase();
        if (lower.equals("template") || lower.equals("html") || lower.equals("render")) {
            String inner = val;
            if (inner.length() > 2) inner = inner.substring(1, inner.length() - 1);
            int lines = inner.split("\n", -1).length;
            int firstTag = inner.indexOf('<');
            if (firstTag >= 0) {
                int endTag = inner.indexOf('>', firstTag);
                if (endTag >= 0) {
                    String rootTag = inner.substring(firstTag, endTag + 1);
                    if (rootTag.length() > 30) rootTag = rootTag.substring(0, 30) + "…";
                    return "`" + rootTag + "` /* ~" + lines + " 行 */";
                }
            }
            return "/* template ~" + lines + " 行 */";
        }
        if (lower.equals("style") || lower.equals("css")) {
            int count = 0;
            Matcher m = Pattern.compile("([^{}]+)\\{").matcher(val);
            while (m.find()) {
                String sel = m.group(1).trim();
                if (sel.isEmpty() || sel.startsWith("@") || sel.startsWith("/*") || sel.startsWith("`")) continue;
                count++;
            }
            int lines = val.split("\n", -1).length;
            if (count == 0) return "/* 空样式 */";
            return "/* " + count + " 个选择器, " + lines + " 行 */";
        }
        if (val.length() > 80) return val.substring(0, 50) + "…" + val.charAt(val.length() - 1);
        return val;
    }

    // ============================================================
    // 工具
    // ============================================================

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

    private static boolean isModifier(String s) {
        return "async".equals(s) || "get".equals(s) || "set".equals(s) || "static".equals(s);
    }
}