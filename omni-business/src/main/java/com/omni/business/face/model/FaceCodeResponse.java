package com.omni.business.face.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class FaceCodeResponse {
    private List<FileItem> files = new ArrayList<>();
    private Summary summary = new Summary();
    private Map<String, LanguageSummary> languages = new LinkedHashMap<>();
    private String mergeOutput;
    private String mergeToken;
    private String mergeFileName;
    /** ★ 新增：本次合并实际生效的粒度（line/method/class） */
    private String mergeGranularity;

    public static class FileItem {
        private String path;
        private long lines;
        private long codeLines;
        private long commentLines;
        private long blankLines;
        private String language;
        private int complexity;
        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
        public long getLines() { return lines; }
        public void setLines(long lines) { this.lines = lines; }
        public long getCodeLines() { return codeLines; }
        public void setCodeLines(long codeLines) { this.codeLines = codeLines; }
        public long getCommentLines() { return commentLines; }
        public void setCommentLines(long commentLines) { this.commentLines = commentLines; }
        public long getBlankLines() { return blankLines; }
        public void setBlankLines(long blankLines) { this.blankLines = blankLines; }
        public String getLanguage() { return language; }
        public void setLanguage(String language) { this.language = language; }
        public int getComplexity() { return complexity; }
        public void setComplexity(int complexity) { this.complexity = complexity; }
    }

    public static class Summary {
        private int totalFiles;
        private long totalLines;
        private long totalCodeLines;
        private long totalCommentLines;
        private long totalBlankLines;
        public int getTotalFiles() { return totalFiles; }
        public void setTotalFiles(int totalFiles) { this.totalFiles = totalFiles; }
        public long getTotalLines() { return totalLines; }
        public void setTotalLines(long totalLines) { this.totalLines = totalLines; }
        public long getTotalCodeLines() { return totalCodeLines; }
        public void setTotalCodeLines(long totalCodeLines) { this.totalCodeLines = totalCodeLines; }
        public long getTotalCommentLines() { return totalCommentLines; }
        public void setTotalCommentLines(long totalCommentLines) { this.totalCommentLines = totalCommentLines; }
        public long getTotalBlankLines() { return totalBlankLines; }
        public void setTotalBlankLines(long totalBlankLines) { this.totalBlankLines = totalBlankLines; }
    }

    public static class LanguageSummary {
        private long files;
        private long lines;
        private long code;
        private long comments;
        private long blanks;
        public long getFiles() { return files; }
        public void setFiles(long files) { this.files = files; }
        public long getLines() { return lines; }
        public void setLines(long lines) { this.lines = lines; }
        public long getCode() { return code; }
        public void setCode(long code) { this.code = code; }
        public long getComments() { return comments; }
        public void setComments(long comments) { this.comments = comments; }
        public long getBlanks() { return blanks; }
        public void setBlanks(long blanks) { this.blanks = blanks; }
    }

    public List<FileItem> getFiles() { return files; }
    public void setFiles(List<FileItem> files) { this.files = files; }
    public Summary getSummary() { return summary; }
    public void setSummary(Summary summary) { this.summary = summary; }
    public Map<String, LanguageSummary> getLanguages() { return languages; }
    public void setLanguages(Map<String, LanguageSummary> languages) { this.languages = languages; }
    public String getMergeOutput() { return mergeOutput; }
    public void setMergeOutput(String mergeOutput) { this.mergeOutput = mergeOutput; }
    public String getMergeToken() { return mergeToken; }
    public void setMergeToken(String mergeToken) { this.mergeToken = mergeToken; }
    public String getMergeFileName() { return mergeFileName; }
    public void setMergeFileName(String mergeFileName) { this.mergeFileName = mergeFileName; }
    public String getMergeGranularity() { return mergeGranularity; }
    public void setMergeGranularity(String mergeGranularity) { this.mergeGranularity = mergeGranularity; }
}