package com.omni.business.assistance.diskmanager.model;

/** 磁盘卷信息 */
public class DiskVolume {
    private String name;          // 盘符 / 挂载点，如 C:\
    private String displayName;   // 展示名
    private String rootType;      // 前端检索根标识，如 disk:C:\
    private long totalSpace;      // 总容量（字节）
    private long usableSpace;     // 可用容量
    private long usedSpace;       // 已用容量
    private double usagePercent;  // 使用率 0-100
    private String type;          // 类型：本地磁盘 / 可移动 / 网络 / 未知
    private boolean root;         // 是否可浏览

    public DiskVolume() {}

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getRootType() { return rootType; }
    public void setRootType(String rootType) { this.rootType = rootType; }
    public long getTotalSpace() { return totalSpace; }
    public void setTotalSpace(long totalSpace) { this.totalSpace = totalSpace; }
    public long getUsableSpace() { return usableSpace; }
    public void setUsableSpace(long usableSpace) { this.usableSpace = usableSpace; }
    public long getUsedSpace() { return usedSpace; }
    public void setUsedSpace(long usedSpace) { this.usedSpace = usedSpace; }
    public double getUsagePercent() { return usagePercent; }
    public void setUsagePercent(double usagePercent) { this.usagePercent = usagePercent; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public boolean isRoot() { return root; }
    public void setRoot(boolean root) { this.root = root; }
}
