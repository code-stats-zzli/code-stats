package com.omni.business.assistance.officesuite.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 中间文档模型：所有格式解析后统一归到此结构，所有格式导出都从此结构出发。
 * <p>转换 = parse(源格式) → SuiteDoc → export(目标格式)，无需两两配对。</p>
 */
public class SuiteDoc {
    private String title = "";
    private String sourceFormat = "";
    private List<SuiteBlock> blocks = new ArrayList<>();
    private Map<String, Object> meta = new LinkedHashMap<>();

    public SuiteDoc() {}

    public void add(SuiteBlock block) { if (block != null) blocks.add(block); }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title == null ? "" : title; }
    public String getSourceFormat() { return sourceFormat; }
    public void setSourceFormat(String sourceFormat) { this.sourceFormat = sourceFormat; }
    public List<SuiteBlock> getBlocks() { return blocks; }
    public void setBlocks(List<SuiteBlock> blocks) { this.blocks = blocks == null ? new ArrayList<>() : blocks; }
    public Map<String, Object> getMeta() { return meta; }
    public void setMeta(Map<String, Object> meta) { this.meta = meta == null ? new LinkedHashMap<>() : meta; }
}
