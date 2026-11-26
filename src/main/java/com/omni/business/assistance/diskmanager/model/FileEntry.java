package com.omni.business.assistance.diskmanager.model;

/** 单个文件/目录条目：检索、扫描、分类共用 */
public class FileEntry {
    private String path;          // 绝对路径
    private String name;          // 文件名
    private String ext;           // 扩展名（小写，无点）
    private long size;            // 字节（目录为 0 或累计）
    private long modified;        // 最后修改时间 millis
    private boolean directory;    // 是否目录
    private String category;      // 分类：文档/图片/视频/音频/压缩包/程序/代码/其它
    private String reason;        // 命中原因：大文件/垃圾文件/关键词等（扫描报告用）

    public FileEntry() {}

    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getExt() { return ext; }
    public void setExt(String ext) { this.ext = ext; }
    public long getSize() { return size; }
    public void setSize(long size) { this.size = size; }
    public long getModified() { return modified; }
    public void setModified(long modified) { this.modified = modified; }
    public boolean isDirectory() { return directory; }
    public void setDirectory(boolean directory) { this.directory = directory; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
}
