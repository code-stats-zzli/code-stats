package com.omni.business.assistance.diskmanager.service;

import com.omni.business.assistance.diskmanager.model.DiskVolume;
import com.omni.framework.spring.annotation.Service;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 磁盘信息服务：列出本机所有磁盘及容量使用情况 */
@Service
public class DiskInfoService {

    /** 列出所有磁盘卷 */
    public List<DiskVolume> listVolumes() {
        List<DiskVolume> list = new ArrayList<>();
        File[] roots = File.listRoots();
        if (roots == null) return list;
        for (File root : roots) {
            String name = root.getAbsolutePath();
            long total = root.getTotalSpace();
            long usable = root.getUsableSpace();
            long used = Math.max(0, total - usable);
            DiskVolume v = new DiskVolume();
            v.setName(name);
            v.setDisplayName(name);
            // 前端检索/扫描统一用 disk:<根路径> 作为 rootType
            v.setRootType("disk:" + name);
            v.setTotalSpace(total);
            v.setUsableSpace(usable);
            v.setUsedSpace(used);
            v.setUsagePercent(total > 0 ? Math.round(used * 10000.0 / total) / 100.0 : 0);
            v.setType(typeOf(root, name));
            v.setRoot(true);
            list.add(v);
        }
        return list;
    }

    /** 简化判断磁盘类型（Java 标准库无精确 API，按盘符/容量近似） */
    private String typeOf(File root, String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.startsWith("\\\\") || n.contains("network")) return "网络驱动器";
        if (totalGiB(root) <= 2) return "可移动磁盘";
        return "本地磁盘";
    }

    private double totalGiB(File root) {
        return root.getTotalSpace() / (1024.0 * 1024 * 1024);
    }
}
