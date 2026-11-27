package com.omni.business.assistance.transfer.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.omni.business.assistance.transfer.model.TransferTask;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Service;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/**
 * 任务定义存取：resources/transfer/tasks.json。
 */
@Service
public class TaskService {

    private static final Logger log = LoggerFactory.getLogger(TaskService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private final Path baseDir = Paths.get("resources", "transfer");
    private final Path file = baseDir.resolve("tasks.json");
    private final List<TransferTask> tasks = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean loaded;

    public TaskService() {
        try { Files.createDirectories(baseDir); } catch (IOException ignored) {}
    }

    private synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(file)) return;
        try {
            List<TransferTask> list = MAPPER.readValue(file.toFile(), new TypeReference<List<TransferTask>>() {});
            if (list != null) tasks.addAll(list);
        } catch (Exception e) {
            log.warn("读取任务失败: {}", e.getMessage());
        }
    }

    public List<TransferTask> list() {
        ensureLoaded();
        synchronized (tasks) {
            List<TransferTask> copy = new ArrayList<>(tasks);
            copy.sort((a, b) -> Long.compare(b.createdAt, a.createdAt));
            return copy;
        }
    }

    public TransferTask get(String id) {
        ensureLoaded();
        if (id == null) return null;
        synchronized (tasks) {
            for (TransferTask t : tasks) if (id.equals(t.id)) return t;
        }
        return null;
    }

    public synchronized TransferTask save(TransferTask t) {
        ensureLoaded();
        if (t == null) throw new IllegalArgumentException("任务为空");
        if (t.id == null || t.id.trim().isEmpty()) {
            t.id = "task-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        }
        if (t.name == null || t.name.trim().isEmpty()) t.name = "未命名任务";
        if (t.action == null || t.action.trim().isEmpty()) t.action = TransferTask.ACTION_BOTH;
        t.updatedAt = System.currentTimeMillis();
        if (t.createdAt <= 0) t.createdAt = t.updatedAt;
        synchronized (tasks) {
            boolean replaced = false;
            for (int i = 0; i < tasks.size(); i++) {
                if (t.id.equals(tasks.get(i).id)) {
                    tasks.set(i, t);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) tasks.add(t);
        }
        persist();
        return t;
    }

    public synchronized boolean delete(String id) {
        ensureLoaded();
        boolean removed;
        synchronized (tasks) {
            removed = tasks.removeIf(t -> id != null && id.equals(t.id));
        }
        if (removed) persist();
        return removed;
    }

    /** 确认待执行任务：把 pendingStatus 清掉并记录触发时间 */
    public synchronized void markTriggered(String id, long now) {
        TransferTask t = get(id);
        if (t == null) return;
        t.pendingStatus = "";
        t.lastTriggerAt = now;
        persist();
    }

    public synchronized void markRun(String id, long now, String result) {
        TransferTask t = get(id);
        if (t == null) return;
        t.lastRunAt = now;
        t.lastResult = result == null ? "" : (result.length() > 300 ? result.substring(0, 300) : result);
        persist();
    }

    private synchronized void persist() {
        try {
            Files.createDirectories(baseDir);
            Path tmp = baseDir.resolve("tasks.json.tmp");
            MAPPER.writeValue(tmp.toFile(), new ArrayList<>(tasks));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.warn("保存任务失败: {}", e.getMessage());
        }
    }
}
