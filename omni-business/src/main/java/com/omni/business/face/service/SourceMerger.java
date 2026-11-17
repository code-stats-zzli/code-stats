package com.omni.business.face.service;

import com.omni.framework.extend.codestats.format.MergeFileFormat;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class SourceMerger {
    private static final Logger LOG = Logger.getLogger(SourceMerger.class.getName());

    private SourceMerger() {
    }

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
        // 行级：原样返回（不做骨架过滤，保留原始格式，CSS原样输出）class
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
            if (!MergeFileFormat.isHeader(lines[i])) {
                i++;
                continue;
            }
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
            if (filtered == null) {
                skippedCount++;
                continue;
            }
            if (filtered.isEmpty()) filtered = content.toString();
            anyEmitted = true;
            body.append(header).append('\n');
            body.append(filtered);
        }
        if (!anyEmitted) {
            return "// [方法级] 已跳过 " + skippedCount + " 个配置文件（xml/properties/yaml/json 等），无源代码文件可输出";
        }
        String result = pre.toString() + body.toString();
        // ========= 紧凑输出规则：消除所有多余空行，只保留单个换行 =========
        // 删除每行末尾空白字符
        result = result.replaceAll("[ \\t]+\\n", "\n");
        // >=2个连续换行 → 单个换行
        result = result.replaceAll("\\n{2,}", "\n");
        // 删除整体首尾换行
        result = result.trim();
        return result;
    }

    // ---------------- 类级【已修改】 ----------------
    private static String classLevel(String path, String content, boolean removeJavaImports, boolean removePojoGetterSetter) {
        String lower = path.toLowerCase();
        if (lower.endsWith(".java")) {
            // Java文件保持原有逻辑不变
            return JavaSourceExtractor.extractClassNames(content, removeJavaImports);
        } else {
            // 其他所有文件仅输出文件名注释占位，丢弃全部原始内容
            return "/* file: " + path + " */\n";
        }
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
            Path p = Paths.get(path);
            String fileName = p.getFileName().toString();
            return cssSkeleton(content, fileName);
        }
        return content;
    }

    /**
     * CSS/Scss/Less 处理：只输出注释，仅保留文件名，丢弃全部样式代码
     */
    private static String cssSkeleton(String content, String fileName) {
        return "/* css: " + fileName + " */";
    }
}
