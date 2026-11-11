package com.omni.framework.ext.codestats.sorter;

import com.omni.framework.ext.codestats.core.FileInfo;

import java.util.Comparator;

public interface ResultSorter {
    Comparator<FileInfo> getComparator();
}
