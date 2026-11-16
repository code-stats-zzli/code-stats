package com.omni.framework.extend.codestats.sorter;

import com.omni.framework.extend.codestats.core.FileInfo;
import java.util.Comparator;

public class ByNameSorter implements ResultSorter {
    @Override
    public Comparator<FileInfo> getComparator() {
        return Comparator.comparing(f -> f.getPath().toString());
    }
}