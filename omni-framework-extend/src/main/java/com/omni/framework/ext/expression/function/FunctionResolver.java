package com.omni.framework.ext.expression.function;

@FunctionalInterface
public interface FunctionResolver {
    Object resolve(Object... args) throws Exception;
}