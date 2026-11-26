package com.omni.business.assistance.transfer.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

/**
 * 传输配置存取：resources/transfer/config.json。
 * <p>工作目录可配置多个；默认 resources/download，首次启动自动创建。</p>
 */
@Service
public class TransferConfigService {

    private static final Logger log = LoggerFactory.getLogger(TransferConfigService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private static final Path BASE = Paths.get("resources", "transfer");
    private static final Path FILE = BASE.resolve("config.json");
    private static final Path DEFAULT_WORK = Paths.get("resources", "download");

    private volatile TransferConfig cached;
    private final Object lock = new Object();

    public TransferConfigService() {
        try {
            Files.createDirectories(BASE);
            Files.createDirectories(DEFAULT_WORK);
        } catch (IOException e) {
            log.warn("初始化传输目录失败: {}", e.getMessage());
        }
        get(); // 触发首次加载/落盘
    }

    /** 读取配置（带内存缓存） */
    public TransferConfig get() {
        TransferConfig c = cached;
        if (c != null) return c;
        synchronized (lock) {
            if (cached != null) return cached;
            cached = readFromDisk();
            return cached;
        }
    }

    /** 保存配置并返回规范化后的结果 */
    public TransferConfig save(TransferConfig cfg) {
        if (cfg == null) throw new IllegalArgumentException("配置为空");
        if (cfg.workDirs == null || cfg.workDirs.isEmpty()) {
            cfg.workDirs = new ArrayList<>();
            cfg.workDirs.add(DEFAULT_WORK.toString());
        }
        if (cfg.download == null) cfg.download = new TransferConfig.Download();
        if (cfg.upload == null) cfg.upload = new TransferConfig.Upload();
        if (cfg.upload.email == null) cfg.upload.email = new TransferConfig.Email();
        if (cfg.upload.rules == null) cfg.upload.rules = new ArrayList<>();
        if (cfg.schedule == null) cfg.schedule = new TransferConfig.Schedule();
        if (cfg.schedule.intervalMinutes <= 0) cfg.schedule.intervalMinutes = 30;
        normalize(cfg);

        // 创建工作目录
        for (String d : cfg.workDirs) {
            try {
                Files.createDirectories(resolve(d));
            } catch (Exception e) {
                log.warn("创建工作目录失败 {}: {}", d, e.getMessage());
            }
        }
        synchronized (lock) {
            try {
                Files.createDirectories(BASE);
                Path tmp = BASE.resolve("config.json.tmp");
                MAPPER.writeValue(tmp.toFile(), cfg);
                try {
                    Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
                }
                cached = cfg;
            } catch (IOException e) {
                throw new RuntimeException("保存配置失败: " + e.getMessage(), e);
            }
        }
        return cfg;
    }

    /** 解析工作目录（相对路径基于进程工作目录） */
    public Path resolve(String raw) {
        if (raw == null || raw.trim().isEmpty()) return Paths.get("resources", "download").toAbsolutePath().normalize();
        Path p = Paths.get(raw.trim());
        if (!p.isAbsolute()) p = Paths.get(System.getProperty("user.dir", ".")).resolve(p);
        return p.toAbsolutePath().normalize();
    }

    /** 当前生效的工作目录（过滤不存在的） */
    public List<Path> workDirs() {
        List<Path> list = new ArrayList<>();
        for (String d : get().workDirs) {
            Path p = resolve(d);
            if (Files.isDirectory(p) && !list.contains(p)) list.add(p);
        }
        if (list.isEmpty()) list.add(resolve(DEFAULT_WORK.toString()));
        return list;
    }

    /** 暂存目录（压缩/分卷中间产物） */
    public Path stagingDir(String jobId) throws IOException {
        Path p = BASE.resolve("staging").resolve(jobId);
        Files.createDirectories(p);
        return p;
    }

    public Path baseDir() { return BASE; }

    public Path stateFile() { return BASE.resolve("state.json"); }

    public Path jobsFile() { return BASE.resolve("jobs.json"); }

    private TransferConfig readFromDisk() {
        TransferConfig cfg = null;
        if (Files.exists(FILE)) {
            try {
                cfg = MAPPER.readValue(FILE.toFile(), TransferConfig.class);
            } catch (Exception e) {
                log.error("读取传输配置失败，使用默认配置: {}", e.getMessage());
            }
        }
        if (cfg == null) {
            cfg = new TransferConfig();
            cfg.workDirs = new ArrayList<>();
            cfg.workDirs.add(DEFAULT_WORK.toString());
            try {
                save(cfg);
            } catch (Exception e) {
                log.warn("写入默认传输配置失败: {}", e.getMessage());
            }
        } else {
            // 旧版 config.json 没 method/params 字段，规范化后内存里生效，不必等用户重新保存
            normalize(cfg);
        }
        return cfg;
    }

    /** 规范化请求方式与参数（兼容老配置；非法值回退默认） */
    private static void normalize(TransferConfig cfg) {
        if (cfg.download != null) {
            cfg.download.method = normMethod(cfg.download.method, "GET");
            cfg.download.paramPlacement = normPlacement(cfg.download.paramPlacement);
            if (cfg.download.params == null) cfg.download.params = new ArrayList<>();
        }
        if (cfg.upload != null) {
            cfg.upload.method = normMethod(cfg.upload.method, "POST");
            cfg.upload.paramPlacement = normPlacement(cfg.upload.paramPlacement);
            if (cfg.upload.params == null) cfg.upload.params = new ArrayList<>();
        }
    }

    private static String normMethod(String raw, String def) {
        if (raw == null || raw.trim().isEmpty()) return def;
        String m = raw.trim().toUpperCase();
        return ("GET".equals(m) || "POST".equals(m)) ? m : def;
    }

    private static String normPlacement(String raw) {
        return (raw != null && "query".equalsIgnoreCase(raw.trim())) ? "query" : "body";
    }

    /** 清理暂存目录 */
    public void cleanStaging(String jobId) {
        Path p = BASE.resolve("staging").resolve(jobId);
        if (!Files.exists(p)) return;
        try (java.util.stream.Stream<Path> walk = Files.walk(p)) {
            walk.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(x -> {
                try { Files.deleteIfExists(x); } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {
        }
    }

    String readText(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
