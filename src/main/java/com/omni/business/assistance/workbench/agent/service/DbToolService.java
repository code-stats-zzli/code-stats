package com.omni.business.assistance.workbench.agent.service;

import com.omni.business.datasource.service.DataSourceConfigService;
import com.omni.common.datasource.DynamicDataSourceManager;
import com.omni.common.datasource.model.DataSourceConfig;
import com.omni.framework.pool.SimpleDataSource;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据库工具：按数据源 id 执行 SQL，供 Agent 的 sql 步骤调用。
 * 复用项目已有的数据源配置与连接池（DynamicDataSourceManager），不新建连接体系。
 */
@Service
public class DbToolService {

    /** 单次查询最多返回行数 */
    private static final int MAX_ROWS = 200;

    @Autowired private DataSourceConfigService configService;

    public List<Map<String, Object>> query(String dsId, String db, String sql) throws Exception {
        if (dsId == null || dsId.trim().isEmpty()) {
            throw new IllegalArgumentException("未选择数据源，无法执行 SQL");
        }
        if (sql == null || sql.trim().isEmpty()) {
            throw new IllegalArgumentException("SQL 不能为空");
        }
        DataSourceConfig config = configService.getById(dsId.trim());
        if (config == null) throw new IllegalArgumentException("数据源不存在：" + dsId);

        SimpleDataSource dataSource = DynamicDataSourceManager.getOrCreateDataSource(config);
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection conn = dataSource.getConnection()) {
            if (db != null && !db.trim().isEmpty()) {
                try { conn.setCatalog(db.trim()); } catch (Exception ignored) {}
            }
            try (Statement stmt = conn.createStatement()) {
                stmt.setMaxRows(MAX_ROWS);
                boolean hasResultSet = stmt.execute(sql);
                if (!hasResultSet) {
                    Map<String, Object> info = new LinkedHashMap<>();
                    info.put("affectedRows", stmt.getUpdateCount());
                    rows.add(info);
                    return rows;
                }
                try (ResultSet rs = stmt.getResultSet()) {
                    ResultSetMetaData md = rs.getMetaData();
                    int cols = md.getColumnCount();
                    while (rs.next() && rows.size() < MAX_ROWS) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        for (int i = 1; i <= cols; i++) {
                            row.put(md.getColumnLabel(i), rs.getObject(i));
                        }
                        rows.add(row);
                    }
                }
            }
        }
        return rows;
    }

    /** 把行集渲染为等宽文本表格（用于对话流输出） */
    public String toTextTable(List<Map<String, Object>> rows) {
        if (rows == null || rows.isEmpty()) return "（无返回行）";
        Map<String, Object> first = rows.get(0);
        if (first.containsKey("affectedRows")) return "影响行数：" + first.get("affectedRows");

        List<String> headers = new ArrayList<>(first.keySet());
        StringBuilder sb = new StringBuilder();
        sb.append(String.join(" | ", headers)).append('\n');
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < headers.size(); i++) {
            if (i > 0) line.append("-+-");
            line.append(repeat('-', Math.max(3, headers.get(i).length())));
        }
        sb.append(line).append('\n');

        for (Map<String, Object> row : rows) {
            List<String> cells = new ArrayList<>();
            for (String h : headers) {
                Object v = row.get(h);
                String s = v == null ? "NULL" : String.valueOf(v);
                if (s.length() > 60) s = s.substring(0, 60) + "…";
                cells.add(s);
            }
            sb.append(String.join(" | ", cells)).append('\n');
        }
        sb.append("\n共 ").append(rows.size()).append(" 行");
        if (rows.size() >= MAX_ROWS) sb.append("（已截断）");
        return sb.toString();
    }

    private String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }
}
