package com.omni.framework.extend.codestats.post;

import com.omni.framework.extend.codestats.model.SkeletonTrimOptions;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SkeletonTrimPostProcessor {

    private static final Pattern PATTERN_JAVA_IMPORT = Pattern.compile("^\\s*import\\s+.*?;", Pattern.MULTILINE);
    private static final Pattern PATTERN_GET_SET_EMPTY = Pattern.compile(
            "^\\s*(public|private|protected)\\s+[\\w<>\\[\\], ?]+\\s+(get|set|is)[A-Z]\\w*\\s*\\([^)]*\\)\\s*\\{\\s*\\}[ \\t]*$",
            Pattern.MULTILINE
    );
    private static final Pattern PATTERN_COMMENT_LINE = Pattern.compile("^\\s*//.*$", Pattern.MULTILINE);
    private static final Pattern PATTERN_BLANK_MULTI = Pattern.compile("(\\r?\\n)(\\s*\\r?\\n){2,}");
    private static final Pattern PATTERN_JS_TEMPLATE = Pattern.compile("(,?\\s*)template\\s*:\\s*`[^`]*`", Pattern.MULTILINE | Pattern.UNIX_LINES);
    private static final Pattern PATTERN_JS_STYLE = Pattern.compile("(,?\\s*)style\\s*:\\s*`[^`]*`", Pattern.MULTILINE | Pattern.UNIX_LINES);


    /**
     * @param filePath 文件路径
     * @param rawSkeletonText 骨架提取后的原始文本
     * @param granularity 粒度 line / method / class
     * @param trimOptions 裁剪配置
     * @return 处理完成文本
     */
    public String process(String filePath,
                          String rawSkeletonText,
                          String granularity,
                          SkeletonTrimOptions trimOptions) {
        // NPE防护
        if (rawSkeletonText == null) return "";
        if (filePath == null) filePath = "";
        if (trimOptions == null) return rawSkeletonText;

        // line完整粒度，直接返回，不执行裁剪
        if ("line".equalsIgnoreCase(granularity)) {
            return rawSkeletonText;
        }
        if (!trimOptions.isMergeSkeletonTrimEnabled()) {
            return rawSkeletonText;
        }

        String ext = getFileExtension(filePath);
        String text = rawSkeletonText;

        if ("java".equalsIgnoreCase(ext)) {
            text = handleJava(text, trimOptions);
        } else if ("js".equalsIgnoreCase(ext)) {
            text = handleJs(text, trimOptions);
        }

        if (trimOptions.isTrimBlankLine()) {
            text = compressBlankLine(text);
        }
        text = text.trim();
        return text;
    }

    private String handleJava(String text, SkeletonTrimOptions opt) {
        if (opt.isRemoveJavaImports()) {
            Matcher mImport = PATTERN_JAVA_IMPORT.matcher(text);
            text = mImport.replaceAll("");
        }
        if (opt.isRemovePojoGetterSetter()) {
            Matcher mGs = PATTERN_GET_SET_EMPTY.matcher(text);
            text = mGs.replaceAll("");
        }
        if (opt.isRemoveJavaComments()) {
            Matcher mComment = PATTERN_COMMENT_LINE.matcher(text);
            text = mComment.replaceAll("");
        }
        return text;
    }

    private String handleJs(String text, SkeletonTrimOptions opt) {
        if (!opt.isStripJsTemplateStyle()) {
            return text;
        }
        // template
        Matcher tplMatcher = PATTERN_JS_TEMPLATE.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (tplMatcher.find()) {
            String leadComma = tplMatcher.group(1);
            if (",".equals(leadComma.trim())) {
                tplMatcher.appendReplacement(sb, "");
            } else {
                tplMatcher.appendReplacement(sb, "");
            }
        }
        tplMatcher.appendTail(sb);
        text = sb.toString();

        // style
        Matcher styleMatcher = PATTERN_JS_STYLE.matcher(text);
        StringBuffer sb2 = new StringBuffer();
        while (styleMatcher.find()) {
            String leadComma = styleMatcher.group(1);
            if (",".equals(leadComma.trim())) {
                styleMatcher.appendReplacement(sb2, "");
            } else {
                styleMatcher.appendReplacement(sb2, "");
            }
        }
        styleMatcher.appendTail(sb2);
        text = sb2.toString();
        return text;
    }

    private String compressBlankLine(String text) {
        text = text.replace("\r\n", "\n");
        Matcher matcher = PATTERN_BLANK_MULTI.matcher(text);
        return matcher.replaceAll("\n\n");
    }

    private String getFileExtension(String path) {
        if (path == null || path.lastIndexOf(".") < 0) return "";
        return path.substring(path.lastIndexOf(".") + 1).toLowerCase();
    }
}
