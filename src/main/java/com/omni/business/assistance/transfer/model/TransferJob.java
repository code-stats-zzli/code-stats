package com.omni.business.assistance.transfer.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 一次下载/上传任务 */
public class TransferJob {

    public static final String TYPE_DOWNLOAD = "DOWNLOAD";
    public static final String TYPE_UPLOAD = "UPLOAD";

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_PARTIAL = "PARTIAL";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_CANCELED = "CANCELED";
    public static final String STATUS_SKIPPED = "SKIPPED";

    public String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    public String type;
    public String status = STATUS_PENDING;
    public String trigger = "MANUAL";   // MANUAL / SCHEDULE
    public long createdAt = System.currentTimeMillis();
    public long startedAt;
    public long finishedAt;
    public String message = "";
    public List<Item> items = new ArrayList<>();

    /** 任务内单个文件的结果 */
    public static class Item {
        public String name;
        public long size;
        public String status;   // SUCCESS / FAILED / SKIPPED
        public String message = "";
        public String path = "";
        public Item() {}
        public Item(String name, long size, String status, String message) {
            this.name = name;
            this.size = size;
            this.status = status;
            this.message = message;
        }
    }

    public Item addItem(String name, long size, String status, String message) {
        Item it = new Item(name, size, status, message);
        items.add(it);
        return it;
    }
}
