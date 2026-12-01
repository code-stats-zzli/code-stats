package com.omni.business.assistance.diskmanager.model;

/** 文件分类汇总 */
public class CategoryStat {
    private String category;  // 文档/图片/...
    private long count;       // 文件数
    private long size;        // 总字节
    private double percent;   // 体积占比 0-100

    public CategoryStat() {}
    public CategoryStat(String category) { this.category = category; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public long getCount() { return count; }
    public void setCount(long count) { this.count = count; }
    public long getSize() { return size; }
    public void setSize(long size) { this.size = size; }
    public double getPercent() { return percent; }
    public void setPercent(double percent) { this.percent = percent; }
}
