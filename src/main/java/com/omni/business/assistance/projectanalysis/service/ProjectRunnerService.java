package com.omni.business.assistance.projectanalysis.service;

import com.omni.business.assistance.projectanalysis.model.ProjectTask;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 项目运行服务（执行 Maven 命令、启动 Java 进程）
 */
@Service
public class ProjectRunnerService {

    private static final Logger log = LoggerFactory.getLogger(ProjectRunnerService.class);

    @Autowired
    private ProjectTaskManager taskManager;

    /**
     * 异步执行外部命令
     */
    public String runCommandAsync(String taskType, String workingDir, String command, String javaHome) {
        ProjectTask task = taskManager.createTask(taskType);
        
        new Thread(() -> {
            try {
                ProcessBuilder pb = new ProcessBuilder();
                // 如果是 Windows，需要用 cmd 包装，否则无法执行如 mvn.cmd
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
}