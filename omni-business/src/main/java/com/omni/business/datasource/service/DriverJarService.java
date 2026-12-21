package com.omni.business.datasource.service;

import com.omni.common.datasource.driver.DriverJar;
import com.omni.common.util.DriverFileNameParser;
import com.omni.common.util.DriverResourceScanner;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.ext.resource.JsonTableStore;
import com.omni.framework.spring.annotation.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * 驱动 jar 服务。
 *
 * <p>存储默认走磁盘：{@code resources/database/driver_jar.json}（统一资源入口 {@link JsonTableStore}），
 * JAR 二进制由 Jackson 以 Base64 形式存入 JSON，不再依赖 JDBC 表。</p>
 *
 * <p>唯一性约束：{@code db_type + version}；name 恒等于 db_type。</p>
 */
@Service
public class DriverJarService {
    private static final Logger log = LoggerFactory.getLogger(DriverJarService.class);

    private static final String TABLE = "driver_jar";
    private static final String ID_FIELD = "id";

    // ==================== 查询 ====================

    /** 完整列表（含 JAR 数据，供驱动加载/合并视图使用） */
    public List<DriverJar> listAll() throws Exception {
        List<DriverJar> list = JsonTableStore.list(TABLE, DriverJar.class);
        list.sort((a, b) -> {
            int t = String.valueOf(a.getDbType()).compareToIgnoreCase(String.valueOf(b.getDbType()));
            if (t != 0) return t;
            long ta = a.getCreateTime() == null ? 0 : a.getCreateTime().getTime();
            long tb = b.getCreateTime() == null ? 0 : b.getCreateTime().getTime();
            return Long.compare(tb, ta);
        });
        return list;
    }

    public List<DriverJar> listByDbType(String dbType) throws Exception {
        List<DriverJar> all = listAll();
        if (dbType == null || dbType.trim().isEmpty()) return all;
        String type = DriverFileNameParser.normalizeDbType(dbType);
        List<DriverJar> out = new ArrayList<>();
        for (DriverJar j : all) {
            if (type.equalsIgnoreCase(j.getDbType())) out.add(j);
        }
        return out;
    }

    /** 轻量列表（不含 JAR 数据，供下拉框/列表接口使用） */
    public List<DriverJar> listMeta() throws Exception {
        return stripJarData(listAll());
    }

    /** 轻量列表（不含 JAR 数据，供下拉框/列表接口使用） */
    public List<DriverJar> listMetaByDbType(String dbType) throws Exception {
        return stripJarData(listByDbType(dbType));
    }

    private static List<DriverJar> stripJarData(List<DriverJar> list) {
        List<DriverJar> out = new ArrayList<>();
        for (DriverJar j : list) {
            DriverJar meta = new DriverJar();
            meta.setId(j.getId());
            meta.setName(j.getName());
            meta.setDbType(j.getDbType());
            meta.setVersion(j.getVersion());
            meta.setFileName(j.getFileName());
            meta.setCreateTime(j.getCreateTime());
            out.add(meta);
        }
        return out;
    }

    public DriverJar getById(String id) throws Exception {
        return JsonTableStore.get(TABLE, ID_FIELD, id, DriverJar.class);
    }

    public String findExistingId(String dbType, String version) throws Exception {
        for (DriverJar j : JsonTableStore.list(TABLE, DriverJar.class)) {
            if (String.valueOf(j.getDbType()).equalsIgnoreCase(dbType == null ? "" : dbType.trim())
                    && String.valueOf(j.getVersion()).equalsIgnoreCase(version == null ? "" : version.trim())) {
                return j.getId();
            }
        }
        return null;
    }

    // ==================== 保存（落盘） ====================

    public boolean save(DriverJar driver) throws Exception {
        String dbType = DriverFileNameParser.normalizeDbType(driver.getDbType());
        if (!DriverFileNameParser.isAllowedDbType(dbType)) {
            throw new IllegalArgumentException("不支持的数据库类型: " + driver.getDbType()
                    + "（仅支持 " + String.join("/", DriverFileNameParser.ALLOWED_DB_TYPES) + "）");
        }
        if (driver.getVersion() == null || driver.getVersion().trim().isEmpty()) {
            throw new IllegalArgumentException("驱动版本 version 不能为空");
        }
        if (driver.getJarData() == null || driver.getJarData().length == 0) {
            throw new IllegalArgumentException("驱动 jar 文件不能为空");
        }
        String originalFileName = driver.getFileName();
        if (originalFileName == null || originalFileName.trim().isEmpty()) {
            throw new IllegalArgumentException("驱动原始文件名不能为空");
        }
        if (!originalFileName.trim().toLowerCase().endsWith(".jar")) {
            throw new IllegalArgumentException("只允许上传 .jar 文件");
        }

        String version = driver.getVersion().trim();
        if (findExistingId(dbType, version) != null) {
            throw new IllegalStateException("驱动已存在（dbType=" + dbType
                    + " / version=" + version + "），不可重复上传");
        }

        driver.setId(UUID.randomUUID().toString().replace("-", ""));
        driver.setName(dbType);
        driver.setDbType(dbType);
        driver.setVersion(version);
        driver.setFileName(originalFileName.trim());
        if (driver.getCreateTime() == null) driver.setCreateTime(new Date());
        JsonTableStore.saveBean(TABLE, ID_FIELD, driver);

        // 同步落盘到 resources/drivers（失败仅告警，不影响主存储）
        syncToResourceDir(driver);
        log.info("驱动已保存到磁盘: id={}, dbType={}, version={}, file={}, size={}B",
                driver.getId(), dbType, version, driver.getFileName(), driver.getJarData().length);
        return true;
    }

