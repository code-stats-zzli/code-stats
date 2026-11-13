package com.omni.business.assistance.projectanalysis.controller;

import com.omni.business.assistance.projectanalysis.model.ProjectTask;
import com.omni.business.assistance.projectanalysis.service.ProjectRunnerService;
import com.omni.business.assistance.projectanalysis.service.ProjectTaskManager;
import com.omni.framework.spring.annotation.*;
import com.omni.framework.util.JsonUtil;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * 项目分析控制器（IDE 核心 API）
 */
@Controller
@RequestMapping("/project/api")
public class ProjectAnalysisController {

    @Autowired
    private ProjectRunnerService runnerService;

    @Autowired
    private ProjectTaskManager taskManager;

    /**
     * 获取文件树（忽略 target, .git, .idea, node_modules）
     */
    @RequestMapping("/tree")
    @ResponseBody
    public String getFileTree(@RequestParam("rootDir") String rootDir) {
        if (rootDir == null || rootDir.trim().isEmpty()) {
            return JsonUtil.toJson(Collections.emptyList());
        }
        Path root = Paths.get(rootDir);
        if (!Files.exists(root) || !Files.isDirectory(root)) {
            return JsonUtil.toJson(Collections.emptyList());
        }

        Set<String> ignoreDirs = new HashSet<>(Arrays.asList("target", ".git", ".idea", "node_modules", "dist", "build"));
        return JsonUtil.toJson(buildTree(root.toFile(), root.toString(), ignoreDirs));
    }

    private List<Map<String, Object>> buildTree(File dir, String rootPath, Set<String> ignoreDirs) {
        List<Map<String, Object>> list = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null) return list;

        // 目录排前面，文件排后面，然后按字母排序
        Arrays.sort(files, (a, b) -> {
            if (a.isDirectory() && !b.isDirectory()) return -1;
            if (!a.isDirectory() && b.isDirectory()) return 1;
            return a.getName().compareToIgnoreCase(b.getName());
        });

        for (File f : files) {
            if (f.isDirectory() && ignoreDirs.contains(f.getName())) continue;

            Map<String, Object> node = new LinkedHashMap<>();
            node.put("name", f.getName());
            node.put("path", f.getAbsolutePath());
            node.put("isDir", f.isDirectory());
            
            if (f.isDirectory()) {
                node.put("children", buildTree(f, rootPath, ignoreDirs));
            }
            list.add(node);
        }
        return list;
    }

    /**
     * 读取文件内容
     */
    @RequestMapping("/file/read")
    @ResponseBody
    public String readFile(@RequestParam("path") String path) {
        try {
            Path p = Paths.get(path);
            if (!Files.isRegularFile(p)) return "{}";
            String content = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            Map<String, Object> res = new HashMap<>();
            res.put("success", true);
            res.put("content", content);
            return JsonUtil.toJson(res);
        } catch (Exception e) {
            return JsonUtil.toJson(Map.of("success", false, "error", e.getMessage()));
        }
    }

    /**
     * 保存文件内容
     */
    @RequestMapping("/file/save")
    @ResponseBody
    public String saveFile(@RequestBody Map<String, String> req) {
        try {
            String path = req.get("path");
            String content = req.get("content");
            Files.write(Paths.get(path), content.getBytes(StandardCharsets.UTF_8));
            return JsonUtil.toJson(Map.of("success", true));
        } catch (Exception e) {
            return JsonUtil.toJson(Map.of("success", false, "error", e.getMessage()));
        }
    }

    /**
     * 执行 Maven 命令
     */
    @RequestMapping("/maven/run")
    @ResponseBody
    public String runMaven(@RequestBody Map<String, String> req) {
        String rootDir = req.get("rootDir");
        String command = req.get("command"); // 例如 mvn clean package
        String javaHome = req.get("javaHome");
        
        String taskId = runnerService.runCommandAsync("maven", rootDir, command, javaHome);
        return JsonUtil.toJson(Map.of("success", true, "taskId", taskId));
    }

    /**
     * 运行 Java 类
     */
    @RequestMapping("/java/run")
    @ResponseBody
    public String runJava(@RequestBody Map<String, String> req) {
        String classPath = req.get("classPath"); // 例如 target/classes;lib/*
        String mainClass = req.get("mainClass");
        String javaHome = req.get("javaHome");
        String rootDir = req.get("rootDir");

        String cmd = "java -cp \"" + classPath + "\" " + mainClass;
        String taskId = runnerService.runCommandAsync("java", rootDir, cmd, javaHome);
        return JsonUtil.toJson(Map.of("success", true, "taskId", taskId));
    }

    /**
     * 轮询任务日志
     */
    @RequestMapping("/task/log")
    @ResponseBody
    public String getTaskLog(@RequestParam("taskId") String taskId) {
        ProjectTask task = taskManager.getTask(taskId);
        if (task == null) {
            return JsonUtil.toJson(Map.of("success", false, "error", "任务不存在"));
        }
        
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("state", task.getState());
        res.put("logs", task.getLogs());
        return JsonUtil.toJson(res);
    }

    /**
     * 扫描系统 JDK（简单实现：解析 JAVA_HOME 及 PATH）
     */
    @RequestMapping("/jdk/list")
    @ResponseBody
    public String listJdks() {
        List<Map<String, String>> jdks = new ArrayList<>();
        // 当前 JVM
        String currentJava = System.getProperty("java.home");
        jdks.add(Map.of("path", currentJava, "version", System.getProperty("java.version")));
        
        // 系统 JAVA_HOME
        String envJavaHome = System.getenv("JAVA_HOME");
        if (envJavaHome != null && !envJavaHome.equals(currentJava)) {
            jdks.add(Map.of("path", envJavaHome, "version", "System"));
        }
        return JsonUtil.toJson(jdks);
    }
}