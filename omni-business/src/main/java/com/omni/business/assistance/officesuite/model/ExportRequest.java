package com.omni.business.assistance.officesuite.model;

import java.util.ArrayList;
import java.util.List;

/** 导出请求：目标格式 + 标题 + 元素数组。 */
public class ExportRequest {
    private String target = "docx";
    private String title = "文档";
    private String fileName = "";
    private List<SuiteBlock> blocks = new ArrayList<>();
    private MapOptions options = new MapOptions();

    public static class MapOptions {
        private String font = "微软雅黑";
        private int fontSize = 11;
        private String author = "OmniCode OfficeSuite";
        private boolean landscape = false;

        public String getFont() { return font; }
        public void setFont(String font) { this.font = font; }
        public int getFontSize() { return fontSize; }
        public void setFontSize(int fontSize) { this.fontSize = fontSize; }
        public String getAuthor() { return author; }
        public void setAuthor(String author) { this.author = author; }
        public boolean isLandscape() { return landscape; }
        public void setLandscape(boolean landscape) { this.landscape = landscape; }
    }

    public String getTarget() { return target; }
    public void setTarget(String target) { this.target = target; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public List<SuiteBlock> getBlocks() { return blocks; }
    public void setBlocks(List<SuiteBlock> blocks) { this.blocks = blocks == null ? new ArrayList<>() : blocks; }
    public MapOptions getOptions() { return options; }
    public void setOptions(MapOptions options) { this.options = options == null ? new MapOptions() : options; }
}
