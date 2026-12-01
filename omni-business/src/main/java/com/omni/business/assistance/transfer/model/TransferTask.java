package com.omni.business.assistance.transfer.model;

import java.util.UUID;

/**
 * 传输任务：绑定一套配置，定义定时规则与执行动作。
 *
 * <p>任务与配置解耦：多个任务可共用同一配置，每个任务独立启停、独立定时。</p>
 */
public class TransferTask {

    public static final String ACTION_DOWNLOAD = "DOWNLOAD";
    public static final String ACTION_UPLOAD = "UPLOAD";
    public static final String ACTION_BOTH = "BOTH";

    public String id = "task-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    public String name = "";
    /** 绑定的配置 id */
    public String configId = "";
    /** 备注 */
    public String note = "";
    /** 是否启用该任务（禁用后不参与定时扫描） */
    public boolean enabled = true;

    /** 是否启用定时 */
    public boolean scheduleEnabled = false;
    /** 定时周期（秒），统一扫描 10s 一次，按本字段判定是否触发 */
    public int intervalSeconds = 60;
    /** 执行动作：DOWNLOAD / UPLOAD / BOTH */
    public String action = ACTION_BOTH;
    /** 定时触发是否需要人工确认（生成待确认执行实例） */
    public boolean requireConfirm = false;
    /** 上次触发时间（毫秒） */
    public long lastTriggerAt;
    /** 上次执行完成时间 */
    public long lastRunAt;
    /** 上次执行结果摘要 */
    public String lastResult = "";

    /** 待确认状态：PENDING / 空 */
    public String pendingStatus = "";

    public long createdAt = System.currentTimeMillis();
    public long updatedAt = System.currentTimeMillis();

    /** 是否到点：now - lastTriggerAt >= intervalSeconds*1000 */
    public boolean due(long now) {
        if (!enabled || !scheduleEnabled) return false;
        int sec = Math.max(10, intervalSeconds);
        return now - lastTriggerAt >= sec * 1000L;
    }
}
