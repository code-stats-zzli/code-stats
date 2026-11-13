package com.omni.business.assistance.projectanalysis.service;

import com.omni.business.assistance.projectanalysis.model.ProjectTask;
import com.omni.framework.spring.annotation.Service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 异步任务管理器
 */
@Service
public class ProjectTaskManager {

    private final Map<String, ProjectTask> tasks = new ConcurrentHashMap<>();

    public ProjectTask createTask(String type) {
        String taskId = UUID.randomUUID().toString().replace("-", "");
        ProjectTask task = new ProjectTask(taskId, type);
        tasks.put(taskId, task);
        return task;
    }

    public ProjectTask getTask(String taskId) {
        return tasks.get(taskId);
    }

    public void finishTask(String taskId, boolean success) {
        ProjectTask task = tasks.get(taskId);
        if (task != null) {
            task.setState(success ? "COMPLETED" : "FAILED");
            task.setEndTime(System.currentTimeMillis());
        }
    }
}