package com.omni.framework.ext.codestats.sorter;


import com.omni.framework.ext.codestats.core.FileInfo;

import java.util.Comparator;

public class ByFileNameSorter implements ResultSorter {
    @Override
    public Comparator<FileInfo> getComparator() {
        return Comparator.comparing(f -> f.getPath().toString());
    }
}
