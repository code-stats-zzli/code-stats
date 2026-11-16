package com.omni.framework.extend.expression.util;

import com.omni.framework.extend.expression.ExpressionException;

public interface PropertyAccessor {
    Object getProperty(Object target, String property) throws ExpressionException;
    void setProperty(Object target, String property, Object value) throws ExpressionException;
}