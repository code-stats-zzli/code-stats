package com.omni.framework.ext.expression;

public interface ExpressionParser {
    Expression parse(String expression) throws ExpressionException;
}