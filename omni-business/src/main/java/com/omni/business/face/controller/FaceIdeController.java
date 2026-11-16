package com.omni.business.face.controller;

// ============================================================
// ★ 仅需核对下面这 6 行 import 是否与你项目里现有 Controller 一致：
//   依据 merge(70).txt 中 servlet.class=com.omni.framework.spring.mvc.DispatcherServlet
//   推断注解包为 com.omni.framework.spring.mvc.annotation.*
//   若你的框架实际包名不同（如 com.omni.framework.web.bind.annotation.*），
//   只改这 6 行，方法体无需任何改动。
// ============================================================
import com.omni.framework.spring.annotation.RequestMapping;

import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.RequestParam;
import com.omni.framework.spring.annotation.RestController;

import com.omni.business.face.ide.IdeConfigStore;
import com.omni.business.face.ide.MavenProcessManager;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * WEB-IDE 后端接口
 *
 * 路由前缀：/face/api/ide
 *
 * 会被 application.properties 中 scan.packages=com.omni.**.controller 自动扫描。
 *
 * 接口清单：
 *   GET  /projects                 项目列表
 *   GET  /tree?path=               目录树（单层懒加载）
 *   GET  /file?path=               读文件
 *   POST /file                     写文件
 *   GET  /run-config               读运行配置
 *   POST /run-config               保存运行配置
 *   GET  /jdk-maven                读 JDK/Maven 配置
 *   POST /jdk-maven                保存 JDK/Maven 配置
 *   POST /lifecycle                Maven 生命周期
 *   POST /run                      运行 Java main
 *   GET  /console?sessionId=       拉取控制台增量
 *   POST /stop                     停止进程
 *
 * 导入接口 /face/api/code/import/execute 复用现有 CodeAnalysisController，不在此重复。
 */
@RestController
@RequestMapping("/face/api/ide")
public class FaceIdeController {

    // =========================================================
    // 项目根目录（IDE 侧栏“项目”列表的父目录）
    // 优先级：-Domni.ide.rootDir > 环境变量 OMNI_IDE_ROOT > 默认值
    // 默认值与 config.yaml 中 rootDir 对齐
    // =========================================================
    private static Path rootDir() {
        String r = System.getProperty("omni.ide.rootDir");
        if (r == null || r.isEmpty()) r = System.getenv("OMNI_IDE_ROOT");
        if (r == null || r.isEmpty()) r = "D:/work/git/code-stats";
        return Paths.get(r).toAbsolutePath().normalize();
    }

    // =========================================================
    // 项目列表
    // =========================================================
    @RequestMapping("/projects")
    public List<Map<String, Object>> projects() throws IOException {
        Path root = rootDir();
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        if (!Files.isDirectory(root)) return list;

        List<Path> dirs;
        try (Stream<Path> s = Files.list(root)) {
            dirs = s.filter(Files::isDirectory)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .collect(Collectors.toList());
        }
        for (int i = 0; i < dirs.size(); i++) {
            Path p = dirs.get(i);
            Map<String, Object> m = new HashMap<String, Object>(2);
            m.put("name", p.getFileName().toString());
            m.put("path", toUnix(p));
            list.add(m);
        }
        return list;
    }

    // =========================================================
    // 目录树（单层懒加载，前端展开时按需再请求子目录）
    // =========================================================
    @RequestMapping("/tree")
    public Map<String, Object> tree(@RequestParam(value = "path", required = false) String path)
            throws IOException {
        Path target = (path == null || path.isEmpty()) ? rootDir() : safeResolve(path);
        if (!Files.isDirectory(target)) {
            throw new IllegalArgumentException("Not a directory: " + target);
        }

        Map<String, Object> node = new HashMap<String, Object>(5);
        node.put("path", toUnix(target));
        node.put("name", target.getFileName() == null
                ? target.toString() : target.getFileName().toString());
        node.put("directory", true);

        List<Path> children;
        try (Stream<Path> s = Files.list(target)) {
            children = s.sorted(new Comparator<Path>() {
                public int compare(Path a, Path b) {
                    boolean da = Files.isDirectory(a), db = Files.isDirectory(b);
                    if (da != db) return da ? -1 : 1;
                    return a.getFileName().toString()
                            .compareToIgnoreCase(b.getFileName().toString());
                }
            }).collect(Collectors.toList());
        }

        List<Map<String, Object>> childList = new ArrayList<Map<String, Object>>(children.size());
        for (int i = 0; i < children.size(); i++) {
            Path p = children.get(i);
            boolean isDir = Files.isDirectory(p);
            Map<String, Object> c = new HashMap<String, Object>(4);
            c.put("path", toUnix(p));
            c.put("name", p.getFileName().toString());
            c.put("directory", isDir);
            if (isDir) {
                boolean hasChildren;
                try (Stream<Path> sub = Files.list(p)) {
                    hasChildren = sub.findAny().isPresent();
                } catch (IOException e) {
                    hasChildren = false;
                }
                c.put("hasChildren", hasChildren);
            } else {
                long size = 0L;
                try { size = Files.size(p); } catch (IOException ignored) {}
                c.put("size", size);
            }
            childList.add(c);
        }
        node.put("hasChildren", !childList.isEmpty());
        node.put("children", childList);
        return node;
    }

