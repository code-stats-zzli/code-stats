package com.omni.business.face.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 简化的 Java 源码结构提取器。
 *
 *   class  → extractClassNames : 仅类名
 *   method → extractSkeleton   : package/import/类/字段/方法签名（方法体清空）
 *                               ★ 连续 3+ 个 getter/setter 合并为一行注释
 *                               ★ Javadoc 全部剥离（-50K）
 *
 * 行级（line）不经过本类，由 MergeFilesStage 原样输出。
 */
public final class JavaSourceExtractor {

    private JavaSourceExtractor() {}

    private static final Pattern TYPE_KEYWORD = Pattern.compile(
            "\\b(class|interface|enum|record)\\s+(\\w+)");

    private static final Pattern METHOD_SIGN = Pattern.compile(
            "\\b(\\w+)\\s*\\([^()]*\\)\\s*(?:throws\\s+[\\w.,\\s]+)?\\{");

    // 骨架化后的 getter/setter：public String getName() {}
    private static final Pattern GETTER_SETTER = Pattern.compile(
            "^(?:public|protected|private)\\s+" +
                    "(?:[\\w<>\\[\\],\\s?]+?)\\s+" +
                    "(get|set|is)([A-Z]\\w*)\\s*\\([^)]*\\)\\s*\\{\\s*\\}$");

    // Javadoc（含前后空白与换行）
    private static final Pattern JAVADOC_PATTERN = Pattern.compile(
            "/\\*\\*[\\s\\S]*?\\*/[ \\t]*\\n?");

    // ==============================================================
    // 类级：仅类名
    // ==============================================================
    public static String extractClassNames(String source) {
        if (source == null || source.isEmpty()) return "";
        String cleaned = SourceUtils.stripCommentsAndStrings(source);
        Matcher m = TYPE_KEYWORD.matcher(cleaned);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String kind = m.group(1);
            String name = m.group(2);
            if (isNoiseTypeName(name)) continue;
            sb.append(kind).append(' ').append(name).append('\n');
        }
        return sb.toString();
    }

    // ==============================================================
    // 方法级（骨架）
    // ==============================================================
    public static String extractSkeleton(String source) {
        if (source == null || source.isEmpty()) return "";
        String cleaned = SourceUtils.stripCommentsAndStrings(source);

        // 1) 收集所有方法体内部区间 [bodyOpen+1, bodyClose)
        List<int[]> ranges = new ArrayList<>();
        Matcher m = METHOD_SIGN.matcher(cleaned);
        while (m.find()) {
            String name = m.group(1);
            if (isControlKeyword(name)) continue;
            int bodyOpen = m.end() - 1;
            int bodyClose = SourceUtils.findMatching(cleaned, bodyOpen);
            if (bodyClose < 0) continue;
            ranges.add(new int[]{bodyOpen + 1, bodyClose});
        }

        if (ranges.isEmpty()) return stripJavadoc(source);

        // 2) 合并重叠区间
        ranges.sort((a, b) -> a[0] - b[0]);
        List<int[]> merged = new ArrayList<>();
        for (int[] r : ranges) {
            if (!merged.isEmpty() && r[0] <= merged.get(merged.size() - 1)[1]) {
                int[] last = merged.get(merged.size() - 1);
                if (r[1] > last[1]) last[1] = r[1];
            } else {
                merged.add(new int[]{r[0], r[1]});
            }
        }

        // 3) 逐段拷贝，跳过方法体区间
        StringBuilder sb = new StringBuilder(source.length());
        int cursor = 0;
        for (int[] r : merged) {
            sb.append(source, cursor, r[0]);
            cursor = r[1];
        }
        sb.append(source, cursor, source.length());

        // 4) ★ Javadoc 剥离
        String skeleton = stripJavadoc(sb.toString());

        // 5) ★ getter/setter 合并
        return mergeGettersSetters(skeleton);
    }

    // ---------------- Javadoc 剥离 ----------------

    /**
     * 全剥 Javadoc（保留类/方法签名行本身）。
     * 处理后的 {@code /** xxx *\/} 全部变空，通常能减 15-20% 的体积。
     */
    private static String stripJavadoc(String source) {
        return JAVADOC_PATTERN.matcher(source).replaceAll("");
    }

    // ---------------- getter/setter 合并 ----------------

    private static String mergeGettersSetters(String skeleton) {
        String[] lines = skeleton.split("\n", -1);
        StringBuilder out = new StringBuilder(skeleton.length());
        int i = 0;
        while (i < lines.length) {
            String name = parseGetterSetterName(lines[i]);
            if (name != null) {
                List<String> names = new ArrayList<>();
                int j = i;
                while (j < lines.length) {
                    String n = parseGetterSetterName(lines[j]);
                    if (n == null) break;
                    names.add(n);
                    j++;
                }
                if (names.size() >= 3) {
                    String indent = getIndent(lines[i]);
                    out.append(indent).append("// getters/setters (")
                            .append(names.size()).append("): ");
                    for (int k = 0; k < names.size(); k++) {
                        if (k > 0 && k % 8 == 0) {
                            out.append("\n").append(indent).append("//   ");
                        } else if (k > 0) {
                            out.append(", ");
                        }
                        out.append(names.get(k));
                    }
                    out.append('\n');
                    i = j;
                    continue;
                }
            }
            out.append(lines[i]).append('\n');
            i++;
        }
        if (out.length() > 0 && out.charAt(out.length() - 1) == '\n'
                && !skeleton.endsWith("\n")) {
            out.setLength(out.length() - 1);
        }
        return out.toString();
    }

    private static String parseGetterSetterName(String line) {
        String trimmed = line.trim();
        if (trimmed.isEmpty()) return null;
        Matcher m = GETTER_SETTER.matcher(trimmed);
        if (m.matches()) {
            return m.group(1) + m.group(2) + "()";
        }
        return null;
    }

    private static String getIndent(String line) {
        int i = 0;
        while (i < line.length() && Character.isWhitespace(line.charAt(i))) i++;
        return line.substring(0, i);
    }

    // ---------------- 内部 ----------------

    private static boolean isControlKeyword(String name) {
        if (name == null) return true;
        switch (name) {
            case "if": case "for": case "while": case "switch":
            case "catch": case "synchronized": case "try":
            case "do": case "else": case "return": case "new":
            case "throw": case "case": case "default":
                return true;
            default:
                return false;
        }
    }

    private static boolean isNoiseTypeName(String name) {
        return "var".equals(name) || "class".equals(name);
    }
}