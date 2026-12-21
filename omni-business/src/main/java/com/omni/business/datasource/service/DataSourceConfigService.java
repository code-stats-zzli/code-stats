package com.omni.business.datasource.service;

import com.omni.common.datasource.DynamicDataSourceManager;
import com.omni.common.datasource.model.DataSourceConfig;
import com.omni.framework.ext.crypto.CryptoKeyStore;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.ext.resource.JsonTableStore;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * 数据源（连接管理）配置服务。
 *
 * <p>存储默认走磁盘：{@code resources/database/datasource_config.json}，
 * 通过统一资源入口 {@link JsonTableStore} 读写；不再依赖 JDBC 表。</p>
 *
 * <p>密码字段落盘前用 SM4 加密（{@code {SM4:id}...} 前缀），
 * 读取时解密为明文供上层使用；动态数据源注册始终使用明文密码。</p>
 */
@Service
public class DataSourceConfigService {

    private static final Logger log = LoggerFactory.getLogger(DataSourceConfigService.class);

    private static final String TABLE = "datasource_config";
    private static final String ID_FIELD = "id";
    private static final String PASSWORD_FIELD = "password";

    // ==================== 查询 ====================

    public List<DataSourceConfig> listAll() throws Exception {
        List<DataSourceConfig> list = JsonTableStore.list(TABLE, DataSourceConfig.class);
        for (DataSourceConfig c : list) {
            c.setPassword(decryptPassword(c.getPassword()));
        }
        return list;
    }

    public DataSourceConfig getById(String id) throws Exception {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("数据源 id 不能为空");
        }
        DataSourceConfig c = JsonTableStore.get(TABLE, ID_FIELD, id, DataSourceConfig.class);
        if (c != null) c.setPassword(decryptPassword(c.getPassword()));
        return c;
    }

    // ==================== 保存 ====================

    /**
     * 保存数据源：id 为空 → 新增（生成 UUID）；id 非空 → 更新。
     * 注意：必须先判断新增/更新，再生成 id。
     */
    public boolean save(DataSourceConfig config) throws Exception {
        if (config == null) throw new IllegalArgumentException("数据源配置不能为空");

        boolean isNew = (config.getId() == null || config.getId().trim().isEmpty());
        if (isNew) config.setId(UUID.randomUUID().toString().replace("-", ""));
        if (config.getStatus() == null) config.setStatus(1);

        Date now = new Date();
        if (config.getCreateTime() == null) config.setCreateTime(now);
        config.setUpdateTime(now);

        // 落盘副本：密码加密，避免修改调用方持有的明文对象
        DataSourceConfig stored = copy(config);
        stored.setPassword(encryptPassword(config.getPassword()));
        JsonTableStore.saveBean(TABLE, ID_FIELD, stored);

        log.info("数据源已保存到磁盘: id={}, name={}, dbType={}, host={}:{}/{}, status={}, 操作={}",
                config.getId(), config.getName(), config.getDbType(),
                config.getHost(), config.getPort(), config.getDatabaseName(),
                config.getStatus(), isNew ? "新增" : "更新");

        // 动态数据源注册使用明文配置
        try {
            if (config.getStatus() == 1) {
                DynamicDataSourceManager.getOrCreateDataSource(config);
            } else {
                DynamicDataSourceManager.removeDataSource(config.getId());
            }
        } catch (Exception e) {
            log.warn("数据源已落盘，但动态池同步失败: id=" + config.getId(), e);
        }
        return true;
    }

    // ==================== 删除 ====================

    public boolean delete(String id) throws Exception {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("数据源 id 不能为空");
        }
        try {
            DynamicDataSourceManager.removeDataSource(id);
        } catch (Exception e) {
            log.warn("移除动态数据源失败（可能未注册）: " + id, e);
        }
        boolean ok = JsonTableStore.delete(TABLE, ID_FIELD, id);
        log.info("删除数据源: id={}, success={}", id, ok);
        return ok;
    }

    // ==================== 连接测试 ====================

    public boolean testConnection(DataSourceConfig config) {
        if (config == null) {
            log.warn("testConnection: 配置为空");
            return false;
        }
        log.info("测试数据源连接: dbType={}, host={}:{}/{}, user={}",
                config.getDbType(), config.getHost(), config.getPort(),
                config.getDatabaseName(), config.getUsername());

        boolean generatedId = false;
        try {
            generatedId = config.generateIdIfNull();
            DynamicDataSourceManager.getOrCreateDataSource(config).getConnection().close();
            log.info("测试数据源连接成功: dbType={}, host={}:{}",
                    config.getDbType(), config.getHost(), config.getPort());
            return true;
        } catch (Exception e) {
            log.error("测试数据源连接失败: dbType={}, host={}:{}/{}, 原因={}",
                    config.getDbType(), config.getHost(), config.getPort(),
                    config.getDatabaseName(), rootCauseMessage(e), e);
            return false;
        } finally {
            if (generatedId) {
                try { DynamicDataSourceManager.removeDataSource(config.getId()); } catch (Exception ignored) {}
            }
        }
    }

    // ==================== 启动加载 ====================

    public void loadAllOnStartup() throws Exception {
        List<DataSourceConfig> list = listAll();
        log.info("启动时加载数据源（磁盘存储），共 {} 个", list.size());
        for (DataSourceConfig config : list) {
            try {
                DynamicDataSourceManager.getOrCreateDataSource(config);
                log.info("数据源已加载: id={}, name={}", config.getId(), config.getName());
            } catch (Exception e) {
                log.error("数据源加载失败: id={}, name={}, 原因={}",
                        config.getId(), config.getName(), rootCauseMessage(e), e);
            }
        }
    }

    // ==================== 工具 ====================

    private static String encryptPassword(String plain) {
        if (plain == null || plain.isEmpty() || CryptoKeyStore.isEncrypted(plain)) return plain;
        return CryptoKeyStore.sm4Encrypt(plain);
    }

    private static String decryptPassword(String stored) {
        if (stored == null || stored.isEmpty() || !CryptoKeyStore.isEncrypted(stored)) return stored;
        try {
            return CryptoKeyStore.sm4Decrypt(stored);
        } catch (Exception e) {
            log.warn("数据源密码解密失败，保留原值: " + e.getMessage());
            return stored;
        }
    }

    private static DataSourceConfig copy(DataSourceConfig c) {
        DataSourceConfig o = new DataSourceConfig();
        o.setId(c.getId());
        o.setName(c.getName());
        o.setDbType(c.getDbType());
        o.setHost(c.getHost());
        o.setPort(c.getPort());
        o.setDatabaseName(c.getDatabaseName());
        o.setUsername(c.getUsername());
        o.setPassword(c.getPassword());
        o.setDriverClass(c.getDriverClass());
        o.setDriverJar(c.getDriverJar());
        o.setConnectionProperties(c.getConnectionProperties());
        o.setVersion(c.getVersion());
        o.setStatus(c.getStatus());
        o.setCreateTime(c.getCreateTime());
        o.setUpdateTime(c.getUpdateTime());
        return o;
    }

    private String rootCauseMessage(Throwable e) {
        if (e == null) return "未知错误";
        Throwable cur = e;
        while (cur.getCause() != null && cur.getCause() != cur) cur = cur.getCause();
        String msg = cur.getMessage();
        return cur.getClass().getSimpleName() + ": " + (msg == null ? "(no message)" : msg);
    }
}