    // =========================================================
    // 文件读写
    // =========================================================
    @RequestMapping("/file")
    public Map<String, Object> readFile(@RequestParam("path") String path) throws IOException {
        Path p = safeResolve(path);
        if (!Files.isRegularFile(p)) {
            throw new IllegalArgumentException("Not a file: " + p);
        }
        long size = Files.size(p);
        if (size > 5L * 1024 * 1024) {
            throw new IllegalArgumentException("File too large (>5MB): " + p);
        }
        String content = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        Map<String, Object> r = new HashMap<String, Object>(3);
        r.put("path", toUnix(p));
        r.put("content", content);
        r.put("encoding", "UTF-8");
        return r;
    }

    @RequestMapping("/file")
    public Map<String, Object> saveFile(@RequestBody Map<String, Object> body)
            throws IOException {
        String path = String.valueOf(body.get("path"));
        String content = String.valueOf(body.get("content"));
        Path p = safeResolve(path);
        Path parent = p.getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.write(p, content.getBytes(StandardCharsets.UTF_8));
        Map<String, Object> r = new HashMap<String, Object>(2);
        r.put("ok", true);
        r.put("path", toUnix(p));
        return r;
    }

    // =========================================================
    // 运行配置
    // =========================================================
    @RequestMapping("/run-config")
    public Map<String, Object> getRunConfig() {
        return IdeConfigStore.loadRunConfig();
    }

    @RequestMapping("/run-config")
    public Map<String, Object> saveRunConfig(@RequestBody Map<String, Object> body) {
        IdeConfigStore.saveRunConfig(body);
        return ok();
    }

    // =========================================================
    // JDK / Maven 配置
    // =========================================================
    @RequestMapping("/jdk-maven")
    public Map<String, Object> getJdkMaven() {
        return IdeConfigStore.loadJdkMaven();
    }

    @RequestMapping("/jdk-maven")
    public Map<String, Object> saveJdkMaven(@RequestBody Map<String, Object> body) {
        IdeConfigStore.saveJdkMaven(body);
        return ok();
    }

    // =========================================================
    // Maven 生命周期
    // =========================================================
    @RequestMapping("/lifecycle")
    public Map<String, Object> lifecycle(@RequestBody Map<String, Object> body) {
        String project = String.valueOf(body.getOrDefault("project", ""));
        String phase   = String.valueOf(body.getOrDefault("phase", ""));
        if (project.isEmpty() || phase.isEmpty()) {
            throw new IllegalArgumentException("project and phase required");
        }
        Path projectDir = safeResolve(project);
        if (!Files.isDirectory(projectDir)) {
            throw new IllegalArgumentException("Not a project dir: " + projectDir);
        }

        Map<String, Object> jdk = IdeConfigStore.loadJdkMaven();
        String mvn = resolveMvn(jdk);
        String javaHome = String.valueOf(jdk.getOrDefault("javaHome", ""));

        List<String> cmd = new ArrayList<String>();
        cmd.add(mvn);
        cmd.add(phase);
        cmd.add("-f");
        cmd.add(projectDir.resolve("pom.xml").toString());

        Map<String, String> env = new HashMap<String, String>();
        if (!javaHome.isEmpty()) env.put("JAVA_HOME", javaHome);

        String sessionId = MavenProcessManager.start(
                cmd, projectDir.toFile(), env,
                "\u25b6 mvn " + phase + " @ " + projectDir.getFileName());

        Map<String, Object> r = new HashMap<String, Object>(1);
        r.put("sessionId", sessionId);
        return r;
    }

