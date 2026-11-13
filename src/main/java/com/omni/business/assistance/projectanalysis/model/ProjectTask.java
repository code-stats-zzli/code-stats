package com.omni.business.assistance.projectanalysis.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 异步任务记录（Maven 执行 / Java 运行）
 */
public class ProjectTask {
    private String taskId;
    private String type; // maven / java
    private String state = "RUNNING"; // RUNNING / COMPLETED / FAILED / CANCELLED
    private long startTime;
    private long endTime;
    private List<String> logs = new ArrayList<>();

    public ProjectTask(String taskId, String type) {
        this.taskId = taskId;
        this.type = type;
        this.startTime = System.currentTimeMillis();
    }

    public synchronized void appendLog(String line) {
        logs.add(line);
        if (logs.size() > 2000) {
            logs = new ArrayList<>(logs.subList(logs.size() - 1000, logs.size()));
        }
    }

    public String getTaskId() { return taskId; }
    public String getType() { return type; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public long getStartTime() { return startTime; }
    public long getEndTime() { return endTime; }
    public void setEndTime(long endTime) { this.endTime = endTime; }
    public List<String> getLogs() { return logs; }
}