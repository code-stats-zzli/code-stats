package com.omni.business.assistance.workbench.env.service;

import com.omni.framework.spring.annotation.Service;
import com.omni.framework.util.JsonUtil;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 工作台环境扫描：发现本机 JDK / Maven 安装目录，供运行与构建配置直接选用。
 *
 * <p>扫描范围受控：环境变量 + PATH + 项目根目录及其若干祖先目录，最大深度 3，
 * 不做全盘递归，避免页面首次加载时卡顿。</p>
 */
@Service
public class EnvService {

    private static final int MAX_RESULTS = 8;
    private static final int MAX_DEPTH = 3;

    /** POST /workbench/api/env/scan */
    public String scan(String root) {
        String projectRoot = root == null || root.trim().isEmpty()
                ? System.getProperty("user.dir") : root.trim();

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("success", true);

        Map<String, Object> current = new LinkedHashMap<String, Object>();
        current.put("javaHome", System.getProperty("java.home", ""));
        current.put("envJavaHome", env("JAVA_HOME"));
        current.put("envMavenHome", firstEnv("MAVEN_HOME", "M2_HOME"));
        current.put("userDir", System.getProperty("user.dir", ""));
        out.put("current", current);

        Set<String> jdkHomes = new LinkedHashSet<String>();
        addHome(jdkHomes, norm(current.get("javaHome")));
        addHome(jdkHomes, norm(current.get("envJavaHome")));
        Set<String> mavenHomes = new LinkedHashSet<String>();
        addHome(mavenHomes, norm(current.get("envMavenHome")));
        collectFromPath(jdkHomes, mavenHomes);
        collectFromRoots(projectRoot, jdkHomes, mavenHomes);

        out.put("jdks", describeJdks(jdkHomes));
        out.put("mavens", describeMavens(mavenHomes));
        out.put("project", projectInfo(projectRoot));
        return JsonUtil.toJson(out);
    }

    private static String env(String name) {
        String v = System.getenv(name);
        return v == null ? "" : v;
    }

    private static String firstEnv(String... names) {
        for (String n : names) {
            String v = env(n);
            if (!v.isEmpty()) return v;
        }
        return "";
    }

    private static String norm(Object value) {
        if (value == null) return "";
        String s = String.valueOf(value).trim();
        if (s.isEmpty()) return "";
        try {
            return Paths.get(s).toAbsolutePath().normalize().toString();
        } catch (InvalidPathException e) {
            return s;
        }
    }

    private static boolean addHome(Set<String> homes, String path) {
        String p = norm(path);
        if (p.isEmpty()) return false;
        return homes.add(p);
    }

    private static void collectFromPath(Set<String> jdkHomes, Set<String> mavenHomes) {
        String path = firstEnv("Path", "PATH");
        if (path.isEmpty()) return;
        for (String entry : path.split(File.pathSeparator)) {
            String e = entry == null ? "" : entry.trim().replaceAll("^\"|\"$", "");
            if (e.isEmpty()) continue;
            Path dir = Paths.get(e);
            if (Files.isRegularFile(dir.resolve("java.exe")) || Files.isRegularFile(dir.resolve("java"))) {
                addHome(jdkHomes, dir.getParent() == null ? dir.toString() : dir.getParent().toString());
            }
            if (Files.isRegularFile(dir.resolve("mvn.cmd")) || Files.isRegularFile(dir.resolve("mvn"))) {
                addHome(mavenHomes, dir.getParent() == null ? dir.toString() : dir.getParent().toString());
            }
        }
    }

    private static void collectFromRoots(String projectRoot, Set<String> jdkHomes, Set<String> mavenHomes) {
        Path start = null;
        try { start = Paths.get(projectRoot).toAbsolutePath().normalize(); }
        catch (InvalidPathException e) { return; }

        List<Path> roots = new ArrayList<Path>();
        Path p = start;
        for (int i = 0; i < 4 && p != null; i++) {
            roots.add(p);
            p = p.getParent();
        }
        for (Path root : roots) {
            if (jdkHomes.size() >= MAX_RESULTS && mavenHomes.size() >= MAX_RESULTS) break;
            try (Stream<Path> walk = Files.walk(root, MAX_DEPTH)) {
                walk.filter(Files::isDirectory).forEach(dir -> {
                    if (Files.isRegularFile(dir.resolve("bin").resolve("javac.exe"))
                            || Files.isRegularFile(dir.resolve("bin").resolve("javac"))) {
                        addHome(jdkHomes, dir.toString());
                    }
                    if (Files.isRegularFile(dir.resolve("bin").resolve("mvn.cmd"))
                            || Files.isRegularFile(dir.resolve("bin").resolve("mvn"))) {
                        addHome(mavenHomes, dir.toString());
                    }
                });
            } catch (Exception ignored) {
                // 无权限或目录不存在时跳过，不影响接口返回
            }
        }
    }

    private static List<Map<String, Object>> describeJdks(Set<String> homes) {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        int n = 0;
        for (String home : homes) {
            if (n++ >= MAX_RESULTS) break;
            String version = readJavaVersion(Paths.get(home));
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("path", home);
            item.put("version", version);
            item.put("label", version.isEmpty()
                    ? ("JDK · " + Paths.get(home).getFileName())
                    : ("JDK " + version + " · " + Paths.get(home).getFileName()));
            list.add(item);
        }
        return list;
    }

    private static List<Map<String, Object>> describeMavens(Set<String> homes) {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        int n = 0;
        for (String home : homes) {
            if (n++ >= MAX_RESULTS) break;
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("path", home);
            item.put("version", "");
            item.put("label", "Maven · " + Paths.get(home).getFileName());
            list.add(item);
        }
        return list;
    }

    private static String readJavaVersion(Path home) {
        try {
            Path release = home.resolve("release");
            if (Files.isRegularFile(release)) {
                for (String line : Files.readAllLines(release, StandardCharsets.UTF_8)) {
                    if (line.startsWith("JAVA_VERSION=")) {
                        return line.substring("JAVA_VERSION=".length()).replace("\"", "").trim();
                    }
                }
            }
        } catch (Exception ignored) { }
        return "";
    }

    private static Map<String, Object> projectInfo(String root) {
        Map<String, Object> p = new LinkedHashMap<String, Object>();
        p.put("root", norm(root));
        try {
            Path pom = Paths.get(root).resolve("pom.xml");
            p.put("hasPom", Files.isRegularFile(pom));
            if (Files.isRegularFile(pom)) {
                String text = new String(Files.readAllBytes(pom), StandardCharsets.UTF_8);
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("<artifactId>\\s*([^<]+?)\\s*</artifactId>")
                        .matcher(text);
                if (m.find()) p.put("name", m.group(1).trim());
            }
        } catch (Exception e) {
            p.put("hasPom", false);
        }
        if (!p.containsKey("name")) p.put("name", Paths.get(norm(root)).getFileName().toString());
        p.put("os", System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") ? "windows" : "unix");
        return p;
    }
}
