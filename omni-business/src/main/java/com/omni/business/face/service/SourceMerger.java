package com.omni.business.face.service;

import com.omni.framework.ext.codestats.format.MergeFileFormat;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 分派规则：
 *   line   → 原样返回（完整代码，方法体全在）
 *   method → Java/JS/TS 骨架（保留类/字段/import + 方法签名，方法体清空）；CSS 及其他保留原文
 *   class  → Java 仅类名；其他保留原文
 */
public final class SourceMerger {

    private static final Logger LOG = Logger.getLogger(SourceMerger.class.getName());

    private SourceMerger() {}

    public static String filter(String rawLineLevel, String granularity) {
        if (rawLineLevel == null) return "";
        if (granularity == null) granularity = "method";
        granularity = granularity.trim().toLowerCase();

        // ★ 行级：原样返回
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
                // 非目标语言 / 解析为空 → 回退原文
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
        // CSS / SCSS / Less / XML / properties / md … 完整保留
        return content;
    }
}