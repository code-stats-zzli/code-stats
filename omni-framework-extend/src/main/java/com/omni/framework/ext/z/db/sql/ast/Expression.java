package com.omni.framework.ext.z.db.sql.ast;

import com.omni.framework.ext.z.db.common.Row;
import com.omni.framework.ext.z.db.common.Value;

/** WHERE 表达式的唯一求值入口：给定一行，返回一个 Value。 */
public interface Expression {
    Value eval(Row row);
}
