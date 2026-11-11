package com.omni.framework.ext.codestats.core;

@FunctionalInterface
public interface ProgressListener {
    void onProgress(long current, long total);
}