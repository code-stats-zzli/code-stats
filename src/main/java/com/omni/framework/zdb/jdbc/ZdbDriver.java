package com.omni.framework.zdb.jdbc;

import com.omni.framework.zdb.api.Database;
import com.omni.framework.zdb.api.Session;

import java.sql.*;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * com.omni.framework.zdb JDBC 驱动。URL 格式：{@code jdbc:com.omni.framework.zdb:memory[:任意标识]}，
 * 每个连接对应一个独立的内存数据库实例。
 */
public final class ZdbDriver implements Driver {
    public static final String URL_PREFIX = "jdbc:com.omni.framework.zdb:";

    static {
        try {
            DriverManager.registerDriver(new ZdbDriver());
        } catch (SQLException ignored) {
            // ServiceLoader 已注册时忽略重复注册
        }
    }

    @Override
    public Connection connect(String url, Properties info) throws SQLException {
        if (!acceptsURL(url)) {
            return null;
        }
        Database database = Database.openInMemory();
        Session session = database.createSession();
        return JdbcProxy.connection(database, session, url);
    }

    @Override
    public boolean acceptsURL(String url) {
        return url != null && url.startsWith(URL_PREFIX);
    }

    @Override
    public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
        return new DriverPropertyInfo[0];
    }

    @Override
    public int getMajorVersion() {
        return 0;
    }

    @Override
    public int getMinorVersion() {
        return 1;
    }

    @Override
    public boolean jdbcCompliant() {
        return false;
    }

    @Override
    public Logger getParentLogger() {
        return Logger.getLogger("com.omni.framework.com.omni.framework.zdb.jdbc");
    }
}
