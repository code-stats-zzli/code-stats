package com.omni.business.face.service;

import com.omni.framework.extend.codestats.format.MergeFileFormat;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 分派规则：
 *
 *   line   → 原样返回
 *
 *   method → Java         : 骨架（含 getter/setter 合并/删除开关）
 *            JS/TS        : 骨架（含 re-export 跳过、template/style 删除开关）
 *            CSS/SCSS/Less: 只保留选择器和 {}
 *            XML/properties/YAML/JSON/TOML/INI/env → 不输出
 *            其他（.md/.html）                    : 原样
 *
 *   class  → Java 仅类名；其他保留原文
 *
 * ★ P0 修复：方法级/类级最终输出统一合并 3+ 空行 → 2 空行，去掉行尾空白。
 */
public final class SourceMerger {
    private static final Logger LOG = Logger.getLogger(SourceMerger.class.getName());
    private SourceMerger() {}

    /**
     * @param rawLineLevel 原始合并文本
     * @param granularity 粒度 line/method/class
     * @param removeJavaImports 是否删除java import，null默认true
     * @param removePojoGetterSetter 是否彻底删除get/set，null默认true
     * @param stripJsTemplateStyle 是否彻底删除vue template/style，null默认true
     */
    public static String filter(String rawLineLevel, String granularity,
                                Boolean removeJavaImports,
                                Boolean removePojoGetterSetter,
                                Boolean stripJsTemplateStyle) {
        if (rawLineLevel == null) return "";
        if (granularity == null) granularity = "method";
        granularity = granularity.trim().toLowerCase();
        // 行级：原样返回（不做空行合并，保留完整空白格式）
        if ("line".equals(granularity)) return rawLineLevel;
        if (!"method".equals(granularity) && !"class".equals(granularity)) {
            granularity = "method";
        }

        // null视为true（前端不传参数默认开启）
        boolean optRemoveJavaImports = !Boolean.FALSE.equals(removeJavaImports);
        boolean optRemovePojoGetterSetter = !Boolean.FALSE.equals(removePojoGetterSetter);
        boolean optStripJsTemplateStyle = !Boolean.FALSE.equals(stripJsTemplateStyle);

        String[] lines = rawLineLevel.split("\r?\n", -1);
        // 前导内容（第一个文件头之前）
        StringBuilder pre = new StringBuilder();
        int i = 0;
        while (i < lines.length && !MergeFileFormat.isHeader(lines[i])) {
            pre.append(lines[i]).append('\n');
            i++;
        }
        StringBuilder body = new StringBuilder();
        boolean anyEmitted = false;
        int skippedCount = 0;
        while (i < lines.length) {
            if (!MergeFileFormat.isHeader(lines[i])) { i++; continue; }
            String header = lines[i];
            String path = MergeFileFormat.parseHeaderPath(header);
            StringBuilder content = new StringBuilder();
            i++;
            while (i < lines.length && !MergeFileFormat.isHeader(lines[i])) {
                content.append(lines[i]).append('\n');
                i++;
            }
            String filtered;
            try {
                filtered = "class".equals(granularity)
                        ? classLevel(path, content.toString(), optRemoveJavaImports, optRemovePojoGetterSetter)
                        : methodLevel(path, content.toString(), optRemoveJavaImports, optRemovePojoGetterSetter, optStripJsTemplateStyle);
            } catch (Throwable t) {
                LOG.log(Level.WARNING, "粒度过滤失败: " + path, t);
                filtered = content.toString();
            }
            if (filtered == null) { skippedCount++; continue; }
            if (filtered.isEmpty()) filtered = content.toString();
            anyEmitted = true;
            body.append(header).append('\n');
            body.append(filtered);
            if (!filtered.endsWith("\n")) body.append('\n');
            body.append('\n');
        }
        if (!anyEmitted) {
            return "// [方法级] 已跳过 " + skippedCount
                    + " 个配置文件（xml/properties/yaml/json 等），无源代码文件可输出\n";
        }
        // ★ P0：合并 3+ 空行 → 2 空行；去行尾空白
        String result = pre.toString() + body.toString();
        result = result.replaceAll("[ \\t]+\\n", "\n");
        result = result.replaceAll("\\n{3,}", "\n\n");
        return result;
    }

    // ---------------- 类级 ----------------
    private static String classLevel(String path, String content, boolean removeJavaImports, boolean removePojoGetterSetter) {
        return path.toLowerCase().endsWith(".java")
                ? JavaSourceExtractor.extractClassNames(content, removeJavaImports)
                : content;
    }

    // ---------------- 方法级 ----------------
    private static String methodLevel(String path, String content,
                                      boolean removeJavaImports,
                                      boolean removePojoGetterSetter,
                                      boolean stripJsTemplateStyle) {
        String lower = path.toLowerCase();
        // 配置文件：方法级不输出
        if (lower.endsWith(".xml")
                || lower.endsWith(".properties")
                || lower.endsWith(".yaml") || lower.endsWith(".yml")
                || lower.endsWith(".json")
                || lower.endsWith(".toml")
                || lower.endsWith(".ini") || lower.endsWith(".conf")
                || lower.endsWith(".lock")
                || lower.endsWith(".env")) {
            return null;
        }
        if (lower.endsWith(".java")) {
            return JavaSourceExtractor.extractSkeleton(content, removeJavaImports, removePojoGetterSetter);
        }
        if (lower.endsWith(".js") || lower.endsWith(".jsx")
                || lower.endsWith(".ts") || lower.endsWith(".tsx")
                || lower.endsWith(".mjs") || lower.endsWith(".cjs")) {
            return JsSourceExtractor.extractSkeleton(content, stripJsTemplateStyle);
        }
        if (lower.endsWith(".css") || lower.endsWith(".scss") || lower.endsWith(".less")) {
            return cssSkeleton(content);
        }
        return content;
    }

    // ---------------- CSS 骨架 ----------------
    private static String cssSkeleton(String content) {
        StringBuilder out = new StringBuilder();
        int i = 0, len = content.length();
        while (i < len) {
            int braceOpen = -1;
            for (int k = i; k < len; k++) {
                if (content.charAt(k) == '{') { braceOpen = k; break; }
            }
            if (braceOpen < 0) break;
            String selector = content.substring(i, braceOpen).trim();
            int braceClose = SourceUtils.findMatching(content, braceOpen);
            if (braceClose < 0) break;
            if (selector.startsWith("@")) {
                String inner = content.substring(braceOpen + 1, braceClose);
                out.append(selector).append(" {\n");
                out.append(cssSkeleton(inner));
                out.append("}\n");
            } else if (!selector.isEmpty()) {
                out.append(selector).append(" {}\n");
            }
            i = braceClose + 1;
        }
        return out.toString();
    }
}
