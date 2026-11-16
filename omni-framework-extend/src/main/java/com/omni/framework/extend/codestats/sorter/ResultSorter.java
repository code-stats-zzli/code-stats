package com.omni.framework.extend.codestats.sorter;

import com.omni.framework.extend.codestats.core.FileInfo;

import java.util.Comparator;

public interface ResultSorter {
    Comparator<FileInfo> getComparator();
}
