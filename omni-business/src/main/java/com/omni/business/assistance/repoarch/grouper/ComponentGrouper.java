package com.omni.business.assistance.repoarch.grouper;

import com.omni.business.assistance.repoarch.model.Component;
import com.omni.business.assistance.repoarch.model.ScanOptions;
import com.omni.business.assistance.repoarch.model.SourceFile;

import java.util.*;

/**
 * Group 阶段：把文件映射到顶层"组件"。
 * 智能处理：
 *  - 剥离常见源码根前缀（src/main/java、webapps/demo 等）；
 *  - Java 用包名的最长公共前缀定位"模块层"，如 com.omni.business.assistance 之后的
 *    repoarch / codestat / workbench 即为组件；
 *  - 其他语言按剩余路径的前 N 段分组（groupDepth）。
 * 同时提供 import → 组件的解析，供 Scorer 建边。
 */
public class ComponentGrouper {

    private static final List<String> SRC_PREFIXES = Arrays.asList(
            "src/main/java/", "src/test/java/", "src/main/resources/", "src/test/resources/",
            "src/main/webapp/", "webapps/demo/", "webapps/", "src/", "app/"
    );

    private final ScanOptions options;
    private final Map<String, Component> components = new LinkedHashMap<>();
    private String javaCommonPrefix = "";   // 如 com.omni.business.assistance

    public ComponentGrouper(ScanOptions options) { this.options = options; }

    /** 执行分组，返回组件名 -> 组件 */
    public Map<String, Component> group(List<SourceFile> files) {
        detectJavaCommonPrefix(files);
        for (SourceFile f : files) {
            f.setComponent(componentOf(f));
            Component c = components.computeIfAbsent(f.getComponent(), Component::new);
            c.addFile(f);
        }
        return components;
    }

    public Map<String, Component> getComponents() { return components; }
    public String getJavaCommonPrefix() { return javaCommonPrefix; }

    /** 计算某文件的组件名 */
    String componentOf(SourceFile f) {
        String p = f.getPath();
        if ("java".equals(f.getLanguage()) && !javaCommonPrefix.isEmpty()) {
            String pkg = packageOf(p);              // com.omni.business.assistance.repoarch
            if (!pkg.isEmpty()) {
                String after = stripPrefix(pkg, javaCommonPrefix);
                if (!after.isEmpty()) return takeSegments(after, '.', options.getGroupDepth());
            }
        }
        String stripped = stripSourcePrefix(p);
        return takeSegments(stripped, '/', options.getGroupDepth());
    }

    /** 把一条 import 目标解析为组件名；无法归属返回 null */
    public String resolve(String rawImport, SourceFile from) {
        if (rawImport == null || rawImport.trim().isEmpty()) return null;
        String imp = rawImport.trim();
        // 去掉引号残留与通配符
        if (imp.endsWith(".*")) imp = imp.substring(0, imp.length() - 2);

        // 相对路径：基于当前文件目录解析
        if (imp.startsWith("./") || imp.startsWith("../") || imp.startsWith("/")) {
            String base = from.getPath();
            int slash = base.lastIndexOf('/');
            String dir = slash >= 0 ? base.substring(0, slash + 1) : "";
            String joined = normalizePath(dir + imp);
            SourceFile virtual = new SourceFile(joined, from.getLanguage());
            String comp = componentOf(virtual);
            return components.containsKey(comp) ? comp : null;
        }

        // Java 包：用公共前缀对齐模块层
        if ("java".equals(from.getLanguage()) && !javaCommonPrefix.isEmpty() && imp.contains(".")) {
            if (imp.startsWith(javaCommonPrefix)) {
                String after = stripPrefix(imp, javaCommonPrefix);
                String comp = takeSegments(after, '.', options.getGroupDepth());
                if (components.containsKey(comp)) return comp;
            }
            // 兜底：包名末段与某组件同名
            String tail = imp.substring(imp.lastIndexOf('.') + 1);
            if (components.containsKey(tail)) return tail;
        }

        // 通用：把分隔符统一为 /，尝试匹配任一文件的组件
        String pathLike = imp.replace('.', '/').replace('\\', '/');
        for (String comp : components.keySet()) {
            if (pathLike.equals(comp) || pathLike.startsWith(comp + "/") || pathLike.endsWith("/" + comp)) {
                return comp;
            }
        }
        return null;
    }

