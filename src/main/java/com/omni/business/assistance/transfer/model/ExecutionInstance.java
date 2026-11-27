package com.omni.business.assistance.transfer.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 执行实例：一次上传/下载的真实执行记录，独立于任务定义与配置。
 *
 * <p>每次触发（手动多选、任务独立提交、定时扫描）都会生成一个执行编号；
 * 一个任务可有多个执行实例，每个实例记录自己的状态、字节、网速与事件。</p>
 */
public class ExecutionInstance {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_PARTIAL = "PARTIAL";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_STOPPING = "STOPPING";
    public static final String STATUS_STOPPED = "STOPPED";

    /** 执行编号（如 EX-20261127-0001） */
    public String id = "EX-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
    public String taskId = "";
    public String taskName = "";
    public String configId = "";
    public String configName = "";
    /** DOWNLOAD / UPLOAD / BOTH */
    public String action = "";
    public String trigger = "MANUAL";   // MANUAL / SCHEDULE / RETRY
    public String status = STATUS_PENDING;

    public long createdAt = System.currentTimeMillis();
    public long startedAt;
    public long finishedAt;
    public String message = "";

    /** 本次累计传输字节 */
    public long transferredBytes;
    /** 总字节（可估算） */
    public long totalBytes;
    /** 实时网速（字节/秒） */
    public double speedBps;
    /** 进度百分比 0-100 */
    public int progress;

    /** 是否请求停止 */
    public volatile boolean stopRequested;
    /** 重跑来源执行编号 */
    public String rerunOf = "";

    public List<Event> events = new ArrayList<>();

    public static class Event {
        public long at = System.currentTimeMillis();
        public String level = "INFO";   // INFO / WARN / ERROR / SUCCESS
        public String text = "";
        public Event() {}
        public Event(String level, String text) { this.level = level; this.text = text; }
    }

    public void event(String level, String text) {
        events.add(new Event(level, text));
        if (events.size() > 500) events.remove(0);
    }

    public void info(String text) { event("INFO", text); }
    public void warn(String text) { event("WARN", text); }
    public void error(String text) { event("ERROR", text); }
    public void success(String text) { event("SUCCESS", text); }

    public boolean isFinished() {
        return STATUS_SUCCESS.equals(status) || STATUS_PARTIAL.equals(status)
                || STATUS_FAILED.equals(status) || STATUS_STOPPED.equals(status);
    }
}