    // ==================== 更新 ====================

    public boolean update(DriverJar driver) throws Exception {
        String dbType = DriverFileNameParser.normalizeDbType(driver.getDbType());
        if (!DriverFileNameParser.isAllowedDbType(dbType)) {
            throw new IllegalArgumentException("不支持的数据库类型: " + driver.getDbType());
        }
        String version = driver.getVersion() == null ? null : driver.getVersion().trim();
        if (version == null || version.isEmpty()) {
            throw new IllegalArgumentException("驱动版本 version 不能为空");
        }
        if (driver.getJarData() != null && driver.getJarData().length > 0
                && (driver.getFileName() == null || !driver.getFileName().trim().toLowerCase().endsWith(".jar"))) {
            throw new IllegalArgumentException("只允许上传 .jar 文件");
        }

        DriverJar existing = getById(driver.getId());
        if (existing == null) return false;

        existing.setName(dbType);
        existing.setDbType(dbType);
        existing.setVersion(version);
        if (driver.getJarData() != null && driver.getJarData().length > 0) {
            existing.setJarData(driver.getJarData());
            existing.setFileName(driver.getFileName());
        }
        JsonTableStore.saveBean(TABLE, ID_FIELD, existing);
        if (driver.getJarData() != null && driver.getJarData().length > 0) syncToResourceDir(existing);
        log.info("驱动已更新: id={}, dbType={}, version={}", existing.getId(), dbType, version);
        return true;
    }

    // ==================== 删除 ====================

    public boolean delete(String id) throws Exception {
        DriverJar d = getById(id);
        boolean ok = JsonTableStore.delete(TABLE, ID_FIELD, id);
        if (ok && d != null && d.getVersion() != null && d.getFileName() != null) {
            try {
                String storageName = DriverFileNameParser.buildStorageName(
                        d.getDbType(), d.getVersion(), d.getFileName());
                Path target = DriverResourceScanner.getDriversDir().resolve(storageName);
                if (Files.deleteIfExists(target)) log.info("已删除资源目录中的驱动文件: {}", target);
            } catch (Exception e) {
                log.warn("删除驱动落盘文件失败: id=" + id, e);
            }
        }
        return ok;
    }

    // ==================== 资源目录导入 ====================

    public List<DriverJar> importFromResourceDir(String dbTypeFilter) throws Exception {
        String filter = (dbTypeFilter == null || dbTypeFilter.trim().isEmpty())
                ? null : DriverFileNameParser.normalizeDbType(dbTypeFilter);

        List<DriverJar> imported = new ArrayList<>();
        for (DriverResourceScanner.DriverFile df : DriverResourceScanner.scan()) {
            if (filter != null && !filter.equalsIgnoreCase(df.dbType)) continue;
            if (findExistingId(df.dbType, df.version) != null) {
                log.info("驱动已存在，跳过: {} {}", df.dbType, df.version);
                continue;
            }
            DriverJar dj = new DriverJar();
            dj.setId(UUID.randomUUID().toString().replace("-", ""));
            dj.setName(df.dbType);
            dj.setDbType(df.dbType);
            dj.setVersion(df.version);
            dj.setFileName(df.originalFileName);
            dj.setJarData(Files.readAllBytes(df.jarPath));
            dj.setCreateTime(new Date());
            JsonTableStore.saveBean(TABLE, ID_FIELD, dj);
            imported.add(dj);
            log.info("从资源目录导入驱动: dbType={}, version={}", df.dbType, df.version);
        }
        return imported;
    }

    private static void syncToResourceDir(DriverJar driver) {
        try {
            Path saved = DriverResourceScanner.writeJar(
                    driver.getDbType(), driver.getVersion(),
                    driver.getFileName(), driver.getJarData());
            log.info("驱动已同步到资源目录: {}", saved);
        } catch (Exception e) {
            log.warn("驱动同步到资源目录失败: id=" + driver.getId() + ", reason=" + e.getMessage());
        }
    }
}
