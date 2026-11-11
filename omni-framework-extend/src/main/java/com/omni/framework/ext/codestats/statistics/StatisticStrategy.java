package com.omni.framework.ext.codestats.statistics;

import com.omni.framework.ext.codestats.core.FileInfo;

import java.nio.file.Path;

public interface StatisticStrategy {
    void analyze(Path file, FileInfo info);
}
