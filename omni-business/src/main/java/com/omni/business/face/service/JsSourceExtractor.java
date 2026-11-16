package com.omni.business.face.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * JS / TS 方法级骨架提取（与 Java 规则一致）：
 *   - 保留 import / export / 顶层声明 / 类声明 / 字段 / 常量
 *   - 保留函数 / 方法签名，去除函数体
 *   - 保留注释
 */
public final class JsSourceExtractor {

    private JsSourceExtractor() {}

    private static final Pattern FN_SIGN = Pattern.compile(
            "(?:"
                    + "\\bfunction\\s+[\\w$]*\\s*\\([^()]*\\)"
                    + "|\\b(?:async\\s+)?(?:static\\s+)?(?:get\\s+|set\\s+)?[\\w$]+\\s*\\([^()]*\\)"
                    + "|\\([^()]*\\)\\s*=>"
                    + "|[\\w$]+\\s*=>"
                    + ")"
                    + "\\s*\\{"
    );

    public static String extractSkeleton(String source) {
        if (source == null || source.isEmpty()) return "";
        String cleaned = SourceUtils.stripCommentsAndStrings(source);

        List<int[]> fnBodies = new ArrayList<>();
        Matcher m = FN_SIGN.matcher(cleaned);
        while (m.find()) {
            String head = cleaned.substring(m.start(), m.end() - 1).trim();
            if (isControlStatement(head)) continue;
            int bodyOpen = m.end() - 1;
            int bodyClose = SourceUtils.findMatching(cleaned, bodyOpen);
            if (bodyClose < 0) continue;
            fnBodies.add(new int[]{bodyOpen, bodyClose});
        }

        fnBodies.sort((a, b) -> b[0] - a[0]);
        StringBuilder sb = new StringBuilder(source);
        for (int[] r : fnBodies) {
            sb.replace(r[0] + 1, r[1], "");
        }
        return sb.toString();
    }

    private static boolean isControlStatement(String head) {
        String compact = head.trim().toLowerCase().replaceAll("\\s+", "");
        if (compact.startsWith("if(")) return true;
        if (compact.startsWith("for(")) return true;
        if (compact.startsWith("while(")) return true;
        if (compact.startsWith("switch(")) return true;
        if (compact.startsWith("catch(")) return true;
        if (compact.startsWith("with(")) return true;
        if (compact.equals("else") || compact.startsWith("else(")) return true;
        if (compact.equals("do")) return true;
        if (compact.equals("try")) return true;
        if (compact.equals("finally")) return true;
        return false;
    }
}