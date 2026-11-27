package com.omni.business.assistance.transfer.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/**
 * 多套传输配置存取：resources/transfer/configs.json。
 *
 * <p>每套配置 = 一个下载配置 + 一个上传配置 + 绑定的 Web 连接器；
 * 任务通过 configId 引用其中一套，互不干扰。</p>
 *
 * <p>首次加载时若 configs.json 不存在，会把旧 config.json 迁移为名为「默认配置」的一套，
 * 并在 configs.json 中落盘；旧文件不再作为执行时的配置源。</p>
 */
@Service
public class TransferConfigStore {

    private static final Logger log = LoggerFactory.getLogger(TransferConfigStore.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private final Path baseDir = Paths.get("resources", "transfer");
    private final Path file = baseDir.resolve("configs.json");
    private final List<TransferConfig> configs = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean loaded;

    @Autowired private TransferConfigService legacyService;

    private synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            Files.createDirectories(baseDir);
        } catch (IOException ignored) {
        }
        if (Files.isRegularFile(file)) {
            try {
                List<TransferConfig> list = MAPPER.readValue(file.toFile(), new TypeReference<List<TransferConfig>>() {});
                if (list != null) configs.addAll(list);
            } catch (Exception e) {
                log.warn("读取多套配置失败: {}", e.getMessage());
            }
        }
        if (configs.isEmpty()) {
            TransferConfig def = legacyService != null ? legacyService.get() : new TransferConfig();
            applyMeta(def, "default", "默认配置", "");
            configs.add(def);
            persist();
        }
    }

    /** 返回深拷贝：任何调用方修改都不会污染仓库里的配置，避免多配置互相串改 */
    public List<TransferConfig> list() {
        ensureLoaded();
        synchronized (configs) {
            return copyOf(configs);
        }
    }

    public TransferConfig get(String id) {
        ensureLoaded();
        if (id == null) return null;
        synchronized (configs) {
            for (TransferConfig c : configs) if (id.equals(c.id)) return copyOf(c);
        }
        return null;
    }

    /** 取第一套配置（兼容旧入口） */
    public TransferConfig first() {
        ensureLoaded();
        synchronized (configs) {
            return configs.isEmpty() ? null : copyOf(configs.get(0));
        }
    }

    private static TransferConfig copyOf(TransferConfig c) {
        return c == null ? null : MAPPER.convertValue(c, TransferConfig.class);
    }

    private static List<TransferConfig> copyOf(List<TransferConfig> list) {
        List<TransferConfig> out = new ArrayList<>();
        for (TransferConfig c : list) out.add(copyOf(c));
        return out;
    }

    public synchronized TransferConfig save(TransferConfig c) {
        ensureLoaded();
        if (c == null) throw new IllegalArgumentException("配置为空");
        if (c.id == null || c.id.trim().isEmpty()) {
            c.id = "cfg-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        }
        if (c.name == null || c.name.trim().isEmpty()) c.name = "未命名配置";
        c.updatedAt = System.currentTimeMillis();
        if (c.createdAt <= 0) c.createdAt = c.updatedAt;
        TransferConfig stored = copyOf(c);
        synchronized (configs) {
            boolean replaced = false;
            for (int i = 0; i < configs.size(); i++) {
                if (stored.id.equals(configs.get(i).id)) {
                    configs.set(i, stored);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) configs.add(stored);
        }
        persist();
        return copyOf(stored);
    }

    public synchronized boolean delete(String id) {
        ensureLoaded();
        boolean removed;
        synchronized (configs) {
            removed = configs.removeIf(c -> id != null && id.equals(c.id));
        }
        if (removed) persist();
        return removed;
    }

    public synchronized boolean duplicate(String id) {
        ensureLoaded();
        TransferConfig src = get(id);
        if (src == null) return false;
        TransferConfig copy = MAPPER.convertValue(src, TransferConfig.class);
        copy.id = "cfg-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        copy.name = src.name + "（副本）";
        copy.createdAt = System.currentTimeMillis();
        copy.updatedAt = copy.createdAt;
        configs.add(copy);
        persist();
        return true;
    }

    /** 导入：支持单个配置对象或配置数组；返回导入数量 */
    public synchronized int importJson(String json) {
        ensureLoaded();
        if (json == null || json.trim().isEmpty()) throw new IllegalArgumentException("导入内容为空");
        List<TransferConfig> incoming = new ArrayList<>();
        String t = json.trim();
        try {
            if (t.startsWith("[")) {
                incoming.addAll(MAPPER.readValue(t, new TypeReference<List<TransferConfig>>() {}));
            } else {
                TransferConfig one = MAPPER.readValue(t, TransferConfig.class);
                incoming.add(one);
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("解析配置失败: " + e.getMessage(), e);
        }
        int n = 0;
        for (TransferConfig c : incoming) {
            if (c == null) continue;
            // 始终生成新 id，避免覆盖现有配置
            c.id = "cfg-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
            if (c.name == null || c.name.trim().isEmpty()) c.name = "导入配置 " + (n + 1);
            c.createdAt = System.currentTimeMillis();
            c.updatedAt = c.createdAt;
            configs.add(c);
            n++;
        }
        if (n > 0) persist();
        return n;
    }

    public String exportJson(String id) {
        ensureLoaded();
        TransferConfig c = id == null || id.trim().isEmpty() ? first() : get(id);
        if (c == null) return "[]";
        try {
            return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(Collections.singletonList(c));
        } catch (Exception e) {
            return "[]";
        }
    }

    public String exportAllJson() {
        ensureLoaded();
        try {
            return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(list());
        } catch (Exception e) {
            return "[]";
        }
    }

    private void applyMeta(TransferConfig c, String id, String name, String connectorId) {
        c.id = id;
        c.name = name;
        c.connectorId = connectorId;
        c.createdAt = System.currentTimeMillis();
        c.updatedAt = c.createdAt;
    }

    private synchronized void persist() {
        try {
            Files.createDirectories(baseDir);
            Path tmp = baseDir.resolve("configs.json.tmp");
            MAPPER.writeValue(tmp.toFile(), new ArrayList<>(configs));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.warn("保存多套配置失败: {}", e.getMessage());
        }
    }
}
