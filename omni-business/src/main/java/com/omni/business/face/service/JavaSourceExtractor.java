package com.omni.business.face.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 简化的 Java 源码结构提取器。
 *
 *   class  → extractClassNames : 仅类名
 *   method → extractSkeleton   : package/import/类/字段/常量 + 方法签名（方法体清空）
 *
 * 行级（line）不经过本类，由 MergeFilesStage 原样输出。
 */
public final class JavaSourceExtractor {

    private JavaSourceExtractor() {}

    private static final Pattern TYPE_KEYWORD = Pattern.compile(
            "\\b(class|interface|enum|record)\\s+(\\w+)");

    // 方法签名 + { ；含构造器 / throws；控制关键字由 isControlKeyword 排除
    private static final Pattern METHOD_SIGN = Pattern.compile(
            "\\b(\\w+)\\s*\\([^()]*\\)\\s*(?:throws\\s+[\\w.,\\s]+)?\\{");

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
    // 方法级（骨架）：保留 package/import/类/字段/常量 + 方法签名，方法体清空
    //   ★ 修复：不再用 sb.replace（嵌套替换位置会偏移），改为
    //     1) 收集所有方法体内部区间 [bodyOpen+1, bodyClose)
    //     2) 合并重叠区间（嵌套方法体完全被外层吞掉）
    //     3) 逐段拷贝 source，跳过被合并的区间
    // ==============================================================
    public static String extractSkeleton(String source) {
        if (source == null || source.isEmpty()) return "";
        String cleaned = SourceUtils.stripCommentsAndStrings(source);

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

        if (ranges.isEmpty()) return source;

        // 合并重叠区间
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

        // 逐段拷贝：跳过 [from, to) 区间，保留其余原样（含注释、字段）
        StringBuilder sb = new StringBuilder(source.length());
        int cursor = 0;
        for (int[] r : merged) {
            sb.append(source, cursor, r[0]);
            cursor = r[1];
        }
        sb.append(source, cursor, source.length());
        return sb.toString();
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