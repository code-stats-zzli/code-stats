package com.omni.business.face.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 简化的 Java 源码结构提取器。
 *
 *   class  → extractClassNames : 仅类名
 *   method → extractSkeleton   : 保留 package/import/类声明/字段/常量 + 方法签名（方法体清空）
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
    //   在原 source 上替换，保留注释、字段原文，仅清空方法体 { ... } 内部
    // ==============================================================
    public static String extractSkeleton(String source) {
        if (source == null || source.isEmpty()) return "";
        String cleaned = SourceUtils.stripCommentsAndStrings(source);

        List<int[]> methodBodies = new ArrayList<>();
        Matcher m = METHOD_SIGN.matcher(cleaned);
        while (m.find()) {
            String name = m.group(1);
            if (isControlKeyword(name)) continue;
            int bodyOpen = m.end() - 1;
            int bodyClose = SourceUtils.findMatching(cleaned, bodyOpen);
            if (bodyClose < 0) continue;
            methodBodies.add(new int[]{bodyOpen, bodyClose});
        }

        // 从后往前替换，避免位置偏移
        methodBodies.sort((a, b) -> b[0] - a[0]);
        StringBuilder sb = new StringBuilder(source);
        for (int[] r : methodBodies) {
            sb.replace(r[0] + 1, r[1], "");
        }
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