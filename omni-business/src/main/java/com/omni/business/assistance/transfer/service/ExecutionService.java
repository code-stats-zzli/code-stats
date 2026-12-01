package com.omni.business.assistance.transfer.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.omni.business.assistance.transfer.model.ExecutionInstance;
import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.business.assistance.transfer.model.TransferTask;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.io.IOException;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 执行实例服务：每次上传/下载生成一个独立编号的执行记录。
 *
 * <p>负责：执行编号、状态、字节与网速、事件流水、停止、重跑、持久化；
 * 以及每 10 秒扫描任务表，按任务自身的定时配置决定是否触发。</p>
 */
@Service
public class ExecutionService {

    private static final Logger log = LoggerFactory.getLogger(ExecutionService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private final Path baseDir = Paths.get("resources", "transfer");
    private final Path file = baseDir.resolve("executions.json");
    private final List<ExecutionInstance> executions = Collections.synchronizedList(new ArrayList<>());
    private final AtomicLong seq = new AtomicLong();
    private volatile boolean loaded;

    @Autowired private TransferConfigStore configStore;
    @Autowired private WebConnectorService connectorService;
    @Autowired private TaskService taskService;
    @Autowired private TransferConfigService legacyConfigService;
    @Autowired private TransferFileService fileService;
    @Autowired private ZipPackService zipService;
    @Autowired private HttpTransferService httpService;
    @Autowired private SmtpMailService mailService;

    /** 上传去重状态（沿用旧服务的 key 规则） */
    private final Map<String, String> uploadedState = new ConcurrentHashMap<>();

    private final ExecutorService workers = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "transfer-exec");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "transfer-schedule-10s");
        t.setDaemon(true);
        return t;
    });

    public ExecutionService() {
        // 统一扫描：10 秒一次；具体是否触发由任务自身 scheduleEnabled / intervalSeconds 决定
        scheduler.scheduleWithFixedDelay(this::scanTasks, 10, 10, TimeUnit.SECONDS);
    }

    private synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            Files.createDirectories(baseDir);
        } catch (IOException ignored) {
        }
        if (Files.isRegularFile(file)) {
            try {
                List<ExecutionInstance> list = MAPPER.readValue(file.toFile(), new TypeReference<List<ExecutionInstance>>() {});
                if (list != null) {
                    executions.addAll(list);
                    for (ExecutionInstance e : list) {
                        // 运行中/停止中的实例在服务重启后统一标记为失败
                        if (ExecutionInstance.STATUS_RUNNING.equals(e.status)
                                || ExecutionInstance.STATUS_STOPPING.equals(e.status)) {
                            e.status = ExecutionInstance.STATUS_FAILED;
                            e.stopRequested = false;
                            e.message = "服务重启，执行中断";
                            e.error("服务重启，执行中断");
                            e.finishedAt = System.currentTimeMillis();
                        }
                        String n = e.id;
                        if (n != null && n.startsWith("EX-")) {
                            try { seq.accumulateAndGet(Long.parseLong(n.substring(3)), Math::max); } catch (Exception ignored) {}
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("读取执行记录失败: {}", e.getMessage());
            }
        }
        Path state = baseDir.resolve("state.json");
        if (Files.isRegularFile(state)) {
            try {
                Map<String, String> m = MAPPER.readValue(state.toFile(), new TypeReference<Map<String, String>>() {});
                if (m != null) uploadedState.putAll(m);
            } catch (Exception ignored) {
            }
        }
    }

    // ==================== 对外 API ====================

    public List<ExecutionInstance> list() {
        ensureLoaded();
        List<ExecutionInstance> copy;
        synchronized (executions) {
            copy = new ArrayList<>(executions);
        }
        copy.sort((a, b) -> Long.compare(b.createdAt, a.createdAt));
        return copy.size() > 300 ? new ArrayList<>(copy.subList(0, 300)) : copy;
    }

    public ExecutionInstance get(String id) {
        ensureLoaded();
        if (id == null) return null;
        synchronized (executions) {
            for (ExecutionInstance e : executions) if (id.equals(e.id)) return e;
        }
        return null;
    }

    /** 手动提交多个任务（可同时下载+上传） */
    public List<ExecutionInstance> submit(List<String> taskIds, String action, String trigger) {
        ensureLoaded();
        List<ExecutionInstance> out = new ArrayList<>();
        if (taskIds == null || taskIds.isEmpty()) return out;
        String t = trigger == null ? "MANUAL" : trigger;
        for (String id : taskIds) {
            TransferTask task = taskService.get(id);
            if (task == null) continue;
            String act = action == null || action.isEmpty() || "AUTO".equals(action) ? task.action : action;
            if (TransferTask.ACTION_DOWNLOAD.equals(act) || TransferTask.ACTION_UPLOAD.equals(act)) {
                out.add(createAndRun(task, act, t));
            } else if (TransferTask.ACTION_BOTH.equals(act)) {
                out.add(createAndRun(task, TransferTask.ACTION_DOWNLOAD, t));
                out.add(createAndRun(task, TransferTask.ACTION_UPLOAD, t));
            }
        }
        return out;
    }

    /** 单任务提交（任务独立提交入口） */
    public ExecutionInstance submitOne(String taskId, String action, String trigger) {
        List<ExecutionInstance> list = submit(Collections.singletonList(taskId), action, trigger);
        return list.isEmpty() ? null : list.get(0);
    }

    /** 定时触发：生成待确认实例或直接执行 */
    private void scheduleTrigger(TransferTask task) {
        String act = task.action == null ? TransferTask.ACTION_BOTH : task.action;
        List<String> actions = new ArrayList<>();
        if (TransferTask.ACTION_DOWNLOAD.equals(act) || TransferTask.ACTION_BOTH.equals(act)) actions.add(TransferTask.ACTION_DOWNLOAD);
        if (TransferTask.ACTION_UPLOAD.equals(act) || TransferTask.ACTION_BOTH.equals(act)) actions.add(TransferTask.ACTION_UPLOAD);
        for (String a : actions) {
            if (task.requireConfirm) {
                ExecutionInstance e = create(task, a, "SCHEDULE");
                e.status = ExecutionInstance.STATUS_PENDING;
                e.message = "定时触发，等待人工确认";
                e.info("定时触发，等待人工确认后执行");
                save();
            } else {
                createAndRun(task, a, "SCHEDULE");
            }
        }
        taskService.markTriggered(task.id, System.currentTimeMillis());
    }

    /** 确认待确认实例并执行 */
    public Map<String, Object> confirm(String id, boolean approve) {
        ensureLoaded();
        ExecutionInstance e = get(id);
        Map<String, Object> resp = new LinkedHashMap<>();
        if (e == null) {
            resp.put("success", false);
            resp.put("error", "执行编号不存在");
            return resp;
        }
        synchronized (e) {
            if (!ExecutionInstance.STATUS_PENDING.equals(e.status)) {
                resp.put("success", false);
                resp.put("error", "当前状态 " + e.status + " 不可确认");
                return resp;
            }
            if (!approve) {
                e.status = ExecutionInstance.STATUS_STOPPED;
                e.message = "已取消";
                e.finishedAt = System.currentTimeMillis();
                e.info("人工取消");
                save();
                resp.put("success", true);
                return resp;
            }
            e.status = ExecutionInstance.STATUS_RUNNING;
            e.startedAt = System.currentTimeMillis();
            e.info("人工确认，开始执行");
            workers.submit(() -> run(e));
        }
        save();
        resp.put("success", true);
        resp.put("execution", e);
        return resp;
    }

    /** 停止执行（协作式：在文件边界与进度回调中检查） */
    public Map<String, Object> stop(String id) {
        ensureLoaded();
        ExecutionInstance e = get(id);
        Map<String, Object> resp = new LinkedHashMap<>();
        if (e == null) {
            resp.put("success", false);
            resp.put("error", "执行编号不存在");
            return resp;
        }
        if (e.isFinished()) {
            resp.put("success", false);
            resp.put("error", "执行已结束，无需停止");
            return resp;
        }
        e.stopRequested = true;
        if (ExecutionInstance.STATUS_PENDING.equals(e.status)) {
            e.status = ExecutionInstance.STATUS_STOPPED;
            e.finishedAt = System.currentTimeMillis();
            e.info("已取消（待确认阶段）");
        } else {
            e.status = ExecutionInstance.STATUS_STOPPING;
            e.info("收到停止请求，等待当前步骤结束");
        }
        save();
        resp.put("success", true);
        resp.put("execution", e);
        return resp;
    }

    /** 重新执行：复制任务与动作，生成新执行编号 */
    public ExecutionInstance retry(String id) {
        ensureLoaded();
        ExecutionInstance old = get(id);
        if (old == null) return null;
        TransferTask task = taskService.get(old.taskId);
        String action = old.action;
        ExecutionInstance e;
        if (task != null) {
            e = createAndRun(task, action, "RETRY");
        } else {
            TransferTask virtual = new TransferTask();
            virtual.id = old.taskId;
            virtual.name = old.taskName;
            virtual.configId = old.configId;
            virtual.action = action;
            e = createAndRun(virtual, action, "RETRY");
        }
        e.rerunOf = old.id;
        e.info("重跑自执行编号 " + old.id);
        save();
        return e;
    }

    /** 上传去重状态重置 */
    public int resetUploadState() {
        ensureLoaded();
        int n = uploadedState.size();
        uploadedState.clear();
        persistState();
        return n;
    }

    /** 调度器状态 */
    public Map<String, Object> status() {
        ensureLoaded();
        List<ExecutionInstance> snapshot;
        synchronized (executions) {
            snapshot = new ArrayList<>(executions);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scanIntervalSeconds", 10);
        m.put("running", snapshot.stream().filter(e -> ExecutionInstance.STATUS_RUNNING.equals(e.status)).count());
        m.put("pending", snapshot.stream().filter(e -> ExecutionInstance.STATUS_PENDING.equals(e.status)).count());
        m.put("success", snapshot.stream().filter(e -> ExecutionInstance.STATUS_SUCCESS.equals(e.status)).count());
        m.put("failed", snapshot.stream().filter(e -> ExecutionInstance.STATUS_FAILED.equals(e.status)).count());
        m.put("tasks", taskService.list().size());
        m.put("configs", configStore.list().size());
        m.put("uploadedStateCount", uploadedState.size());
        return m;
    }

    // ==================== 执行编排 ====================

    private ExecutionInstance create(TransferTask task, String action, String trigger) {
        ExecutionInstance e = new ExecutionInstance();
        e.id = nextId();
        e.taskId = task.id;
        e.taskName = task.name;
        e.configId = task.configId;
        TransferConfig cfg = configStore.get(task.configId);
        e.configName = cfg == null ? "（配置缺失）" : cfg.name;
        e.action = action;
        e.trigger = trigger;
        synchronized (executions) {
            executions.add(e);
            while (executions.size() > 300) executions.remove(0);
        }
        return e;
    }

    private ExecutionInstance createAndRun(TransferTask task, String action, String trigger) {
        ExecutionInstance e = create(task, action, trigger);
        e.status = ExecutionInstance.STATUS_RUNNING;
        e.startedAt = System.currentTimeMillis();
        e.info("任务已提交（" + trigger + "），动作 " + action);
        save();
        workers.submit(() -> run(e));
        return e;
    }

    private void run(ExecutionInstance e) {
        try {
            TransferConfig cfg = configStore.get(e.configId);
            if (cfg == null) throw new IOException("绑定的配置不存在: " + e.configId);

            // 连接器 key 注入（克隆配置，避免污染配置定义）
            TransferConfig runtime = MAPPER.convertValue(cfg, TransferConfig.class);
            if (cfg.connectorId != null && !cfg.connectorId.trim().isEmpty()) {
                WebConnector c = connectorService.get(cfg.connectorId);
                if (c != null) {
                    connectorService.applyKey(c, runtime.download, runtime.upload);
                    e.info("已应用连接器「" + c.name + "」的 key");
                } else {
                    e.warn("绑定的连接器不存在: " + cfg.connectorId);
                }
            }

            if (TransferTask.ACTION_DOWNLOAD.equals(e.action)) {
                runDownload(e, runtime);
            } else if (TransferTask.ACTION_UPLOAD.equals(e.action)) {
                runUpload(e, runtime);
            } else {
                throw new IOException("未知执行动作: " + e.action);
            }

            if (e.stopRequested) {
                e.status = ExecutionInstance.STATUS_STOPPED;
                e.message = "已停止";
                e.info("执行已停止");
            } else if (ExecutionInstance.STATUS_FAILED.equals(e.status)) {
                // 子步骤已标记失败
            } else if (ExecutionInstance.STATUS_PARTIAL.equals(e.status)) {
                e.message = "部分成功";
            } else {
                e.status = ExecutionInstance.STATUS_SUCCESS;
                e.progress = 100;
                e.success("执行完成：" + (e.message.isEmpty() ? "成功" : e.message));
            }
        } catch (Exception ex) {
            e.status = ExecutionInstance.STATUS_FAILED;
            e.message = brief(ex);
            e.error("执行失败：" + brief(ex));
            log.warn("执行 {} 失败: {}", e.id, brief(ex));
        } finally {
            e.finishedAt = System.currentTimeMillis();
            if (e.speedBps > 0 && e.startedAt > 0) {
                // 保留最后一个瞬时速度
            }
            save();
            if (taskService.get(e.taskId) != null) {
                taskService.markRun(e.taskId, System.currentTimeMillis(), e.message);
            }
        }
    }

    private void runDownload(ExecutionInstance e, TransferConfig cfg) throws IOException {
        if (cfg.download == null || isBlank(cfg.download.url)) throw new IOException("未配置下载地址");
        // 使用当前配置自己的工作目录，不再读取全局单配置 config.json
        Path base = null;
        if (cfg.workDirs != null) {
            for (String raw : cfg.workDirs) {
                Path p = legacyConfigService.resolve(raw);
                if (Files.isDirectory(p)) { base = p; break; }
            }
        }
        if (base == null) {
            base = legacyConfigService.resolve("resources/download");
            try { Files.createDirectories(base); } catch (IOException ignored) {}
        }
        Path target = base;
        if (cfg.download.subDirEnabled) {
            Path candidate = base.resolve(formatTime(cfg.download.timeFormat)).normalize();
            if (candidate.startsWith(base)) target = candidate;
        }
        e.info("开始下载：" + cfg.download.url);
        HttpTransferService.Downloaded d = httpService.download(cfg.download, target, new HttpTransferService.ProgressListener() {
            @Override
            public void onProgress(long done, long total, double speed) {
                e.transferredBytes = done;
                if (total > 0) e.totalBytes = total;
                e.speedBps = speed;
                if (e.totalBytes > 0) e.progress = (int) Math.min(99, done * 100 / e.totalBytes);
            }
        });
        e.transferredBytes = d.size;
        e.totalBytes = d.totalBytes > 0 ? d.totalBytes : d.size;
        e.progress = 100;
        e.speedBps = d.size > 0 && e.startedAt > 0
                ? d.size * 1000.0 / Math.max(1, System.currentTimeMillis() - e.startedAt) : 0;
        e.message = "下载成功 " + d.fileName + " (" + human(d.size) + ")";
        e.success(e.message);
        save();

        if (cfg.download.cleanOldEnabled) {
            int cleaned = cleanOldFiles(base, cfg.download.keepDays, d.file);
            if (cleaned > 0) e.info("清理旧文件 " + cleaned + " 个");
        }
    }

    private void runUpload(ExecutionInstance e, TransferConfig cfg) throws IOException {
        TransferConfig.Upload up = cfg.upload;
        if (up == null) throw new IOException("未配置上传参数");
        // 只扫描当前配置的工作目录
        List<Path> files = fileService.collectForUpload(up, cfg.workDirs);
        if (files.isEmpty()) throw new IOException("没有匹配上传规则的文件");
        Path staging = legacyConfigService.stagingDir(e.id);
        int ok = 0, fail = 0, skip = 0;
        try {
            for (Path f : files) {
                if (e.stopRequested) break;
                String fp = fileService.fingerprint(f);
                // 去重状态按配置隔离：同一文件在不同配置下各自独立
                String stateKey = e.configId + "|" + f.toAbsolutePath().normalize();
                if (up.skipUploaded && fp.equals(uploadedState.get(stateKey))) {
                    skip++;
                    e.info("跳过已上传：" + f.getFileName());
                    continue;
                }
                try {
                    uploadOne(e, up, f, staging);
                    uploadedState.put(stateKey, fp);
                    ok++;
                } catch (Exception ex) {
                    fail++;
                    e.error("上传失败 " + f.getFileName() + "：" + brief(ex));
                }
                e.progress = (ok + fail + skip) * 100 / files.size();
                save();
            }
            persistState();
            e.message = "成功 " + ok + "，失败 " + fail + "，跳过 " + skip;
            e.status = fail == 0 ? ExecutionInstance.STATUS_SUCCESS
                    : (ok > 0 ? ExecutionInstance.STATUS_PARTIAL : ExecutionInstance.STATUS_FAILED);
        } finally {
            legacyConfigService.cleanStaging(e.id);
        }
    }

    private void uploadOne(ExecutionInstance e, TransferConfig.Upload up, Path file, Path staging) throws Exception {
        Path archive = file;
        if (up.zipEnabled) archive = zipService.zip(file, staging, up.zipPassword);
        long partSize = up.splitSizeMb > 0 ? up.splitSizeMb * 1024L * 1024L : 0;
        List<Path> parts = partSize > 0 ? zipService.split(archive, partSize)
                : new ArrayList<>(Collections.singletonList(archive));
        e.info("上传 " + file.getFileName() + "，分卷 " + parts.size() + " 个");
        if ("EMAIL".equalsIgnoreCase(up.mode)) {
            if (parts.size() > 1 && up.email != null && up.email.mergeBeforeSend) {
                parts = new ArrayList<>(Collections.singletonList(zipService.merge(parts, staging)));
            }
            for (Path p : parts) {
                if (e.stopRequested) break;
                mailService.send(up.email, render(up.email.subject, file.getFileName().toString()),
                        render(up.email.body, file.getFileName().toString()), p);
                addBytes(e, sizeOf(p));
                e.success("已发送邮件 " + p.getFileName());
            }
        } else {
            for (Path p : parts) {
                if (e.stopRequested) break;
                String resp = httpService.upload(p, up, new HttpTransferService.ProgressListener() {
                    @Override
                    public void onProgress(long done, long total, double speed) {
                        e.speedBps = speed;
                        if (total > 0) e.totalBytes = total;
                    }
                });
                addBytes(e, sizeOf(p));
                e.success("已上传 " + p.getFileName() + (resp == null || resp.isEmpty() ? "" : "：" + resp));
            }
        }
    }

    private void addBytes(ExecutionInstance e, long bytes) {
        e.transferredBytes += bytes;
        long ms = Math.max(1, System.currentTimeMillis() - (e.startedAt > 0 ? e.startedAt : System.currentTimeMillis()));
        e.speedBps = e.transferredBytes * 1000.0 / ms;
    }

    // ==================== 10 秒统一扫描 ====================

    private void scanTasks() {
        try {
            ensureLoaded();
            long now = System.currentTimeMillis();
            for (TransferTask task : taskService.list()) {
                if (!task.due(now)) continue;
                // 防止同一任务堆积未确认实例
                boolean hasPending = executions.stream().anyMatch(x ->
                        ExecutionInstance.STATUS_PENDING.equals(x.status) && task.id.equals(x.taskId));
                if (hasPending) continue;
                scheduleTrigger(task);
            }
        } catch (Exception e) {
            log.warn("定时扫描失败: {}", e.getMessage());
        }
    }

    // ==================== 持久化与工具 ====================

    private String nextId() {
        long n = seq.incrementAndGet();
        String day = new SimpleDateFormat("yyyyMMdd").format(new Date());
        return "EX-" + day + "-" + String.format("%04d", n);
    }

    private synchronized void save() {
        try {
            Files.createDirectories(baseDir);
            Path tmp = baseDir.resolve("executions.json.tmp");
            List<ExecutionInstance> snapshot;
            synchronized (executions) {
                snapshot = new ArrayList<>(executions);
            }
            MAPPER.writeValue(tmp.toFile(), snapshot);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            log.warn("保存执行记录失败: {}", e.getMessage());
        }
    }

    private synchronized void persistState() {
        try {
            Files.createDirectories(baseDir);
            Path target = baseDir.resolve("state.json");
            Path tmp = baseDir.resolve("state.json.tmp");
            MAPPER.writeValue(tmp.toFile(), uploadedState);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            log.warn("保存上传状态失败: {}", e.getMessage());
        }
    }

    private int cleanOldFiles(Path base, int keepDays, Path keep) {
        if (keepDays <= 0) return 0;
        long deadline = System.currentTimeMillis() - keepDays * 86400000L;
        int[] count = {0};
        try {
            Files.walkFileTree(base, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path f, java.nio.file.attribute.BasicFileAttributes a) {
                    try {
                        if (keep != null && f.toAbsolutePath().normalize().equals(keep.toAbsolutePath().normalize())) {
                            return FileVisitResult.CONTINUE;
                        }
                        if (a.isRegularFile() && a.lastModifiedTime().toMillis() < deadline && count[0] < 500) {
                            Files.deleteIfExists(f);
                            count[0]++;
                        }
                    } catch (Exception ignored) {}
                    return FileVisitResult.CONTINUE;
                }
                @Override
                public FileVisitResult visitFileFailed(Path f, IOException ex) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {}
        return count[0];
    }

    private String formatTime(String pattern) {
        String fmt = isBlank(pattern) ? "yyyyMMdd-HHmmss" : pattern.trim();
        String out;
        try { out = new SimpleDateFormat(fmt).format(new Date()); }
        catch (Exception e) { out = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()); }
        return out.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    private String render(String tpl, String name) {
        return tpl == null ? name : tpl.replace("{name}", name);
    }

    private long sizeOf(Path p) {
        try { return Files.size(p); } catch (IOException e) { return 0; }
    }

    private boolean isBlank(String s) { return s == null || s.trim().isEmpty(); }

    private String brief(Exception e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) m = e.getClass().getSimpleName();
        return m.length() > 300 ? m.substring(0, 300) : m;
    }

    private String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1048576) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1073741824) return String.format("%.1f MB", bytes / 1048576.0);
        return String.format("%.2f GB", bytes / 1073741824.0);
    }
}
