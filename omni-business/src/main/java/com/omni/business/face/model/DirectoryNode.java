package com.omni.business.face.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 目录树节点（懒加载）。
 * <p>仅返回一层子节点，children 由前端按需再次请求 {@code /face/api/code/browse} 填充。</p>
 */
public class DirectoryNode {
    private String name;
    private String path;
    private String relativePath;
    private boolean directory;
    private boolean hasChildren;
    private long size;
    private long modified;
    private List<DirectoryNode> children = new ArrayList<>();

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public String getRelativePath() { return relativePath; }
    public void setRelativePath(String relativePath) { this.relativePath = relativePath; }
    public boolean isDirectory() { return directory; }
    public void setDirectory(boolean directory) { this.directory = directory; }
    public boolean isHasChildren() { return hasChildren; }
    public void setHasChildren(boolean hasChildren) { this.hasChildren = hasChildren; }
    public long getSize() { return size; }
    public void setSize(long size) { this.size = size; }
    public long getModified() { return modified; }
    public void setModified(long modified) { this.modified = modified; }
    public List<DirectoryNode> getChildren() { return children; }
    public void setChildren(List<DirectoryNode> children) { this.children = children; }
}