package com.omni.business.face.service;

final class SourceUtils {

    private SourceUtils() {}

    /**
     * 剥离 // 行注释、/* *\/ 块注释、字符串/字符/模板字符串字面量、正则字面量（用空格替换，保持位置）。
     *
     * ★ 修复：正确识别正则字面量 `/[&<>"']/g`，避免内部的 " 和 ' 被误认为字符串起始，
     *        导致 cleaned 与 source 位置错位、findMatching 返回错误位置、骨架化整体失效。
     *
     * 判断是否为正则起始：
     *   前一个有效 token 是 return/typeof/case/... 等关键字 → 是正则
     *   前一个字符是 = ( , : ? & | ! [ { ; + - * % ^ ~ < > 等符号 → 是正则
     *   前一个字符是 ) ] } 或标识符/数字 → 是除法
     */
    static String stripCommentsAndStrings(String src) {
        if (src == null || src.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(src.length());
        int i = 0, len = src.length();

        while (i < len) {
            char c = src.charAt(i);

            // // 行注释
            if (c == '/' && i + 1 < len && src.charAt(i + 1) == '/') {
                while (i < len && src.charAt(i) != '\n') { sb.append(' '); i++; }
                continue;
            }
            // /* */ 块注释
            if (c == '/' && i + 1 < len && src.charAt(i + 1) == '*') {
                sb.append("  "); i += 2;
                while (i + 1 < len && !(src.charAt(i) == '*' && src.charAt(i + 1) == '/')) {
                    sb.append(src.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                if (i + 1 < len) { sb.append("  "); i += 2; }
                continue;
            }
            // ★ 正则字面量：整段内容用空格替换，flags 保留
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
                // 消费 flags（g/i/m/s/u/y）
                while (i < len && Character.isLetter(src.charAt(i))) {
                    sb.append(src.charAt(i));
                    i++;
                }
                continue;
            }
            // "..." 双引号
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
            // '...' 单引号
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
            // `...` 反引号模板字符串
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

    // ---------------- 内部：判断 / 是否为正则起始 ----------------

    private static boolean isRegexStart(StringBuilder sb) {
        // 往前找最近的非空白
        int i = sb.length() - 1;
        while (i >= 0 && Character.isWhitespace(sb.charAt(i))) i--;
        if (i < 0) return true;   // 行首 → 正则

        char c = sb.charAt(i);

        // 明确的除法上下文
        if (c == ')' || c == ']' || c == '}') return false;
        if (c == '"' || c == '\'' || c == '`') return false;
        if (Character.isDigit(c)) return false;

        // 前一个 token 是标识符：需要看是否为关键字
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

        // = ( , : ? & | ! [ { ; + - * % ^ ~ < > 等 → 正则
        return true;
    }
}