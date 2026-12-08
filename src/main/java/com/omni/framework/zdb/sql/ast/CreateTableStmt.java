package com.omni.framework.zdb.sql.ast;

import com.omni.framework.zdb.api.ResultSet;
import com.omni.framework.zdb.common.Column;
import com.omni.framework.zdb.sql.exec.ExecutionContext;
import com.omni.framework.zdb.sql.exec.Executor;

import java.util.List;

/** CREATE TABLE name (col type [PRIMARY KEY], ...)。 */
public final class CreateTableStmt implements Statement {
    private final String tableName;
    private final List<Column> columns;

    public CreateTableStmt(String tableName, List<Column> columns) {
        this.tableName = tableName;
        this.columns = columns;
    }

    public String tableName() {
        return tableName;
    }

    public List<Column> columns() {
        return columns;
    }

    @Override
    public ResultSet accept(Executor executor, ExecutionContext context) {
        return executor.execute(this, context);
    }
}
