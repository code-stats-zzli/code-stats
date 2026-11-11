package com.omni.framework.ext.codestats.pipeline;

public interface Stage<T, R> {
    R process(T input) throws Exception;
}