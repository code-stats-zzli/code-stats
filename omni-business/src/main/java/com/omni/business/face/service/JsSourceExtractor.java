package com.omni.business.face.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


public final class JsSourceExtractor {
    private JsSourceExtractor() {}

    private static final Pattern P_OBJ = Pattern.compile(
            "(?m)^[ \\t]*(?:export\\s+)?(?:default\\s+|const\\s+|let\\s+|var\\s+)?(?:[A-Za-z_$][\\w$]*\\s*)?=\\s*\\{"
    );
    private static final Pattern P_FN = Pattern.compile(
            "(?m)^[ \\t]*(?:export\\s+)?(?:async\\s+)?function\\s+[A-Za-z_$][\\w$]*\\s*\\([^()]*\\)\\s*\\{"
    );
    private static final Pattern P_ARROW = Pattern.compile(
            "(?m)^[ \\t]*(?:export\\s+)?const\\s+[A-Za-z_$][\\w$]*\\s*=\\s*(?:\\([^()]*\\)|[A-Za-z_$][\\w$]*)\\s*=>\\s*\\{"
    );
    private static final Pattern P_CLS = Pattern.compile(
            "(?m)^[ \\t]*(?:export\\s+)?class\\s+[A-Za-z_$][\\w$]*[^{]*\\{"
    );

    // 移除 import / export ... from
    private static final Pattern P_IMPORT_EXPORT_FROM = Pattern.compile(
            "(?m)^[ \\t]*(?:import\\b[^;\\n]*;|export\\s+(?:\\{[^}]*\\}|\\*)\\s+from\\s+['\"][^'\"]+['\"];)[ \\t]*$"
    );

    // 匹配 export const Comp = {
    private static final Pattern P_EXPORT_CONST_VUE_COMP = Pattern.compile(
            "(?m)^[ \\t]*export\\s+const\\s+([A-Za-z_$][\\w$]*)\\s*=\\s*\\{"
    );
    // 匹配 export default { 【Vue默认导出组件】
    private static final Pattern P_EXPORT_DEFAULT_OBJ = Pattern.compile(
            "(?m)^[ \\t]*export\\s+default\\s*\\{"
    );

    public static String extractSkeleton(String source, boolean stripJsTemplateStyle) {
        if (source == null || source.isEmpty()) return "";
        String workingSource = source;

        if(stripJsTemplateStyle){
            workingSource = dropVueTemplateAndStyle(workingSource);
        }

        String cleaned = SourceUtils.stripCommentsAndStrings(workingSource);

        if (isReExportOnly(cleaned)) {
            int lines = workingSource.split("\n", -1).length;
            return "// [re‑export only] " + lines + " 行 import/export，无实质内容\n";
        }

        // ============ 移除全部 import / export from 行，这部分直接丢弃 ============
        StringBuilder noImportSb = new StringBuilder();
        String[] srcLines = workingSource.split("\r?\n",-1);
        for(String line : srcLines){
            Matcher m = P_IMPORT_EXPORT_FROM.matcher(line);
            if(!m.matches()){
                noImportSb.append(line).append('\n');
            }
        }
        workingSource = noImportSb.toString();
        cleaned = SourceUtils.stripCommentsAndStrings(workingSource);

        StringBuilder out = new StringBuilder();
        int i = 0, len = cleaned.length();
        while (i < len) {
            Matcher bestM = null;
            String kind = null;
            int minStart = Integer.MAX_VALUE;
            Matcher m;

            // 优先级最高：vue组件（default > const），必须放在普通对象P_OBJ前面！！
            m = P_EXPORT_DEFAULT_OBJ.matcher(cleaned); m.region(i, len);
            if(m.find() && m.start() < minStart){
                minStart = m.start(); bestM = m; kind = "vue-default-comp";
            }

            m = P_EXPORT_CONST_VUE_COMP.matcher(cleaned); m.region(i, len);
            if(m.find() && m.start() < minStart){
                minStart = m.start(); bestM = m; kind = "vue-const-comp";
            }

            m = P_OBJ.matcher(cleaned); m.region(i, len);
            if (m.find() && m.start() < minStart) { minStart = m.start(); bestM = m; kind = "obj"; }

            m = P_FN.matcher(cleaned); m.region(i, len);
            if (m.find() && m.start() < minStart) { minStart = m.start(); bestM = m; kind = "fn"; }

            m = P_ARROW.matcher(cleaned); m.region(i, len);
            if (m.find() && m.start() < minStart) { minStart = m.start(); bestM = m; kind = "arrow"; }

            m = P_CLS.matcher(cleaned); m.region(i, len);
            if (m.find() && m.start() < minStart) { minStart = m.start(); bestM = m; kind = "cls"; }

            if (bestM == null) break;

            int declStart = bestM.start();
            int braceOpen = bestM.end() - 1;
            int braceClose = SourceUtils.findMatching(cleaned, braceOpen);
            if (braceClose <= braceOpen) {
                i = declStart + 1;
                continue;
            }

            if("vue-default-comp".equals(kind)){
                // export default { ... }
                String rawObjBody = workingSource.substring(braceOpen+1, braceClose);
                String nameVal = extractVueComponentName(rawObjBody);
                out.append("export default { name:\"").append(nameVal).append("\" }\n\n");
            }else if("vue-const-comp".equals(kind)){
                // export const Xxx = { ... }
                String compName = bestM.group(1);
                String rawObjBody = workingSource.substring(braceOpen+1, braceClose);
                String nameVal = extractVueComponentName(rawObjBody);
                out.append("export const ").append(compName).append(" = { name:\"").append(nameVal).append("\" }\n\n");
            }else if ("obj".equals(kind)) {
                //普通对象
                out.append(workingSource, declStart, braceOpen);
                out.append("{ /* object */ };\n\n");
            } else if ("fn".equals(kind) || "arrow".equals(kind)) {
                out.append(workingSource, declStart, braceOpen);
                out.append("{}\n\n");
            } else if ("cls".equals(kind)) {
                String classDecl = workingSource.substring(declStart, braceOpen);
                String classBodyRaw = workingSource.substring(braceOpen+1, braceClose);
                String simplifiedBody = simplifyClassBody(classBodyRaw);
                out.append(classDecl);
                out.append("{");
                out.append(simplifiedBody);
                out.append("}\n\n");
            }
            i = braceClose + 1;
        }
        return out.length() > 0 ? out.toString() : workingSource;
    }

