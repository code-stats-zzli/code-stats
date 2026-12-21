package com.omni.framework.ext.z.db.sql.ast;

import com.omni.framework.ext.z.db.api.ResultSet;
import com.omni.framework.ext.z.db.common.Value;
import com.omni.framework.ext.z.db.sql.exec.ExecutionContext;
import com.omni.framework.ext.z.db.sql.exec.Executor;

import java.util.LinkedHashMap;
import java.util.Map;

/** UPDATE name SET col = v, ... [WHERE expr]。 */
public final class UpdateStmt implements Statement {
    private final String tableName;
    private final Map<String, Value> assignments;
    private final Expression where;

    public UpdateStmt(String tableName, Map<String, Value> assignments, Expression where) {
        this.tableName = tableName;
        this.assignments = new LinkedHashMap<>(assignments);
        this.where = where;
    }

    public String tableName() {
        return tableName;
    }

    public Map<String, Value> assignments() {
        return assignments;
    }

    public Expression where() {
        return where;
    }

    @Override
    public ResultSet accept(Executor executor, ExecutionContext context) {
        return executor.execute(this, context);
    }
}
