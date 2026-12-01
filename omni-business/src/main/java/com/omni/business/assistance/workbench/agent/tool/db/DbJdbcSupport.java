package com.omni.business.assistance.workbench.agent.tool.db;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据库 JDBC 元数据辅助：列表格、表字段（列名/类型/主键/可空/注释）。
 * <p>供 db_tables / db_columns 工具复用，避免重复实现。</p>
 */
public final class DbJdbcSupport {

    private DbJdbcSupport() {}

    /** 用已打开连接列数据库表 */
    public static List<String> listTables(Connection conn) throws Exception {
        List<String> tables = new ArrayList<>();
        DatabaseMetaData md = conn.getMetaData();
        try (ResultSet rs = md.getTables(null, null, "%", new String[]{"TABLE", "VIEW"})) {
            while (rs.next()) {
                String tn = rs.getString("TABLE_NAME");
                if (tn != null) tables.add(tn);
            }
        }
        return tables;
    }

    /** 描述一张表的字段：列名/类型/主键/可空 */
    public static Map<String, Object> describeTable(Connection conn, String table) throws Exception {
        List<Map<String, Object>> cols = new ArrayList<>();
        List<String> pks = new ArrayList<>();
        DatabaseMetaData md = conn.getMetaData();
        try (ResultSet pkRs = md.getPrimaryKeys(null, null, table)) {
            while (pkRs.next()) {
                String cn = pkRs.getString("COLUMN_NAME");
                if (cn != null) pks.add(cn);
            }
        }
        try (ResultSet rs = md.getColumns(null, null, table, "%")) {
            while (rs.next()) {
                Map<String, Object> c = new LinkedHashMap<>();
                String colName = rs.getString("COLUMN_NAME");
                c.put("column", colName);
                c.put("type", rs.getString("TYPE_NAME") + "(" + rs.getInt("COLUMN_SIZE") + ")");
                c.put("nullable", rs.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls);
                c.put("pk", pks.contains(colName));
                c.put("default", rs.getString("COLUMN_DEF"));
                c.put("comment", rs.getString("REMARKS"));
                cols.add(c);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("columnCount", cols.size());
        out.put("columns", cols);
        return out;
    }

    /** 推断 dbType：优先显式值，否则从 url 判断 */
    public static String inferDbType(String dbType, String url) {
        if (dbType != null && !dbType.trim().isEmpty()) return dbType.trim().toLowerCase();
        if (url == null) return "mysql";
        String u = url.toLowerCase();
        if (u.contains("postgresql")) return "postgresql";
        if (u.contains("oracle")) return "oracle";
        if (u.contains("dm")) return "dm";
        if (u.contains("sqlserver")) return "sqlserver";
        return "mysql";
    }

    /** 按 dbType 规约端口 */
    public static int defaultPort(String dbType) {
        if (dbType == null) return 3306;
        String t = dbType.toLowerCase();
        if (t.contains("postgres")) return 5432;
        if (t.contains("oracle")) return 1521;
        if (t.contains("dm")) return 5236;
        if (t.contains("sqlserver")) return 1433;
        return 3306;
    }

    /** 按 dbType 规约驱动类 */
    public static String inferDriver(String dbType) {
        if (dbType == null) return null;
        String t = dbType.toLowerCase();
        if (t.contains("postgres")) return "org.postgresql.Driver";
        if (t.contains("oracle")) return "oracle.jdbc.OracleDriver";
        if (t.contains("dm")) return "dm.jdbc.driver.DmDriver";
        if (t.contains("sqlserver")) return "com.microsoft.sqlserver.jdbc.SQLServerDriver";
        return "com.mysql.cj.jdbc.Driver";
    }

    /** 从 jdbc url 提取 host */
    public static String extractHost(String url) {
        if (url == null) return "127.0.0.1";
        try {
            String s = url.replaceFirst("(?i)jdbc:[a-zA-Z0-9]+://", "");
            int slash = s.indexOf('/');
            if (slash >= 0) s = s.substring(0, slash);
            int colon = s.indexOf(':');
            if (colon >= 0) s = s.substring(0, colon);
            s = s.replaceAll("[\\[\\]]", "");
            return s.isEmpty() ? "127.0.0.1" : s;
        } catch (Exception e) { return "127.0.0.1"; }
    }

    /** 从 jdbc url 提取端口 */
    public static Integer extractPort(String url) {
        if (url == null) return null;
        try {
            String s = url.replaceFirst("(?i)jdbc:[a-zA-Z0-9]+://", "");
            int slash = s.indexOf('/');
            if (slash >= 0) s = s.substring(0, slash);
            int colon = s.indexOf(':');
            if (colon >= 0) {
                String p = s.substring(colon + 1).replaceAll("[^0-9].*$", "");
                if (!p.isEmpty()) return Integer.parseInt(p);
            }
            return null;
        } catch (Exception e) { return null; }
    }

    /** 从 jdbc url 提取库名/实例 */
    public static String extractDatabase(String url) {
        if (url == null) return "";
        try {
            String s = url.replaceFirst("(?i)jdbc:[a-zA-Z0-9]+://", "");
            int slash = s.indexOf('/');
            if (slash < 0) return "";
            s = s.substring(slash + 1);
            int q = s.indexOf('?');
            if (q >= 0) s = s.substring(0, q);
            s = s.replaceAll("[:;&].*$", "");
            return s.replaceAll("\\W", "");
        } catch (Exception e) { return ""; }
    }
}
