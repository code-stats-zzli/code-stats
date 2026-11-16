package com.omni.framework.extend.expression.function;

@FunctionalInterface
public interface FunctionResolver {
    Object resolve(Object... args) throws Exception;
}