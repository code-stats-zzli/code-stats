package com.omni.business.face.service;

/**
 * 源码处理工具（供 JavaSourceExtractor / JsSourceExtractor 复用）。
 * stripCommentsAndStrings 返回与原 src 等长的字符串，位置一一对应，
 * 因此"cleaned 上定位 → 原 src 上替换"是安全的。
 */
final class SourceUtils {

    private SourceUtils() {}

    /** 剥离 // 行注释、/* *\/ 块注释、字符串/字符字面量（用空格替换，保持位置） */
    static String stripCommentsAndStrings(String src) {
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
}