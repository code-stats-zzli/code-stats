package com.omni.framework.extend.expression;

public interface ExpressionParser {
    Expression parse(String expression) throws ExpressionException;
}