    /** 提取vue组件name，兼容换行空格 */
    private static String extractVueComponentName(String objBody){
        if(objBody == null) return "";
        Pattern namePat = Pattern.compile("name\\s*:\\s*(['\"])(.*?)\\1", Pattern.DOTALL);
        Matcher matcher = namePat.matcher(objBody);
        if(matcher.find()){
            return matcher.group(2).trim();
        }
        return "";
    }

    /**
     * 简化class内部：匹配所有类方法（有无修饰符），保留签名清空{}，字段全部丢弃
     */
    private static String simplifyClassBody(String classBody){
        if(classBody == null || classBody.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        String cleanedBody = SourceUtils.stripCommentsAndStrings(classBody);

        // 兼容：有无修饰符、async、静态方法；构造函数constructor
        Pattern classMethod = Pattern.compile(
                "(?m)^[ \\t]*(?:public|private|protected|static|async)?[ \\t]*[A-Za-z_$][\\w$]*\\s*\\([^)]*\\)\\s*\\{"
        );
        Matcher matcher = classMethod.matcher(cleanedBody);
        int pos = 0;
        while(matcher.find()){
            int mStart = matcher.start();
            int brOpen = matcher.end()-1;
            int brClose = SourceUtils.findMatching(cleanedBody, brOpen);
            if(brClose <= brOpen) continue;
            String sig = classBody.substring(mStart, brOpen+1);
            sb.append(sig).append("}\n");
            pos = brClose+1;
        }
        return sb.toString();
    }

    private static String dropVueTemplateAndStyle(String src){
        if(src == null) return "";
        src = src.replaceAll("(?is)<template[\\s>].*?</template>", "");
        src = src.replaceAll("(?is)<style[\\s>].*?</style>", "");
        return src;
    }

    private static boolean isReExportOnly(String cleaned) {
        String[] lines = cleaned.split("\n", -1);
        boolean hasAny = false;
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty() || t.equals(";")) continue;
            hasAny = true;
            if (t.matches("^import\\b.*;?$")) continue;
            if (t.matches("^export\\s+(?:\\{[^}]*\\}|\\*)\\s+from\\s+['\"][^'\"]+['\"];?$")) continue;
            if (t.matches("^export\\s+\\{[^}]*\\};?$")) continue;
            return false;
        }
        return hasAny;
    }

    // 废弃旧对象解析占位方法
    @SuppressWarnings("unused")
    private static boolean isConstDictDecl(String prefix) { return false; }
    @SuppressWarnings("unused")
    private static String processConstDictOnly(String bodyOrig) { return "{ /* object */ }"; }
    @SuppressWarnings("unused")
    private static String processObjectBody(String orig, String cleaned) { return "{ /* object */ }"; }
    @SuppressWarnings("unused")
    private static String extractNestedKeys(String inner) { return "{ /* object */ }"; }
    @SuppressWarnings("unused")
    private static String extractDataReturn(String body) { return "{ /* object */ }"; }
    @SuppressWarnings("unused")
    private static String summarizeStringValue(String keyName, String val) { return val; }

    private static int findFnBodyOpen(String src, int from) {
        int depth = 0;
        for (int i = from; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') {
                depth--;
                if (depth == 0) {
                    for (int k = i + 1; k < src.length(); k++) {
                        char kc = src.charAt(k);
                        if (Character.isWhitespace(kc)) continue;
                        return kc == '{' ? k : -1;
                    }
                    return -1;
                }
            }
        }
        return -1;
    }

    private static boolean isIdentifierStart(char c) {
        return Character.isLetter(c) || c == '_' || c == '$';
    }
    @SuppressWarnings("unused")
    private static boolean isModifier(String s) {
        return "async".equals(s) || "get".equals(s) || "set".equals(s) || "static".equals(s);
    }
}
