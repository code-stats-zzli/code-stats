package com.omni.framework.extend.codestats.statistics;

import com.omni.framework.extend.codestats.core.FileInfo;

import java.nio.file.Path;

public interface StatisticStrategy {
    void analyze(Path file, FileInfo info);
}
