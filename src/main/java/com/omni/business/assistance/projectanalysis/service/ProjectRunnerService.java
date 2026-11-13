package com.omni.business.assistance.projectanalysis.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.projectanalysis.model.ProjectConfig;
import com.omni.business.assistance.projectanalysis.model.ProjectTask;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

@Service
public class ProjectRunnerService {

    private static final Logger log = LoggerFactory.getLogger(ProjectRunnerService.class);
    private final ObjectMapper mapper = new ObjectMapper();

    @Autowired
    private ProjectTaskManager taskManager;

    public ProjectConfig loadConfig(String projectRoot) {
        Path configPath = Paths.get(projectRoot, "codestats.project.json");
        if (Files.exists(configPath)) {
            try {
                return mapper.readValue(configPath.toFile(), ProjectConfig.class);
            } catch (Exception e) {
                log.error("读取项目配置失败", e);
            }
        }
        return new ProjectConfig();
    }

    public void saveConfig(String projectRoot, ProjectConfig config) {
        Path configPath = Paths.get(projectRoot, "codestats.project.json");
        try {
            mapper.writerWithDefaultPrettyPrinter().writeValue(configPath.toFile(), config);
        } catch (Exception e) {
            log.error("保存项目配置失败", e);
        }
    }

    /**
     * 执行外部命令并打印完整命令到控制台日志
     */
    public String runCommandAsync(String taskType, String workingDir, String command, String javaHome, ProjectConfig config) {
        ProjectTask task = taskManager.createTask(taskType);
        
        new Thread(() -> {
            try {
                // 打印最终拼接的执行命令
                task.appendLog("> 执行目录: " + workingDir);
                task.appendLog("> 完整命令: " + command);
                task.appendLog("--------------------------------------------------");

                ProcessBuilder pb = new ProcessBuilder();
                boolean isWin = System.getProperty("os.name").toLowerCase().contains("win");
                if (isWin) {
                    pb.command("cmd.exe", "/c", command);
                } else {
                    pb.command("sh", "-c", command);
                }

                if (workingDir != null && !workingDir.isEmpty()) {
                    pb.directory(new File(workingDir));
                }

                if (javaHome != null && !javaHome.isEmpty()) {
                    pb.environment().put("JAVA_HOME", javaHome);
                    String path = pb.environment().get("PATH");
                    pb.environment().put("PATH", javaHome + File.separator + "bin" + File.pathSeparator + (path == null ? "" : path));
                }

                pb.redirectErrorStream(true);
                Process process = pb.start();

                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        task.appendLog(line);
                    }
                }

                int exitCode = process.waitFor();
                task.appendLog("========================================");
                task.appendLog("进程执行结束，退出码: " + exitCode);
                taskManager.finishTask(task.getTaskId(), exitCode == 0);

            } catch (Exception e) {
                task.appendLog("❌ 执行异常: " + e.getMessage());
                log.error("执行命令异常", e);
                taskManager.finishTask(task.getTaskId(), false);
            }
        }, "project-runner-" + task.getTaskId()).start();

        return task.getTaskId();
    }

    /**
     * 调用 mvn 自动扫描依赖
     */
    public List<String> scanMavenDependencies(String workingDir, String mvnPath, String javaHome) {
        List<String> deps = new ArrayList<>();
        try {
            String mvn = (mvnPath == null || mvnPath.isEmpty()) ? "mvn" : mvnPath;
            // 将依赖输出到临时文件
            Path tempFile = Files.createTempFile("mvn_deps_", ".txt");
            String cmd = String.format("\"%s\" dependency:build-classpath -Dmdep.outputFile=\"%s\"", mvn, tempFile.toAbsolutePath());
            
            ProcessBuilder pb = new ProcessBuilder();
            boolean isWin = System.getProperty("os.name").toLowerCase().contains("win");
            if (isWin) pb.command("cmd.exe", "/c", cmd);
            else pb.command("sh", "-c", cmd);
            
            pb.directory(new File(workingDir));
            if (javaHome != null && !javaHome.isEmpty()) {
                pb.environment().put("JAVA_HOME", javaHome);
            }
            pb.redirectErrorStream(true);
            Process p = pb.start();
            
            // 阻塞读取输出防止卡死
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                while (br.readLine() != null) {}
            }
            p.waitFor();
            
            if (Files.exists(tempFile)) {
                String content = new String(Files.readAllBytes(tempFile), StandardCharsets.UTF_8);
                if (content != null && !content.trim().isEmpty()) {
                    String[] paths = content.trim().split(File.pathSeparator);
                    for (String path : paths) {
                        if (!path.trim().isEmpty()) deps.add(path.trim());
                    }
                }
                Files.deleteIfExists(tempFile);
            }
        } catch (Exception e) {
            log.error("扫描Maven依赖失败", e);
        }
        return deps;
    }
}