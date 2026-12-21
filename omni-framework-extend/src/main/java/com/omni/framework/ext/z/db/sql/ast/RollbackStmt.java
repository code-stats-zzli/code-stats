package com.omni.framework.ext.z.db.sql.ast;

import com.omni.framework.ext.z.db.api.ResultSet;
import com.omni.framework.ext.z.db.sql.exec.ExecutionContext;
import com.omni.framework.ext.z.db.sql.exec.Executor;

/** ROLLBACK：按 Undo Log 逆序回滚显式事务。 */
public final class RollbackStmt implements Statement {
    @Override
    public ResultSet accept(Executor executor, ExecutionContext context) {
        return executor.execute(this, context);
    }
}
