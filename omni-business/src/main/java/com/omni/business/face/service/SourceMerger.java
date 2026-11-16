package com.omni.business.face.service;

import com.omni.framework.ext.codestats.format.MergeFileFormat;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 分派规则：
 *   line   → 原样返回（完整代码，方法体全在）
 *   method → Java/JS/TS 骨架（保留类/字段/import + 方法签名，方法体清空）
 *            CSS → 只保留选择器和 {}，属性全删
 *            其他 → 原样
 *   class  → Java 仅类名；其他保留原文
 */
public final class SourceMerger {

    private static final Logger LOG = Logger.getLogger(SourceMerger.class.getName());

    private SourceMerger() {}

    public static String filter(String rawLineLevel, String granularity) {
        if (rawLineLevel == null) return "";
        if (granularity == null) granularity = "method";
        granularity = granularity.trim().toLowerCase();

        if ("line".equals(granularity)) return rawLineLevel;
        if (!"method".equals(granularity) && !"class".equals(granularity)) {
            granularity = "method";
        }

        String[] lines = rawLineLevel.split("\r?\n", -1);
        StringBuilder out = new StringBuilder();
        StringBuilder current = new StringBuilder();
        String currentPath = null;

        for (String line : lines) {
            if (MergeFileFormat.isHeader(line)) {
                flush(out, currentPath, current.toString(), granularity);
                currentPath = MergeFileFormat.parseHeaderPath(line);
                current.setLength(0);
                out.append(line).append('\n');
            } else if (currentPath != null) {
                current.append(line).append('\n');
            } else {
                out.append(line).append('\n');
            }
        }
        flush(out, currentPath, current.toString(), granularity);
        return out.toString();
    }

    private static void flush(StringBuilder out, String path, String content, String granularity) {
        if (path == null) return;
        try {
            String filtered = "class".equals(granularity)
                    ? classLevel(path, content)
                    : methodLevel(path, content);
            if (filtered != null && !filtered.isEmpty()) {
                out.append(filtered);
                if (!filtered.endsWith("\n")) out.append('\n');
            } else {
                out.append(content);
                if (!content.endsWith("\n")) out.append('\n');
            }
        } catch (Throwable t) {
            LOG.log(Level.WARNING, "粒度过滤失败: " + path, t);
            out.append(content);
            if (!content.endsWith("\n")) out.append('\n');
        }
    }

    private static String classLevel(String path, String content) {
        return path.toLowerCase().endsWith(".java")
                ? JavaSourceExtractor.extractClassNames(content)
                : content;
    }

    private static String methodLevel(String path, String content) {
        String lower = path.toLowerCase();
        if (lower.endsWith(".java")) {
            return JavaSourceExtractor.extractSkeleton(content);
        }
        if (lower.endsWith(".js") || lower.endsWith(".jsx")
                || lower.endsWith(".ts") || lower.endsWith(".tsx")
                || lower.endsWith(".mjs") || lower.endsWith(".cjs")) {
            return JsSourceExtractor.extractSkeleton(content);
        }
        if (lower.endsWith(".css") || lower.endsWith(".scss") || lower.endsWith(".less")) {
            return cssSkeleton(content);
        }
        return content;
    }

    /**
     * CSS 骨架：只保留选择器 + {}，属性全删。
     * 递归处理 @media / @keyframes 等 @ 规则。
     */
    private static String cssSkeleton(String content) {
        StringBuilder out = new StringBuilder();
        int i = 0, len = content.length();
        while (i < len) {
            // 找下一个 {
            int braceOpen = -1;
            for (int k = i; k < len; k++) {
                if (content.charAt(k) == '{') { braceOpen = k; break; }
            }
            if (braceOpen < 0) break;

            String selector = content.substring(i, braceOpen).trim();
            int braceClose = SourceUtils.findMatching(content, braceOpen);
            if (braceClose < 0) break;

            if (selector.startsWith("@")) {
                // @ 规则：保留外层，递归处理内部
                String inner = content.substring(braceOpen + 1, braceClose);
                out.append(selector).append(" {\n");
                out.append(cssSkeleton(inner));
                out.append("}\n");
            } else if (!selector.isEmpty()) {
                // 普通选择器：selector {}
                out.append(selector).append(" {}\n");
            }
            i = braceClose + 1;
        }
        return out.toString();
    }
}