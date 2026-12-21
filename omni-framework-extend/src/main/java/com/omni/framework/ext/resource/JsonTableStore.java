package com.omni.framework.ext.resource;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.framework.ext.crypto.CryptoKeyStore;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.ext.z.db.runtime.ZdbRuntime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 统一资源访问入口：JSON 多数据表存储。
 *
 * <p>默认每张表对应 {@code {user.dir}/resources/database/<表名>.json} 一个文件，
 * 也支持按业务分组，例如 {@code group="user"} → {@code resources/user/<表名>.json}。
 * 文件内容为记录数组，支持多条数据存储。</p>
 *
 * <p>统一能力：</p>
 * <ul>
 *   <li>按表名读写、按主键增删改写（{@link #rows}/{@link #upsert}/{@link #delete}）；</li>
 *   <li>JavaBean 与表行自动映射（{@link #list}/{@link #get}/{@link #saveBean}）；</li>
 *   <li>敏感字段 SM4 加解密（{@link #encryptField}/{@link #decryptField}），密文带 {SM4:id} 前缀；</li>
 *   <li>写入采用临时文件 + 原子移动，避免中途崩溃留下半个 JSON。</li>
 * </ul>
 *
 * <p><b>存储后端</b>：由 application.properties 的 {@code storage.backend} 决定。
 * 默认 {@code zdb}——所有读写转发到 {@link ZdbRuntime} 内存库，由运行时负责加载与定时持久化；
 * 设为 {@code disk} 则使用本类原有的直接文件读写实现。调用方无需改动。</p>
 */
public final class JsonTableStore {
    private static final Logger log = LoggerFactory.getLogger(JsonTableStore.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Path BASE = Paths.get(System.getProperty("user.dir"), "resources").toAbsolutePath().normalize();
    private static final String DEFAULT_GROUP = "database";

    private JsonTableStore() {}

    private static volatile Boolean zdbEnabledCache;
    private static volatile ZdbRuntime zdbRuntime;

    /** 当前是否走 zdb 内存后端（进程内判定一次）。 */
    public static boolean zdbEnabled() {
        if (zdbEnabledCache == null) {
            synchronized (JsonTableStore.class) {
                if (zdbEnabledCache == null) {
                    ZdbRuntime runtime = ZdbRuntime.get();
                    zdbRuntime = runtime;
                    zdbEnabledCache = runtime != null;
                }
            }
        }
        return zdbEnabledCache;
    }

    /** 供诊断接口读取实际运行时实例。 */
    public static ZdbRuntime zdb() {
        zdbEnabled();
        return zdbRuntime;
    }

    /** 默认存储根目录 resources/database */
    public static Path root() { return resolveRoot(DEFAULT_GROUP); }

    /** 指定分组的存储根目录，例如 user → resources/user */
    public static Path root(String group) { return resolveRoot(group); }

    private static Path resolveRoot(String group) {
        String g = (group == null || group.trim().isEmpty()) ? DEFAULT_GROUP : group.trim();
        if (!g.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("非法分组名: " + group);
        }
        return BASE.resolve(g);
    }

    /** 表名对应的 JSON 文件路径（默认 database 分组） */
    public static Path tablePath(String table) { return tablePath(DEFAULT_GROUP, table); }

    /** 指定分组下表名对应的 JSON 文件路径 */
    public static Path tablePath(String group, String table) {
        return resolveRoot(group).resolve(safeName(table) + ".json");
    }

    private static String safeName(String table) {
        if (table == null || !table.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("非法表名: " + table);
        }
        return table;
    }

    // ==================== 原始行读写 ====================

    @SuppressWarnings("unchecked")
    public static synchronized List<Map<String, Object>> rows(String table) {
        return rows(DEFAULT_GROUP, table);
    }

    @SuppressWarnings("unchecked")
    public static synchronized List<Map<String, Object>> rows(String group, String table) {
        if (zdbEnabled()) return zdbRuntime.rows(group, table);
        Path p = tablePath(group, table);
        if (!Files.isRegularFile(p)) return new ArrayList<>();
        try {
            byte[] bytes = Files.readAllBytes(p);
            if (bytes.length == 0) return new ArrayList<>();
            List<Map<String, Object>> list = MAPPER.readValue(bytes,
                    new TypeReference<List<Map<String, Object>>>() {});
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            log.warn("读取 JSON 表失败: " + group + "/" + table + " -> " + p, e);
            return new ArrayList<>();
        }
    }

    public static synchronized void writeRows(String table, List<Map<String, Object>> rows) {
        writeRows(DEFAULT_GROUP, table, rows);
    }

    public static synchronized void writeRows(String group, String table, List<Map<String, Object>> rows) {
        if (zdbEnabled()) {
            zdbRuntime.writeRows(group, table, rows);
            return;
        }
        Path p = tablePath(group, table);
        try {
            Files.createDirectories(p.getParent());
            Path tmp = p.resolveSibling(p.getFileName().toString() + ".tmp");
            Files.write(tmp, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(rows));
            Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            throw new IllegalStateException("保存 JSON 表失败: " + group + "/" + table
                    + " -> " + p + ": " + e.getMessage(), e);
        }
    }

    // ==================== 对象映射 ====================

    public static <T> List<T> list(String table, Class<T> clazz) {
        return list(DEFAULT_GROUP, table, clazz);
    }

    public static <T> List<T> list(String group, String table, Class<T> clazz) {
        List<T> out = new ArrayList<>();
        for (Map<String, Object> row : rows(group, table)) {
            try {
                out.add(MAPPER.convertValue(row, clazz));
            } catch (Exception e) {
                log.warn("JSON 表行转换失败: table=" + group + "/" + table + ", row=" + row, e);
            }
        }
        return out;
    }

    public static <T> T get(String table, String idField, Object id, Class<T> clazz) {
        return get(DEFAULT_GROUP, table, idField, id, clazz);
    }

    public static <T> T get(String group, String table, String idField, Object id, Class<T> clazz) {
        if (id == null) return null;
        if (zdbEnabled()) {
            Map<String, Object> row = zdbRuntime.get(group, table, idField, id);
            if (row == null) return null;
            try { return MAPPER.convertValue(row, clazz); } catch (Exception e) { return null; }
        }
        for (Map<String, Object> row : rows(group, table)) {
            if (String.valueOf(id).equals(String.valueOf(row.get(idField)))) {
                try { return MAPPER.convertValue(row, clazz); } catch (Exception e) { return null; }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public static <T> void saveBean(String table, String idField, T bean) {
        saveBean(DEFAULT_GROUP, table, idField, bean);
    }

    @SuppressWarnings("unchecked")
    public static <T> void saveBean(String group, String table, String idField, T bean) {
        Map<String, Object> row = MAPPER.convertValue(bean, new TypeReference<Map<String, Object>>() {});
        upsert(group, table, idField, row);
    }

    // ==================== 主键增删改写 ====================

    public static synchronized void upsert(String table, String idField, Map<String, Object> row) {
        upsert(DEFAULT_GROUP, table, idField, row);
    }

    public static synchronized void upsert(String group, String table, String idField, Map<String, Object> row) {
        if (zdbEnabled()) {
            zdbRuntime.upsert(group, table, idField, row);
            return;
        }
        Object id = row.get(idField);
        List<Map<String, Object>> all = rows(group, table);
        boolean replaced = false;
        for (int i = 0; i < all.size(); i++) {
            if (id != null && String.valueOf(id).equals(String.valueOf(all.get(i).get(idField)))) {
                all.set(i, row);
                replaced = true;
                break;
            }
        }
        if (!replaced) all.add(row);
        writeRows(group, table, all);
    }

    public static synchronized boolean delete(String table, String idField, Object id) {
        return delete(DEFAULT_GROUP, table, idField, id);
    }

    public static synchronized boolean delete(String group, String table, String idField, Object id) {
        if (id == null) return false;
        if (zdbEnabled()) return zdbRuntime.delete(group, table, idField, id);
        List<Map<String, Object>> all = rows(group, table);
        boolean removed = all.removeIf(r -> String.valueOf(id).equals(String.valueOf(r.get(idField))));
        if (removed) writeRows(group, table, all);
        return removed;
    }

    public static synchronized boolean exists(String table, String field, Object value) {
        return exists(DEFAULT_GROUP, table, field, value);
    }

    public static synchronized boolean exists(String group, String table, String field, Object value) {
        if (value == null) return false;
        if (zdbEnabled()) return zdbRuntime.exists(group, table, field, value);
        for (Map<String, Object> row : rows(group, table)) {
            if (String.valueOf(value).equalsIgnoreCase(String.valueOf(row.get(field)))) return true;
        }
        return false;
    }

    // ==================== 敏感字段 SM4 ====================

    /** 明文才加密，已是密文则原样保留（避免重复加密） */
    public static void encryptField(Map<String, Object> row, String field) {
        Object v = row.get(field);
        if (v instanceof String && !((String) v).isEmpty() && !CryptoKeyStore.isEncrypted((String) v)) {
            row.put(field, CryptoKeyStore.sm4Encrypt((String) v));
        }
    }

    /** 解密失败时保留原值并告警，避免一条坏数据导致整表不可用 */
    public static void decryptField(Map<String, Object> row, String field) {
        Object v = row.get(field);
        if (v instanceof String && !((String) v).isEmpty()) {
            String s = (String) v;
            if (!CryptoKeyStore.isEncrypted(s)) return;
            try {
                row.put(field, CryptoKeyStore.sm4Decrypt(s));
            } catch (Exception e) {
                log.warn("字段解密失败，保留原值: table 字段=" + field + ", 原因=" + e.getMessage());
            }
        }
    }
}
