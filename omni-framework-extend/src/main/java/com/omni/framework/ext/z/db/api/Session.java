package com.omni.framework.ext.z.db.api;

import com.omni.framework.ext.z.db.common.ZdbException;
import com.omni.framework.ext.z.db.engine.DatabaseEngine;
import com.omni.framework.ext.z.db.sql.exec.ExecutionContext;
import com.omni.framework.ext.z.db.sql.exec.Executor;
import com.omni.framework.ext.z.db.sql.lexer.Lexer;
import com.omni.framework.ext.z.db.sql.parser.Parser;
import com.omni.framework.ext.z.db.sql.ast.Statement;
import com.omni.framework.ext.z.db.txn.Transaction;

import java.util.ArrayList;
import java.util.List;

/**
 * 一次会话执行上下文：SQL 字符串 → Lexer → Parser → Statement → Executor → ResultSet。
 * 会话保存显式事务状态；同一 Session 不是线程安全的，并发请各建 Session。
 */
public final class Session implements AutoCloseable {
    private final DatabaseEngine engine;
    private final Executor executor;
    private final ExecutionContext context;
    private boolean closed;

    public Session(DatabaseEngine engine) {
        this.engine = engine;
        this.executor = new Executor(engine);
        this.context = new ExecutionContext(this);
    }

    /** 执行一段 SQL，返回最后一条语句的结果；DML 结果中带 updateCount。 */
    public ResultSet execute(String sql) {
        List<ResultSet> results = executeAll(sql);
        return results.isEmpty() ? ResultSet.empty(-1) : results.get(results.size() - 1);
    }

    /** 执行分号分隔的多条语句，逐条返回结果。显式事务失败时自动回滚。 */
    public List<ResultSet> executeAll(String sql) {
        ensureOpen();
        List<Statement> statements = new Parser(new Lexer(sql)).parseAll();
        List<ResultSet> results = new ArrayList<>();
        try {
            for (Statement statement : statements) {
                results.add(statement.accept(executor, context));
            }
            return results;
        } catch (RuntimeException e) {
            Transaction txn = context.transaction();
            if (txn != null) {
                engine.transactionManager().rollback(txn);
                context.transaction(null);
            }
            throw e;
        }
    }

    public Transaction currentTransaction() {
        return context.transaction();
    }

    public DatabaseEngine engine() {
        return engine;
    }

    public boolean isClosed() {
        return closed;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        Transaction txn = context.transaction();
        if (txn != null) {
            engine.transactionManager().rollback(txn);
            context.transaction(null);
        }
        engine.lockManager().unlockCurrentThread();
        closed = true;
    }

    private void ensureOpen() {
        if (closed) {
            throw new ZdbException("Session 已关闭");
        }
    }
}
