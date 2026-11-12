package com.omni.business.face.model;

import java.util.ArrayList;
import java.util.List;

public class ImportModels {
    public static class ParseRequest {
        private String content;
        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
    }

    public static class ImportRequest {
        private String targetRoot;
        private String conflictStrategy = "overwrite"; // overwrite | skip
        private String content;
        /** ★ 新增：选中的文件相对路径；为空表示导入全部文件 */
        private List<String> selectedPaths;

        public String getTargetRoot() { return targetRoot; }
        public void setTargetRoot(String targetRoot) { this.targetRoot = targetRoot; }
        public String getConflictStrategy() { return conflictStrategy; }
        public void setConflictStrategy(String conflictStrategy) { this.conflictStrategy = conflictStrategy; }
        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
        public List<String> getSelectedPaths() { return selectedPaths; }
        public void setSelectedPaths(List<String> selectedPaths) { this.selectedPaths = selectedPaths; }
    }

    public static class FileNode {
        private String path;
        private long size;
        public FileNode(String path, long size) { this.path = path; this.size = size; }
        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
        public long getSize() { return size; }
        public void setSize(long size) { this.size = size; }
    }

    public static class ParseResponse {
        private List<FileNode> files = new ArrayList<>();
        private int total;
        private long totalSize;
        private String error;
        public List<FileNode> getFiles() { return files; }
        public void setFiles(List<FileNode> files) { this.files = files; }
        public int getTotal() { return total; }
        public void setTotal(int total) { this.total = total; }
        public long getTotalSize() { return totalSize; }
        public void setTotalSize(long totalSize) { this.totalSize = totalSize; }
        public String getError() { return error; }
        public void setError(String error) { this.error = error; }
    }

    public static class ImportLog {
        private String path;
        private String status; // SUCCESS | SKIPPED | FAILED
        private String message;
        public ImportLog(String path, String status, String message) {
            this.path = path; this.status = status; this.message = message;
        }
        public String getPath() { return path; }
        public String getStatus() { return status; }
        public String getMessage() { return message; }
    }

    public static class ImportResponse {
        private int total;
        private int success;
        private int failed;
        /** ★ 未选中而跳过的文件数（仅供前端展示"跳过"明细统计） */
        private int skipped;
        private List<ImportLog> logs = new ArrayList<>();
        public int getTotal() { return total; }
        public void setTotal(int total) { this.total = total; }
        public int getSuccess() { return success; }
        public void setSuccess(int success) { this.success = success; }
        public int getFailed() { return failed; }
        public void setFailed(int failed) { this.failed = failed; }
        public int getSkipped() { return skipped; }
        public void setSkipped(int skipped) { this.skipped = skipped; }
        public List<ImportLog> getLogs() { return logs; }
        public void setLogs(List<ImportLog> logs) { this.logs = logs; }
    }
}