package com.omni.framework.extend.codestats.core;

@FunctionalInterface
public interface ProgressListener {
    void onProgress(long current, long total);
}