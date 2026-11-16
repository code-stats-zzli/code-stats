package com.omni.business.face.service;

final class SourceUtils {

    private SourceUtils() {}

    /**
     * 剥离 // 行注释、/* *\/ 块注释、字符串/字符/模板字符串字面量、正则字面量（用空格替换，保持位置）。
     * 用于在 cleaned 版本上做定位；注释和字符串内容都变成空格，位置对齐。
     */
    static String stripCommentsAndStrings(String src) {
        if (src == null || src.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(src.length());
        int i = 0, len = src.length();

        while (i < len) {
            char c = src.charAt(i);

            if (c == '/' && i + 1 < len && src.charAt(i + 1) == '/') {
                while (i < len && src.charAt(i) != '\n') { sb.append(' '); i++; }
                continue;
            }
            if (c == '/' && i + 1 < len && src.charAt(i + 1) == '*') {
                sb.append("  "); i += 2;
                while (i + 1 < len && !(src.charAt(i) == '*' && src.charAt(i + 1) == '/')) {
                    sb.append(src.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                if (i + 1 < len) { sb.append("  "); i += 2; }
                continue;
            }
            if (c == '/' && isRegexStart(sb)) {
                sb.append('/'); i++;
                boolean inClass = false;
                while (i < len) {
                    char ch = src.charAt(i);
                    if (ch == '\\' && i + 1 < len) { sb.append("  "); i += 2; continue; }
                    if (ch == '[') inClass = true;
                    else if (ch == ']') inClass = false;
                    else if (ch == '/' && !inClass) { sb.append('/'); i++; break; }
                    else if (ch == '\n') { break; }
                    sb.append(' ');
                    i++;
                }
                while (i < len && Character.isLetter(src.charAt(i))) {
                    sb.append(src.charAt(i));
                    i++;
                }
                continue;
            }
            if (c == '"') {
                sb.append(' '); i++;
                while (i < len) {
                    char ch = src.charAt(i);
                    if (ch == '\\' && i + 1 < len) { sb.append("  "); i += 2; }
                    else if (ch == '"') { sb.append(' '); i++; break; }
                    else { sb.append(ch == '\n' ? '\n' : ' '); i++; }
                }
                continue;
            }
            if (c == '\'') {
                sb.append(' '); i++;
                while (i < len) {
                    char ch = src.charAt(i);
                    if (ch == '\\' && i + 1 < len) { sb.append("  "); i += 2; }
                    else if (ch == '\'') { sb.append(' '); i++; break; }
                    else { sb.append(ch == '\n' ? '\n' : ' '); i++; }
                }
                continue;
            }
            if (c == '`') {
                sb.append(' '); i++;
                while (i < len) {
                    char ch = src.charAt(i);
                    if (ch == '\\' && i + 1 < len) { sb.append("  "); i += 2; }
                    else if (ch == '`') { sb.append(' '); i++; break; }
                    else { sb.append(ch == '\n' ? '\n' : ' '); i++; }
                }
                continue;
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /** 从 openPos（指向 {）开始，找匹配的 }，找不到返回 -1 */
    static int findMatching(String src, int openPos) {
        int depth = 0;
        for (int i = openPos; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    /**
     * ★ 新增：字符串感知的注释删除。
     * 与 stripCommentsAndStrings 的区别：
     *   - 注释直接删除（不留空格）
     *   - 字符串 / 字符 / 模板字符串内容保留
     * 用于骨架输出的最终清理（避免把源码注释带到方法级骨架里）。
     */
    static String removeComments(String src) {
        if (src == null || src.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(src.length());
        int i = 0, len = src.length();
        while (i < len) {
            char c = src.charAt(i);

            // // 行注释 → 删除
            if (c == '/' && i + 1 < len && src.charAt(i + 1) == '/') {
                while (i < len && src.charAt(i) != '\n') i++;
                continue;
            }
            // /* */ 块注释 → 删除
            if (c == '/' && i + 1 < len && src.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < len && !(src.charAt(i) == '*' && src.charAt(i + 1) == '/')) i++;
                if (i + 1 < len) i += 2;
                continue;
            }
            // 字符串 / 字符 / 模板字符串 → 保留
            if (c == '"' || c == '\'' || c == '`') {
                char quote = c;
                sb.append(c); i++;
                while (i < len) {
                    char ch = src.charAt(i);
                    if (ch == '\\' && i + 1 < len) {
                        sb.append(ch).append(src.charAt(i + 1));
                        i += 2;
                        continue;
                    }
                    if (ch == quote) { sb.append(ch); i++; break; }
                    sb.append(ch); i++;
                }
                continue;
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    // ---------------- 内部：判断 / 是否为正则起始 ----------------

    private static boolean isRegexStart(StringBuilder sb) {
        int i = sb.length() - 1;
        while (i >= 0 && Character.isWhitespace(sb.charAt(i))) i--;
        if (i < 0) return true;

        char c = sb.charAt(i);
        if (c == ')' || c == ']' || c == '}') return false;
        if (c == '"' || c == '\'' || c == '`') return false;
        if (Character.isDigit(c)) return false;

        if (Character.isLetterOrDigit(c) || c == '_' || c == '$') {
            int end = i + 1;
            int start = i;
            while (start > 0) {
                char p = sb.charAt(start - 1);
                if (Character.isLetterOrDigit(p) || p == '_' || p == '$') start--;
                else break;
            }
            String word = sb.substring(start, end);
            switch (word) {
                case "return": case "typeof": case "instanceof":
                case "in":     case "of":     case "case":
                case "delete": case "void":   case "throw":
                case "new":    case "do":     case "else":
                case "yield":  case "await":
                    return true;
                default:
                    return false;
            }
        }
        return true;
    }
}