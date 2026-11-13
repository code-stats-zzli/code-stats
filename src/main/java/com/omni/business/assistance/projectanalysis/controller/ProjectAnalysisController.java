package com.omni.business.assistance.projectanalysis.controller;

import com.omni.business.assistance.projectanalysis.model.ProjectConfig;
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

@Controller
@RequestMapping("/project/api")
public class ProjectAnalysisController {

    @Autowired
    private ProjectRunnerService runnerService;

    @Autowired
    private ProjectTaskManager taskManager;

    /**
     * 获取文件树。
     * rootDir 为空时默认使用服务器工作目录（System.getProperty("user.dir")），
     * 这样前端首次打开「项目运行」时就能直接看到服务器项目目录。
     */
    @RequestMapping("/tree")
    @ResponseBody
    public String getFileTree(@RequestParam(value = "rootDir", required = false) String rootDir) {
        if (rootDir == null || rootDir.trim().isEmpty()) {
            rootDir = System.getProperty("user.dir");
        }
        Path root = Paths.get(rootDir);
        if (!Files.exists(root) || !Files.isDirectory(root)) {
            return JsonUtil.toJson(Collections.emptyList());
        }

        Set<String> ignoreDirs = new HashSet<>(Arrays.asList(
                "target", ".git", ".idea", "node_modules", "dist", "build", ".codestats"
        ));
        return JsonUtil.toJson(buildTree(root.toFile(), root.toString(), ignoreDirs));
    }

    private List<Map<String, Object>> buildTree(File dir, String rootPath, Set<String> ignoreDirs) {
        List<Map<String, Object>> list = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null) return list;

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
            if (f.isDirectory()) node.put("children", buildTree(f, rootPath, ignoreDirs));
            list.add(node);
        }
        return list;
    }

    @RequestMapping("/file/read")
    @ResponseBody
    public String readFile(@RequestParam("path") String path) {
        try {
            Path p = Paths.get(path);
            if (!Files.isRegularFile(p)) return "{}";
            String content = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            return JsonUtil.toJson(Map.of("success", true, "content", content));
        } catch (Exception e) {
            return JsonUtil.toJson(Map.of("success", false, "error", e.getMessage()));
        }
    }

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

    // ==================== 配置管理 ====================

    @RequestMapping("/config/load")
    @ResponseBody
    public String loadConfig(@RequestParam("rootDir") String rootDir) {
        return JsonUtil.toJson(runnerService.loadConfig(rootDir));
    }

    @RequestMapping("/config/save")
    @ResponseBody
    public String saveConfig(@RequestBody Map<String, Object> req) {
        try {
            String rootDir = (String) req.get("rootDir");
            ProjectConfig config = JsonUtil.parseJson(JsonUtil.toJson(req.get("config")), ProjectConfig.class);
            runnerService.saveConfig(rootDir, config);
            return JsonUtil.toJson(Map.of("success", true));
        } catch (Exception e) {
            return JsonUtil.toJson(Map.of("success", false, "error", e.getMessage()));
        }
    }

    // ==================== 执行与扫描 ====================

    @RequestMapping("/maven/scan")
    @ResponseBody
    public String scanMaven(@RequestBody Map<String, String> req) {
        String rootDir = req.get("rootDir");
        String mvnPath = req.get("mvnPath");
        String javaHome = req.get("javaHome");
        List<String> deps = runnerService.scanMavenDependencies(rootDir, mvnPath, javaHome);
        return JsonUtil.toJson(Map.of("success", true, "dependencies", deps));
    }

    @RequestMapping("/maven/run")
    @ResponseBody
    public String runMaven(@RequestBody Map<String, String> req) {
        String rootDir = req.get("rootDir");
        String command = req.get("command");
        String javaHome = req.get("javaHome");
        ProjectConfig config = runnerService.loadConfig(rootDir);

        String taskId = runnerService.runCommandAsync("maven", rootDir, command, javaHome, config);
        return JsonUtil.toJson(Map.of("success", true, "taskId", taskId));
    }

    @RequestMapping("/java/run")
    @ResponseBody
    public String runJava(@RequestBody Map<String, String> req) {
        String classPath = req.get("classPath");
        String mainClass = req.get("mainClass");
        String javaHome = req.get("javaHome");
        String rootDir = req.get("rootDir");

        ProjectConfig config = runnerService.loadConfig(rootDir);

        StringBuilder cpBuilder = new StringBuilder();
        cpBuilder.append(classPath);

        if (config.getExternalLibraries() != null && !config.getExternalLibraries().isEmpty()) {
            for (String lib : config.getExternalLibraries()) {
                cpBuilder.append(File.pathSeparator).append(lib);
            }
        }
        if (config.getMavenDependencies() != null && !config.getMavenDependencies().isEmpty()) {
            for (String mvnDep : config.getMavenDependencies()) {
                cpBuilder.append(File.pathSeparator).append(mvnDep);
            }
        }

        String finalClassPath = cpBuilder.toString();
        String cmd = "java -cp \"" + finalClassPath + "\" " + mainClass;

        String taskId = runnerService.runCommandAsync("java", rootDir, cmd, javaHome, config);
        return JsonUtil.toJson(Map.of("success", true, "taskId", taskId));
    }

    @RequestMapping("/task/log")
    @ResponseBody
    public String getTaskLog(@RequestParam("taskId") String taskId) {
        ProjectTask task = taskManager.getTask(taskId);
        if (task == null) return JsonUtil.toJson(Map.of("success", false, "error", "任务不存在"));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("state", task.getState());
        res.put("logs", task.getLogs());
        return JsonUtil.toJson(res);
    }

    @RequestMapping("/jdk/list")
    @ResponseBody
    public String listJdks() {
        List<Map<String, String>> jdks = new ArrayList<>();
        String currentJava = System.getProperty("java.home");
        jdks.add(Map.of("path", currentJava, "version", System.getProperty("java.version")));
        String envJavaHome = System.getenv("JAVA_HOME");
        if (envJavaHome != null && !envJavaHome.equals(currentJava)) {
            jdks.add(Map.of("path", envJavaHome, "version", "System"));
        }
        return JsonUtil.toJson(jdks);
    }
}