    // =========================================================
    // 运行 Java main
    // =========================================================
    @RequestMapping("/run")
    public Map<String, Object> runMain(@RequestBody Map<String, Object> body) {
        String project     = String.valueOf(body.getOrDefault("project", ""));
        String mainClass   = String.valueOf(body.getOrDefault("mainClass", ""));
        String vmArgs      = String.valueOf(body.getOrDefault("vmArgs", ""));
        String programArgs = String.valueOf(body.getOrDefault("programArgs", ""));
        String workDir     = String.valueOf(body.getOrDefault("workDir", ""));

        if (project.isEmpty() || mainClass.isEmpty()) {
            throw new IllegalArgumentException("project and mainClass required");
        }
        Path projectDir = safeResolve(project);
        Path runDir = (workDir == null || workDir.isEmpty())
                ? projectDir : safeResolve(workDir);
        if (!Files.isDirectory(runDir)) {
            throw new IllegalArgumentException("Not a work dir: " + runDir);
        }

        Map<String, Object> jdk = IdeConfigStore.loadJdkMaven();
        String javaHome = String.valueOf(jdk.getOrDefault("javaHome", ""));
        String javaExe = javaHome.isEmpty()
                ? "java"
                : Paths.get(javaHome, "bin", isWindows() ? "java.exe" : "java").toString();

        // classpath：target/classes + target/dependency/*（mvn dependency:copy-dependencies 产物）
        String cpSep = isWindows() ? ";" : ":";
        String cp = projectDir.resolve("target").resolve("classes").toString()
                + cpSep
                + projectDir.resolve("target").resolve("dependency").resolve("*").toString();

        List<String> cmd = new ArrayList<String>();
        cmd.add(javaExe);
        cmd.add("-cp");
        cmd.add(cp);
        if (vmArgs != null && !vmArgs.isEmpty()) cmd.addAll(splitArgs(vmArgs));
        cmd.add(mainClass);
        if (programArgs != null && !programArgs.isEmpty()) cmd.addAll(splitArgs(programArgs));

        Map<String, String> env = new HashMap<String, String>();
        if (!javaHome.isEmpty()) env.put("JAVA_HOME", javaHome);

        String sessionId = MavenProcessManager.start(
                cmd, runDir.toFile(), env,
                "\u25b6 java " + mainClass);

        Map<String, Object> r = new HashMap<String, Object>(1);
        r.put("sessionId", sessionId);
        return r;
    }

    // =========================================================
    // 控制台拉取 / 停止
    // =========================================================
    @RequestMapping("/console")
    public Map<String, Object> console(@RequestParam("sessionId") String sessionId) {
        return MavenProcessManager.poll(sessionId);
    }

    @RequestMapping("/stop")
    public Map<String, Object> stop(@RequestBody Map<String, Object> body) {
        String sid = String.valueOf(body.get("sessionId"));
        MavenProcessManager.stop(sid);
        return ok();
    }

    // =========================================================
    // 内部工具
    // =========================================================
    private static Map<String, Object> ok() {
        Map<String, Object> r = new HashMap<String, Object>(1);
        r.put("ok", true);
        return r;
    }

    private static String toUnix(Path p) {
        return p.toString().replace(File.separatorChar, '/');
    }

    private Path safeResolve(String path) {
        Path root = rootDir();
        Path p = Paths.get(path).toAbsolutePath().normalize();
        if (!p.startsWith(root)) {
            throw new IllegalArgumentException("Path escapes root: " + p);
        }
        return p;
    }

    private static String resolveMvn(Map<String, Object> jdk) {
        String home = String.valueOf(jdk.getOrDefault("mavenHome", ""));
        if (home != null && !home.isEmpty()) {
            return Paths.get(home, "bin", isWindows() ? "mvn.cmd" : "mvn").toString();
        }
        return isWindows() ? "mvn.cmd" : "mvn";
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    /** 按空白拆参数，支持单/双引号包裹 */
    private static List<String> splitArgs(String raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null || raw.isEmpty()) return out;
        boolean inS = false, inD = false;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\'' && !inD) { inS = !inS; continue; }
            if (c == '"'  && !inS) { inD = !inD; continue; }
            if (Character.isWhitespace(c) && !inS && !inD) {
                if (sb.length() > 0) { out.add(sb.toString()); sb.setLength(0); }
            } else {
                sb.append(c);
            }
        }
        if (sb.length() > 0) out.add(sb.toString());
        return out;
    }
}

