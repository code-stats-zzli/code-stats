package com.omni.framework.zdb.sql.exec;

import com.omni.framework.zdb.api.Session;
import com.omni.framework.zdb.txn.Transaction;

/** 一次执行上下文：当前 Session 与其显式事务。 */
public final class ExecutionContext {
    private final Session session;
    private Transaction transaction;

    public ExecutionContext(Session session) {
        this.session = session;
    }

    public Session session() {
        return session;
    }

    public Transaction transaction() {
        return transaction;
    }

    public void transaction(Transaction transaction) {
        this.transaction = transaction;
    }
}
