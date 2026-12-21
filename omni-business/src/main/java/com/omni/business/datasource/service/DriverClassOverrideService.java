package com.omni.business.datasource.service;

import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.ext.resource.JsonTableStore;
import com.omni.framework.spring.annotation.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 驱动类映射覆盖服务。
 *
 * <p>存储默认走磁盘统一入口：{@code resources/database/driver_class_override.json}，
 * 每条记录形如 {@code {"key":"mysql:8.0.33","driverClass":"com.mysql.cj.jdbc.Driver"}}。</p>
 *
 * <p>首次使用时，若旧文件 {@code resources/drivers/driver-class-overrides.properties} 存在，
 * 会自动迁移一次到 JSON 表，避免历史配置丢失。</p>
 *
 * <p>优先级：本服务 override > jar 文件内推导 > 按 dbType 规则推断。</p>
 */
@Service
public class DriverClassOverrideService {
    private static final Logger log = LoggerFactory.getLogger(DriverClassOverrideService.class);

    private static final String TABLE = "driver_class_override";
    private static final String KEY_FIELD = "key";
    private static final String CLASS_FIELD = "driverClass";
    private static final String LEGACY_FILE = "driver-class-overrides.properties";

    private static volatile boolean migrated = false;

    // ==================== 存储路径 ====================

    private static Path legacyPath() {
        return Paths.get(System.getProperty("user.dir"), "resources", "drivers", LEGACY_FILE)
                .toAbsolutePath().normalize();
    }

    private static synchronized void ensureMigrated() {
        if (migrated) return;
        migrated = true;
        if (!JsonTableStore.rows(TABLE).isEmpty()) return;
        Path old = legacyPath();
        if (!Files.isRegularFile(old)) return;
        try (java.io.InputStream is = Files.newInputStream(old)) {
            Properties props = new Properties();
            props.load(new java.io.InputStreamReader(is, StandardCharsets.UTF_8));
            for (String name : props.stringPropertyNames()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put(KEY_FIELD, name.toLowerCase());
                row.put(CLASS_FIELD, props.getProperty(name).trim());
                JsonTableStore.upsert(TABLE, KEY_FIELD, row);
            }
            log.info("驱动类映射已从旧 properties 迁移到 JSON 表: {} 条", props.size());
        } catch (Exception e) {
            log.warn("迁移旧驱动类映射失败: " + old, e);
        }
    }

    private static String makeKey(String dbType, String version) {
        if (dbType == null || version == null) return null;
        return dbType.trim().toLowerCase() + ":" + version.trim().toLowerCase();
    }

    private static String str(Object o) { return o == null ? null : String.valueOf(o); }

    // ==================== 对外 API ====================

    /** 获取 override，没有返回 null */
    public String getOverride(String dbType, String version) {
        ensureMigrated();
        String k = makeKey(dbType, version);
        if (k == null) return null;
        for (Map<String, Object> row : JsonTableStore.rows(TABLE)) {
            if (k.equalsIgnoreCase(str(row.get(KEY_FIELD)))) return str(row.get(CLASS_FIELD));
        }
        return null;
    }

    /** 设置 override；传空则删除 */
    public void setOverride(String dbType, String version, String driverClass) {
        ensureMigrated();
        String k = makeKey(dbType, version);
        if (k == null) return;
        if (driverClass == null || driverClass.trim().isEmpty()) {
            removeOverride(dbType, version);
            return;
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put(KEY_FIELD, k);
        row.put(CLASS_FIELD, driverClass.trim());
        JsonTableStore.upsert(TABLE, KEY_FIELD, row);
    }

    /** 移除 override */
    public void removeOverride(String dbType, String version) {
        ensureMigrated();
        String k = makeKey(dbType, version);
        if (k != null) JsonTableStore.delete(TABLE, KEY_FIELD, k);
    }

    /** 全量（只读） */
    public Map<String, String> getAll() {
        ensureMigrated();
        Map<String, String> out = new LinkedHashMap<>();
        for (Map<String, Object> row : JsonTableStore.rows(TABLE)) {
            String k = str(row.get(KEY_FIELD));
            if (k != null) out.put(k, str(row.get(CLASS_FIELD)));
        }
        return Collections.unmodifiableMap(out);
    }

    /** 版本号变了 → 迁移 key（oldVersion → newVersion） */
    public void renameKey(String dbType, String oldVersion, String newVersion) {
        ensureMigrated();
        String oldKey = makeKey(dbType, oldVersion);
        String newKey = makeKey(dbType, newVersion);
        if (oldKey == null || newKey == null || oldKey.equals(newKey)) return;
        String value = null;
        for (Map<String, Object> row : JsonTableStore.rows(TABLE)) {
            if (oldKey.equalsIgnoreCase(str(row.get(KEY_FIELD)))) {
                value = str(row.get(CLASS_FIELD));
                break;
            }
        }
        if (value == null) return;
        JsonTableStore.delete(TABLE, KEY_FIELD, oldKey);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put(KEY_FIELD, newKey);
        row.put(CLASS_FIELD, value);
        JsonTableStore.upsert(TABLE, KEY_FIELD, row);
    }
}
