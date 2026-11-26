package com.omni.business.assistance.repoarch.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 顶层组件：一组文件 + 依赖统计 + 中心性评分结果。 */
public class Component {
    private final String name;
    private final List<SourceFile> files = new ArrayList<>();
    private final Set<String> languages = new LinkedHashSet<>();

    private int inDegree;      // 入度：被多少组件依赖
    private int outDegree;     // 出度：依赖多少组件
    private int score;         // 中心性评分（in + out 加权）
    private int rank;          // 排名（从 1 开始）

    public Component(String name) { this.name = name; }

    public String getName() { return name; }
    public List<SourceFile> getFiles() { return files; }
    public Set<String> getLanguages() { return languages; }

    public void addFile(SourceFile f) {
        files.add(f);
        languages.add(f.getLanguage());
    }

    public int getFileCount() { return files.size(); }
    public int getImportCount() {
        int n = 0;
        for (SourceFile f : files) n += f.getImports().size();
        return n;
    }

    public int getInDegree() { return inDegree; }
    public void setInDegree(int inDegree) { this.inDegree = inDegree; }
    public int getOutDegree() { return outDegree; }
    public void setOutDegree(int outDegree) { this.outDegree = outDegree; }
    public int getScore() { return score; }
    public void setScore(int score) { this.score = score; }
    public int getRank() { return rank; }
    public void setRank(int rank) { this.rank = rank; }
}
