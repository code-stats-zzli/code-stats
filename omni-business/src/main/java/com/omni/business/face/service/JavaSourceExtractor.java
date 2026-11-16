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
 *                               静态块 static { ... } 也清空
 *                               全部注释（Javadoc / 行注释 / 块注释）剥离
 *                               开关：removePojoGetterSetter=true彻底删除get/set；false则3+getter/setter合并为一行注释
 *                               开关：removeJavaImports=true 删除全部import语句，保留package
 * <p>
 * 【注意】get/set删除逻辑约束：仅匹配骨架输出后方法签名与空大括号在同一行 `method(){}`；
 * 骨架模式内部处理后输出均为此格式，一般不会出现换行大括号场景。
 */
public final class JavaSourceExtractor {
    private JavaSourceExtractor() {}

    private static final Pattern TYPE_KEYWORD = Pattern.compile(
            "\\b(class|interface|enum|record)\\s+(\\w+)");

    private static final Pattern METHOD_SIGN = Pattern.compile(
            "\\b(\\w+)\\s*\\("
                    + "(?:[^()]|\\([^()]*\\))*"
                    + "\\)\\s*(?:throws\\s+[\\w.,\\s]+)?\\{");

    private static final Pattern STATIC_BLOCK = Pattern.compile(
            "(?m)^[ \\t]*static\\s*\\{");

    /**
     * 匹配：修饰符 返回值 get/set/isXXX(){} 同一行的空get/set方法
     * 约束：骨架输出场景，方法体被置为空{}并且和签名同行；
     * 如果源码格式化后 { 换行，则无法匹配删除。
     */
    private static final Pattern GETTER_SETTER = Pattern.compile(
            "^(?:public|protected|private)\\s+" +
                    "(?:[\\w<>\\[\\],\\s?]+?)\\s+" +
                    "(get|set|is)([A-Z]\\w*)\\s*\\([^)]*\\)\\s*\\{\\s*\\}$");


    // ==============================================================
    // 类级：仅类名
    // ==============================================================
    public static String extractClassNames(String source, boolean removeJavaImports) {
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
        String result = sb.toString();
        if(removeJavaImports){
            result = removeAllJavaImports(result);
        }
        return result;
    }

    // ==============================================================
    // 方法级（骨架）
    // ==============================================================
    public static String extractSkeleton(String source, boolean removeJavaImports, boolean removePojoGetterSetter) {
        if (source == null || source.isEmpty()) return "";
        String cleaned = SourceUtils.stripCommentsAndStrings(source);
        List<int[]> ranges = new ArrayList<>();

        // ① 普通方法（含构造器）
        Matcher m = METHOD_SIGN.matcher(cleaned);
        while (m.find()) {
            String name = m.group(1);
            if (isControlKeyword(name)) continue;
            int bodyOpen = m.end() - 1;
            int bodyClose = SourceUtils.findMatching(cleaned, bodyOpen);
            if (bodyClose < 0) continue;
            ranges.add(new int[]{bodyOpen + 1, bodyClose});
        }

        // ② ★ 静态块 static { ... }
        Matcher sm = STATIC_BLOCK.matcher(cleaned);
        while (sm.find()) {
            int bodyOpen = sm.end() - 1;
            int bodyClose = SourceUtils.findMatching(cleaned, bodyOpen);
            if (bodyClose < 0) continue;
            ranges.add(new int[]{bodyOpen + 1, bodyClose});
        }

        if (ranges.isEmpty()) {
            String s = SourceUtils.removeComments(source);
            if(removeJavaImports){
                s = removeAllJavaImports(s);
            }
            return s;
        }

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

        // 逐段拷贝（跳过方法体/静态块内容）
        StringBuilder sb = new StringBuilder(source.length());
        int cursor = 0;
        for (int[] r : merged) {
            sb.append(source, cursor, r[0]);
            cursor = r[1];
        }
        sb.append(source, cursor, source.length());

        // ★ 注释剥离
        String skeleton = SourceUtils.removeComments(sb.toString());

        if(removePojoGetterSetter){
            skeleton = dropGetterSetterMethods(skeleton);
        }else{
            skeleton = mergeGettersSetters(skeleton);
        }

        if(removeJavaImports){
            skeleton = removeAllJavaImports(skeleton);
        }
        return skeleton;
    }

    /**
     * 删除所有 import 语句；保留 package 语句
     * 修复BUG：兼容import行位于文件末尾，后面没有换行符的场景
     */
    private static String removeAllJavaImports(String src){
        if(src == null) return "";
        // (?m)多行模式，行结尾可以是 \n 或者文本结束 $
        return src.replaceAll("(?m)^[ \\t]*import\\s+[^;]+;[ \\t]*(\\n|$)", "");
    }

    /**
     * 彻底删除get/set/isXXX 空方法，整条删除，不留注释
     * 约束：只匹配方法签名与空{}在同一行的输出；骨架模式输出满足该条件
     */
    private static String dropGetterSetterMethods(String skeleton){
        String[] lines = skeleton.split("\n",-1);
        List<String> outList = new ArrayList<>();
        for(String line : lines){
            String trim = line.trim();
            Matcher matcher = GETTER_SETTER.matcher(trim);
            if(matcher.matches()){
                // 匹配到get/set，直接丢弃该行，不输出
                continue;
            }
            outList.add(line);
        }
        return String.join("\n", outList);
    }

    // ---------------- getter/setter 合并（旧逻辑，关闭删除开关才走这里） ----------------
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

    // ---------------- 内部工具 ----------------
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