    // ---------- 辅助 ----------

    private void detectJavaCommonPrefix(List<SourceFile> files) {
        List<String[]> pkgs = new ArrayList<>();
        for (SourceFile f : files) {
            if ("java".equals(f.getLanguage())) {
                String pkg = packageOf(f.getPath());
                if (!pkg.isEmpty()) pkgs.add(pkg.split("\\."));
            }
        }
        if (pkgs.isEmpty()) { javaCommonPrefix = ""; return; }

        // 逐层取"多数段"：每层选出出现频次最高的段，若其占全部包 >=60% 则并入前缀，
        // 否则视为分裂点（模块层）并停止。这样个别短包（com.omni.Bootstrap）不会干扰。
        int maxLen = 0;
        for (String[] p : pkgs) maxLen = Math.max(maxLen, p.length);
        javaCommonPrefix = "";
        for (int d = 0; d < maxLen - 1; d++) {
            Map<String, Integer> freq = new HashMap<>();
            for (String[] p : pkgs) {
                if (p.length > d + 1) {
                    String seg = p[d];
                    freq.put(seg, freq.getOrDefault(seg, 0) + 1);
                }
            }
            if (freq.isEmpty()) break;
            Map.Entry<String, Integer> top = null;
            for (Map.Entry<String, Integer> e : freq.entrySet()) {
                if (top == null || e.getValue() > top.getValue()) top = e;
            }
            if (top.getValue() * 10 < pkgs.size() * 6) break;   // 多数段 < 60%，停止
            javaCommonPrefix = javaCommonPrefix.isEmpty() ? top.getKey() : javaCommonPrefix + "." + top.getKey();
        }
    }

    /** 从 src/main/java/com/omni/X.java 提取 com.omni */
    private String packageOf(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        String rest = null;
        for (String pre : SRC_PREFIXES) {
            if (lower.startsWith(pre.toLowerCase(Locale.ROOT))) { rest = path.substring(pre.length()); break; }
        }
        if (rest == null) rest = path;
        int slash = rest.lastIndexOf('/');
        return slash > 0 ? rest.substring(0, slash).replace('/', '.') : "";
    }

    private String trimLast(String pkg) {
        int i = pkg.lastIndexOf('.');
        return i > 0 ? pkg.substring(0, i) : "";
    }

    private String stripPrefix(String value, String prefix) {
        if (prefix.isEmpty()) return value;
        if (value.equals(prefix)) return "";
        if (value.startsWith(prefix + ".")) return value.substring(prefix.length() + 1);
        if (value.startsWith(prefix + "/")) return value.substring(prefix.length() + 1);
        return value;
    }

    private String stripSourcePrefix(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        for (String pre : SRC_PREFIXES) {
            if (lower.startsWith(pre.toLowerCase(Locale.ROOT))) return path.substring(pre.length());
        }
        return path;
    }

    private String takeSegments(String value, char sep, int depth) {
        String[] parts = value.split(java.util.regex.Pattern.quote(String.valueOf(sep)));
        if (parts.length == 0) return "root";
        StringBuilder sb = new StringBuilder();
        int n = Math.min(depth, parts.length);
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(sep == '/' ? "/" : ".");
            sb.append(parts[i]);
        }
        String s = sb.toString();
        return s.isEmpty() ? "root" : s;
    }

    /** 归一化相对路径中的 . 与 .. */
    private String normalizePath(String p) {
        Deque<String> stack = new ArrayDeque<>();
        for (String seg : p.replace('\\', '/').split("/")) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (seg.equals("..")) { if (!stack.isEmpty()) stack.removeLast(); }
            else stack.addLast(seg);
        }
        return String.join("/", stack);
    }
}
