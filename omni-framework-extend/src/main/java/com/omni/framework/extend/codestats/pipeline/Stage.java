package com.omni.framework.extend.codestats.pipeline;

public interface Stage<T, R> {
    R process(T input) throws Exception;
}