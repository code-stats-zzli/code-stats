package com.omni.business.assistance.transfer.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.business.assistance.transfer.model.TransferJob;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.io.IOException;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/**
 * 传输编排：立即执行 / 定时触发 / 人工确认 / 旧文件清理 / 上传状态去重。
 */
@Service
public class TransferService {

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    @Autowired private TransferConfigService configService;
    @Autowired private TransferFileService fileService;
    @Autowired private ZipPackService zipService;
    @Autowired private HttpTransferService httpService;
    @Autowired private SmtpMailService mailService;

    private final List<TransferJob> jobs = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, String> uploadedState = new ConcurrentHashMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "transfer-worker");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "transfer-scheduler");
        t.setDaemon(true);
        return t;
    });
    private volatile long lastTriggerAt = System.currentTimeMillis();

    public TransferService() {
        // 定时触发已统一由 ExecutionService（任务级 scheduleEnabled / intervalSeconds）负责，
        // 这里不再启动全局 20s 调度，避免新旧配置同时触发、相互覆盖。
    }

    private volatile boolean loaded;

    private synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        loadJobs();
        loadState();
    }

    // ==================== 对外操作 ====================

    public List<TransferJob> listJobs() {
        ensureLoaded();
        List<TransferJob> copy;
        synchronized (jobs) {
            copy = new ArrayList<>(jobs);
        }
        copy.sort((a, b) -> Long.compare(b.createdAt, a.createdAt));
        return copy.size() > 100 ? copy.subList(0, 100) : copy;
    }

    /** 立即下载 */
    public TransferJob downloadNow(String trigger) {
        ensureLoaded();
        TransferJob job = new TransferJob();
        job.type = TransferJob.TYPE_DOWNLOAD;
        job.trigger = trigger == null ? "MANUAL" : trigger;
        job.status = TransferJob.STATUS_RUNNING;
        job.startedAt = System.currentTimeMillis();
        addJob(job);
        worker.submit(() -> runDownload(job));
        return job;
    }

    /** 立即上传 */
    public TransferJob uploadNow(String trigger) {
        ensureLoaded();
        TransferJob job = new TransferJob();
        job.type = TransferJob.TYPE_UPLOAD;
        job.trigger = trigger == null ? "MANUAL" : trigger;
        job.status = TransferJob.STATUS_RUNNING;
        job.startedAt = System.currentTimeMillis();
        addJob(job);
        worker.submit(() -> runUpload(job));
        return job;
    }

    /** 定时触发但需要人工确认：只建待确认任务 */
    public TransferJob createPending(String type, String trigger) {
        ensureLoaded();
        TransferJob job = new TransferJob();
        job.type = type;
        job.trigger = trigger;
        job.status = TransferJob.STATUS_PENDING;
        job.message = "等待人工确认后执行";
        addJob(job);
        return job;
    }

    /** 确认/取消待执行任务 */
    public Map<String, Object> confirm(String jobId, boolean approve) {
        ensureLoaded();
        TransferJob job = find(jobId);
        Map<String, Object> resp = new LinkedHashMap<>();
        if (job == null) {
            resp.put("success", false);
            resp.put("error", "任务不存在");
            return resp;
        }
        synchronized (job) {
            if (!TransferJob.STATUS_PENDING.equals(job.status)) {
                resp.put("success", false);
                resp.put("error", "任务当前状态为 " + job.status + "，不可操作");
                return resp;
            }
            if (approve) {
                job.status = TransferJob.STATUS_RUNNING;
                job.startedAt = System.currentTimeMillis();
                if (TransferJob.TYPE_DOWNLOAD.equals(job.type)) worker.submit(() -> runDownload(job));
                else worker.submit(() -> runUpload(job));
            } else {
                job.status = TransferJob.STATUS_CANCELED;
                job.message = "已取消";
                job.finishedAt = System.currentTimeMillis();
            }
        }
        saveJobs();
        resp.put("success", true);
        resp.put("job", job);
        return resp;
    }

    /** 上传去重状态重置 */
    public int resetUploadState() {
        ensureLoaded();
        int n = uploadedState.size();
        uploadedState.clear();
        saveState();
        return n;
    }

    /** 运行状态（给前端展示下次触发时间） */
    public Map<String, Object> status() {
        ensureLoaded();
        TransferConfig cfg = configService.get();
        List<TransferJob> snapshot;
        synchronized (jobs) {
            snapshot = new ArrayList<>(jobs);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scheduleEnabled", cfg.schedule.enabled);
        m.put("intervalMinutes", cfg.schedule.intervalMinutes);
        m.put("nextRunAt", cfg.schedule.enabled
                ? lastTriggerAt + Math.max(1, cfg.schedule.intervalMinutes) * 60000L : 0);
        m.put("running", snapshot.stream().anyMatch(j -> TransferJob.STATUS_RUNNING.equals(j.status)));
        m.put("pending", snapshot.stream().filter(j -> TransferJob.STATUS_PENDING.equals(j.status)).count());
        m.put("uploadedStateCount", uploadedState.size());
        return m;
    }

    // ==================== 下载 ====================

    private void runDownload(TransferJob job) {
        try {
            TransferConfig cfg = configService.get();
            if (isBlank(cfg.download.url)) throw new IOException("未配置下载地址");
            Path base = configService.workDirs().get(0);
            Path target = base;
            if (cfg.download.subDirEnabled) {
                String sub = formatTime(cfg.download.timeFormat);
                Path candidate = base.resolve(sub).normalize();
                if (candidate.startsWith(base)) target = candidate;
            }
            HttpTransferService.Downloaded d = httpService.download(cfg.download, target);
            String msg = d.message + (d.relogined ? "（token 失效，已自动登录重试）" : "");
            job.addItem(d.fileName, d.size, TransferJob.STATUS_SUCCESS, msg);

            int cleaned = 0;
            if (cfg.download.cleanOldEnabled) {
                cleaned = cleanOldFiles(base, cfg.download.keepDays, d.file);
            }
            job.status = TransferJob.STATUS_SUCCESS;
            job.message = "下载成功" + (cleaned > 0 ? "，清理旧文件 " + cleaned + " 个" : "");
        } catch (Exception e) {
            job.status = TransferJob.STATUS_FAILED;
            job.message = brief(e);
            job.addItem("下载任务", 0, TransferJob.STATUS_FAILED, brief(e));
            log.warn("下载任务失败: {}", brief(e));
        } finally {
            job.finishedAt = System.currentTimeMillis();
            saveJobs();
        }
    }

    /** 删除工作目录中超过保留天数的文件（保留刚下载的文件） */
    private int cleanOldFiles(Path base, int keepDays, Path keep) {
        if (keepDays <= 0) return 0;
        long deadline = System.currentTimeMillis() - keepDays * 86400000L;
        int[] count = {0};
        try {
            Files.walkFileTree(base, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, java.nio.file.attribute.BasicFileAttributes attrs) {
                    try {
                        if (keep != null && file.toAbsolutePath().normalize().equals(keep.toAbsolutePath().normalize())) {
                            return FileVisitResult.CONTINUE;
                        }
                        if (attrs.isRegularFile() && attrs.lastModifiedTime().toMillis() < deadline && count[0] < 500) {
                            Files.deleteIfExists(file);
                            count[0]++;
                        }
                    } catch (Exception ignored) {
                    }
                    return FileVisitResult.CONTINUE;
                }
                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
        }
        return count[0];
    }

    // ==================== 上传 ====================

    private void runUpload(TransferJob job) {
        Path staging = null;
        try {
            TransferConfig cfg = configService.get();
            TransferConfig.Upload up = cfg.upload;
            List<Path> files = fileService.collectForUpload(up);
            if (files.isEmpty()) throw new IOException("没有匹配上传规则的文件");

            staging = configService.stagingDir(job.id);
            int ok = 0, fail = 0, skip = 0;
            for (Path file : files) {
                String fp = fileService.fingerprint(file);
                if (up.skipUploaded && fp.equals(uploadedState.get(file.toString()))) {
                    job.addItem(file.getFileName().toString(), sizeOf(file), TransferJob.STATUS_SKIPPED, "已上传过，跳过");
                    skip++;
                    continue;
                }
                try {
                    uploadOne(job, up, file, staging);
                    uploadedState.put(file.toString(), fp);
                    ok++;
                } catch (Exception e) {
                    fail++;
                    job.addItem(file.getFileName().toString(), sizeOf(file), TransferJob.STATUS_FAILED, brief(e));
                }
            }
            saveState();
            if (fail == 0) {
                job.status = TransferJob.STATUS_SUCCESS;
            } else if (ok > 0) {
                job.status = TransferJob.STATUS_PARTIAL;
            } else {
                job.status = TransferJob.STATUS_FAILED;
            }
            job.message = "成功 " + ok + "，失败 " + fail + "，跳过 " + skip;
        } catch (Exception e) {
            job.status = TransferJob.STATUS_FAILED;
            job.message = brief(e);
            job.addItem("上传任务", 0, TransferJob.STATUS_FAILED, brief(e));
            log.warn("上传任务失败: {}", brief(e));
        } finally {
            if (staging != null) configService.cleanStaging(job.id);
            job.finishedAt = System.currentTimeMillis();
            saveJobs();
        }
    }

    /** 单文件：压缩 → 分卷 → 逐个上传/发邮件 */
    private void uploadOne(TransferJob job, TransferConfig.Upload up, Path file, Path staging) throws Exception {
        Path archive = file;
        if (up.zipEnabled) {
            archive = zipService.zip(file, staging, up.zipPassword);
        }
        long partSize = up.splitSizeMb > 0 ? up.splitSizeMb * 1024L * 1024L : 0;
        List<Path> parts = partSize > 0 ? zipService.split(archive, partSize) : new ArrayList<>(Collections.singletonList(archive));

        if ("EMAIL".equalsIgnoreCase(up.mode)) {
            if (parts.size() > 1 && up.email.mergeBeforeSend) {
                Path merged = zipService.merge(parts, staging);
                parts = new ArrayList<>(Collections.singletonList(merged));
            }
            for (int i = 0; i < parts.size(); i++) {
                Path p = parts.get(i);
                String subject = render(up.email.subject, file.getFileName().toString());
                String body = render(up.email.body, file.getFileName().toString());
                mailService.send(up.email, subject, body, p);
                job.addItem(p.getFileName().toString(), sizeOf(p), TransferJob.STATUS_SUCCESS,
                        "已发送邮件" + (parts.size() > 1 ? " (" + (i + 1) + "/" + parts.size() + ")" : ""));
            }
        } else {
            for (int i = 0; i < parts.size(); i++) {
                Path p = parts.get(i);
                String resp = httpService.upload(p, up);
                job.addItem(p.getFileName().toString(), sizeOf(p), TransferJob.STATUS_SUCCESS,
                        "已上传" + (parts.size() > 1 ? " (" + (i + 1) + "/" + parts.size() + ")" : "")
                                + (resp == null || resp.isEmpty() ? "" : "：" + resp));
            }
        }
    }

    // ==================== 定时 ====================

    private void tick() {
        try {
            TransferConfig cfg = configService.get();
            if (!cfg.schedule.enabled) return;
            long interval = Math.max(1, cfg.schedule.intervalMinutes) * 60000L;
            long now = System.currentTimeMillis();
            if (now - lastTriggerAt < interval) return;
            boolean busy;
            synchronized (jobs) {
                busy = jobs.stream().anyMatch(j -> TransferJob.STATUS_RUNNING.equals(j.status));
            }
            if (busy) return; // 有任务在跑，下个周期再试
            lastTriggerAt = now;

            String action = cfg.schedule.action == null ? "BOTH" : cfg.schedule.action.toUpperCase(Locale.ROOT);
            List<String> types = new ArrayList<>();
            if ("DOWNLOAD".equals(action) || "BOTH".equals(action)) types.add(TransferJob.TYPE_DOWNLOAD);
            if ("UPLOAD".equals(action) || "BOTH".equals(action)) types.add(TransferJob.TYPE_UPLOAD);
            for (String type : types) {
                if (cfg.schedule.requireConfirm) {
                    // 同一类型已有待确认任务时不再重复堆积
                    boolean exists;
                    synchronized (jobs) {
                        exists = jobs.stream().anyMatch(j -> TransferJob.STATUS_PENDING.equals(j.status) && type.equals(j.type));
                    }
                    if (!exists) createPending(type, "SCHEDULE");
                } else if (TransferJob.TYPE_DOWNLOAD.equals(type)) {
                    downloadNow("SCHEDULE");
                } else {
                    uploadNow("SCHEDULE");
                }
            }
        } catch (Exception e) {
            log.warn("定时检查失败: {}", e.getMessage());
        }
    }

    // ==================== 工具与持久化 ====================

    private void addJob(TransferJob job) {
        synchronized (jobs) {
            jobs.add(job);
            while (jobs.size() > 100) jobs.remove(0);
        }
        saveJobs();
    }

    private TransferJob find(String id) {
        synchronized (jobs) {
            for (TransferJob j : jobs) if (j.id.equals(id)) return j;
        }
        return null;
    }

    private String formatTime(String pattern) {
        String fmt = isBlank(pattern) ? "yyyyMMdd-HHmmss" : pattern.trim();
        String out;
        try {
            out = new SimpleDateFormat(fmt).format(new Date());
        } catch (Exception e) {
            out = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        }
        return out.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    private String render(String template, String name) {
        if (template == null) return name;
        return template.replace("{name}", name);
    }

    private synchronized void saveJobs() {
        try {
            List<TransferJob> snapshot;
            synchronized (jobs) {
                snapshot = new ArrayList<>(jobs);
            }
            MAPPER.writeValue(configService.jobsFile().toFile(), snapshot);
        } catch (Exception e) {
            log.warn("保存任务记录失败: {}", e.getMessage());
        }
    }

    private void loadJobs() {
        Path f = configService.jobsFile();
        if (!Files.exists(f)) return;
        try {
            List<TransferJob> list = MAPPER.readValue(f.toFile(), new TypeReference<List<TransferJob>>() {});
            for (TransferJob j : list) {
                if (TransferJob.STATUS_RUNNING.equals(j.status)) {
                    j.status = TransferJob.STATUS_FAILED;
                    j.message = "服务重启，任务中断";
                }
                jobs.add(j);
            }
        } catch (Exception e) {
            log.warn("读取任务记录失败: {}", e.getMessage());
        }
    }

    /** 旧单配置入口的独立状态文件，避免覆盖 ExecutionService 的多配置 state.json */
    private Path legacyStateFile() {
        return configService.baseDir().resolve("legacy-state.json");
    }

    private synchronized void saveState() {
        try {
            Path target = legacyStateFile();
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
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

    private void loadState() {
        Path f = legacyStateFile();
        if (!Files.exists(f)) return;
        try {
            Map<String, String> map = MAPPER.readValue(f.toFile(), new TypeReference<Map<String, String>>() {});
            uploadedState.putAll(map);
        } catch (Exception e) {
            log.warn("读取上传状态失败: {}", e.getMessage());
        }
    }

    private long sizeOf(Path p) {
        try { return Files.size(p); } catch (IOException e) { return 0; }
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private String brief(Exception e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) m = e.getClass().getSimpleName();
        return m.length() > 300 ? m.substring(0, 300) : m;
    }
}
