package com.omni.business.assistance.workbench.env.service;

import com.omni.framework.spring.annotation.Service;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 运行环境扫描：自动发现本机（后端所在服务器）已安装的 JDK 与 Maven。
 *
 * <p>扫描策略：环境变量优先 → 已知安装目录浅层遍历（深度 ≤ 3，条目上限 600）→ 项目内 wrapper。
 * 全部为只读探测，不执行任何外部命令，避免启动开销与副作用。</p>
 */
@Service
public class EnvScanService {

    private static final int MAX_DEPTH = 3;
    private static final int MAX_ENTRIES = 600;

    public Map<String, Object> scan(String projectRoot) {
        String root = (projectRoot == null || projectRoot.trim().isEmpty())
                ? System.getProperty("user.dir") : projectRoot.trim();
        boolean windows = isWindows();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("projectRoot", root.replace('\\', '/'));
        result.put("os", windows ? "windows" : "unix");
        result.put("current", currentEnv());
        result.put("jdks", scanJdks(windows));
        result.put("mavens", scanMavens(windows));
        result.put("project", projectInfo(root));
        return result;
    }

    // ==================== 当前环境 ====================

    private Map<String, Object> currentEnv() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("javaHome", System.getProperty("java.home", ""));
        m.put("javaVersion", System.getProperty("java.version", ""));
        m.put("userDir", System.getProperty("user.dir", ""));
        String envJava = System.getenv("JAVA_HOME");
        m.put("envJavaHome", envJava == null ? "" : envJava);
        String mavenHome = System.getenv("MAVEN_HOME");
        if (mavenHome == null || mavenHome.isEmpty()) mavenHome = System.getenv("M2_HOME");
        m.put("envMavenHome", mavenHome == null ? "" : mavenHome);
        return m;
    }

    // ==================== JDK ====================

    private List<Map<String, Object>> scanJdks(boolean windows) {
        Set<String> found = new LinkedHashSet<>();
        List<Map<String, Object>> list = new ArrayList<>();

        addJdk(list, found, System.getProperty("java.home", ""), "运行环境");
        addJdk(list, found, System.getenv("JAVA_HOME"), "环境变量");

        List<String> bases = new ArrayList<>();
        if (windows) {
            bases.add("C:/Program Files/Java");
            bases.add("C:/Program Files/Eclipse Adoptium");
            bases.add("C:/Program Files/Eclipse Foundation");
            bases.add("C:/Program Files/Microsoft");
            bases.add("C:/Program Files/Zulu");
            bases.add("C:/Program Files/BellSoft");
            String home = System.getProperty("user.home", "");
            if (!home.isEmpty()) bases.add(home.replace('\\', '/') + "/.jdks");
            bases.add("D:/soft");
            bases.add("D:/java");
            bases.add("D:/tools");
            bases.add("C:/soft");
            // 常见开发盘位（浅层扫描，条目有上限）
            bases.add("D:/space");
            bases.add("D:/space/soft");
            bases.add("D:/work");
            bases.add("D:/dev");
            bases.add("D:/code");
            bases.add("D:/projects");
        } else {
            bases.add("/usr/lib/jvm");
            bases.add("/usr/java");
            bases.add("/opt/java");
            bases.add("/opt");
            bases.add("/usr/local");
            String home = System.getProperty("user.home", "");
            if (!home.isEmpty()) {
                bases.add(home + "/.sdkman/candidates/java");
                bases.add(home + "/.jdks");
            }
        }

        for (String base : bases) {
            for (String dir : shallowFind(base, "jdk", MAX_DEPTH)) {
                addJdk(list, found, dir, "自动扫描");
            }
        }
        return list;
    }

    private void addJdk(List<Map<String, Object>> list, Set<String> found, String path, String source) {
        if (path == null || path.trim().isEmpty()) return;
        String p = path.trim().replace('\\', '/');
        if (p.endsWith("/jre")) p = p.substring(0, p.length() - 4); // 老式 JDK 的 jre 子目录
        if (found.contains(p.toLowerCase())) return;
        if (!isJdkDir(p)) return;
        found.add(p.toLowerCase());

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("path", p);
        m.put("version", readJdkVersion(p));
        m.put("source", source);
        m.put("label", shortName(p) + (readJdkVersion(p).isEmpty() ? "" : " · " + readJdkVersion(p)));
        list.add(m);
    }

    private boolean isJdkDir(String dir) {
        String base = dir.replace('\\', '/');
        // 以 javac 判定 JDK，避免把纯 JRE 目录当成开发工具链
        File javac = new File(base, isWindows() ? "bin/javac.exe" : "bin/javac");
        return javac.isFile();
    }

    /** 优先读取 release 文件中的 JAVA_VERSION，读不到则回退到 dir 名 */
    private String readJdkVersion(String dir) {
        try {
            File release = new File(dir, "release");
            if (release.isFile()) {
                List<String> lines = Files.readAllLines(release.toPath(), StandardCharsets.UTF_8);
                for (String line : lines) {
                    if (line.startsWith("JAVA_VERSION=")) {
                        return line.substring("JAVA_VERSION=".length()).replace("\"", "").trim();
                    }
                }
            }
        } catch (Exception ignored) {}
        String name = shortName(dir);
        return name.replace("jdk-", "").replace("jdk", "");
    }

    // ==================== Maven ====================

    private List<Map<String, Object>> scanMavens(boolean windows) {
        Set<String> found = new LinkedHashSet<>();
        List<Map<String, Object>> list = new ArrayList<>();

        // 1) 环境变量
        addMaven(list, found, System.getenv("MAVEN_HOME"), "环境变量");
        addMaven(list, found, System.getenv("M2_HOME"), "环境变量");

        // 2) PATH 中的 mvn（仅解析 PATH，不执行命令）
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            for (String seg : pathEnv.split(File.pathSeparator)) {
                if (seg == null || seg.trim().isEmpty()) continue;
                File mvn = new File(seg, windows ? "mvn.cmd" : "mvn");
                if (mvn.isFile()) addMaven(list, found, seg, "PATH");
            }
        }

        // 3) 常见安装目录
        List<String> bases = new ArrayList<>();
        if (windows) {
            bases.add("C:/Program Files");
            bases.add("C:/Program Files/apache-maven");
            bases.add("D:/soft");
            bases.add("D:/tools");
            bases.add("D:/java");
            bases.add("C:/soft");
            bases.add("D:/space");
            bases.add("D:/space/soft");
            bases.add("D:/work");
            bases.add("D:/dev");
            bases.add("D:/code");
        } else {
            bases.add("/opt");
            bases.add("/usr/local");
            bases.add("/usr/share");
        }
        for (String base : bases) {
            for (String dir : shallowFind(base, "maven", MAX_DEPTH)) {
                addMaven(list, found, dir, "自动扫描");
            }
        }

        // 4) maven wrapper 缓存
        String home = System.getProperty("user.home", "");
        if (!home.isEmpty()) {
            String wrapper = home.replace('\\', '/') + "/.m2/wrapper/dists";
            for (String dir : shallowFind(wrapper, "maven", 5)) {
                String bin = dir + "/bin";
                addMaven(list, found, bin, "Wrapper 缓存");
            }
        }
        return list;
    }

    private void addMaven(List<Map<String, Object>> list, Set<String> found, String path, String source) {
        if (path == null || path.trim().isEmpty()) return;
        String p = path.trim().replace('\\', '/');
        if (p.endsWith("/")) p = p.substring(0, p.length() - 1);
        String dir = mavenHomeOf(p);
        if (dir == null) return;
        String key = dir.toLowerCase();
        if (found.contains(key)) return;
        found.add(key);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("path", dir);
        m.put("bin", dir + "/bin");
        m.put("version", mavenVersionOf(dir));
        m.put("source", source);
        m.put("label", shortName(dir) + (mavenVersionOf(dir).isEmpty() ? "" : " · " + mavenVersionOf(dir)));
        list.add(m);
    }

    /** 传入 maven 根目录或 bin 目录，返回根目录；无效返回 null */
    private String mavenHomeOf(String p) {
        File dir = new File(p);
        if (!dir.isDirectory()) return null;
        boolean hasMvn = new File(dir, isWindows() ? "mvn.cmd" : "mvn").isFile();
        if (hasMvn) {
            // 传入的是 bin 目录 → 上跳一级得到 MAVEN_HOME
            if ("bin".equalsIgnoreCase(dir.getName()) && dir.getParentFile() != null) {
                return dir.getParentFile().getAbsolutePath().replace('\\', '/');
            }
            return dir.getAbsolutePath().replace('\\', '/');
        }
        File bin = new File(dir, "bin");
        if (new File(bin, isWindows() ? "mvn.cmd" : "mvn").isFile()) {
            return dir.getAbsolutePath().replace('\\', '/');
        }
        return null;
    }

    /** 从 lib/maven-core-*.jar 推断版本 */
    private String mavenVersionOf(String home) {
        try {
            File lib = new File(home, "lib");
            File[] jars = lib.listFiles((d, name) -> name.startsWith("maven-core-") && name.endsWith(".jar"));
            if (jars != null && jars.length > 0) {
                return jars[0].getName().replace("maven-core-", "").replace(".jar", "");
            }
        } catch (Exception ignored) {}
        return "";
    }

    // ==================== 项目信息 ====================

    private Map<String, Object> projectInfo(String root) {
        Map<String, Object> m = new LinkedHashMap<>();
        File dir = new File(root);
        m.put("hasPom", new File(dir, "pom.xml").isFile());
        m.put("hasWrapper", isWindows() ? new File(dir, "mvnw.cmd").isFile() : new File(dir, "mvnw").isFile());
        m.put("hasLib", new File(dir, "lib").isDirectory());
        List<String> modules = new ArrayList<>();
        try {
            File pom = new File(dir, "pom.xml");
            if (pom.isFile()) {
                String xml = new String(Files.readAllBytes(pom.toPath()), StandardCharsets.UTF_8);
                java.util.regex.Matcher mm = java.util.regex.Pattern
                        .compile("<modules>([\\s\\S]*?)</modules>", java.util.regex.Pattern.CASE_INSENSITIVE)
                        .matcher(xml);
                if (mm.find()) {
                    java.util.regex.Matcher mod = java.util.regex.Pattern
                            .compile("<module>\\s*([^<]+)\\s*</module>", java.util.regex.Pattern.CASE_INSENSITIVE)
                            .matcher(mm.group(1));
                    while (mod.find()) modules.add(mod.group(1).trim());
                }
            }
        } catch (Exception ignored) {}
        m.put("modules", modules);
        return m;
    }

    // ==================== 工具 ====================

    /**
     * 在 base 下做浅层广度遍历，返回"候选目录"路径。
     * keyword 用于过滤目录名（如 jdk / maven），命中即加入结果且不再深入。
     */
    private List<String> shallowFind(String base, String keyword, int maxDepth) {
        List<String> out = new ArrayList<>();
        if (base == null) return out;
        File root = new File(base);
        if (!root.isDirectory()) return out;

        Deque<Object[]> queue = new ArrayDeque<>();
        queue.add(new Object[]{root, 0});
        int visited = 0;
        while (!queue.isEmpty() && visited < MAX_ENTRIES) {
            Object[] cur = queue.poll();
            File dir = (File) cur[0];
            int depth = (Integer) cur[1];
            visited++;

            String name = dir.getName().toLowerCase();
            boolean match = name.contains(keyword);
            boolean looksLikeJdk = isWindows()
                    ? new File(dir, "bin/java.exe").isFile()
                    : new File(dir, "bin/java").isFile();
            if (match || (looksLikeJdk && "jdk".equals(keyword))) {
                out.add(dir.getAbsolutePath().replace('\\', '/'));
                continue; // 命中后不再深入，避免把子目录重复收集
            }
            if (depth >= maxDepth) continue;

            File[] children = dir.listFiles();
            if (children == null) continue;
            for (File child : children) {
                if (!child.isDirectory()) continue;
                String n = child.getName();
                if (n.startsWith(".") && !"m2".equals(n)) continue;
                if (n.equals("node_modules") || n.equals("target")) continue;
                queue.add(new Object[]{child, depth + 1});
            }
        }
        return out;
    }

    private String shortName(String path) {
        if (path == null) return "";
        String p = path.replace('\\', '/');
        if (p.endsWith("/")) p = p.substring(0, p.length() - 1);
        int idx = p.lastIndexOf('/');
        return idx >= 0 ? p.substring(idx + 1) : p;
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }
}
