package com.omni.framework.extend.codestats.format;

/**
 * 合并文件格式唯一来源：写入端（MergeFilesStage）与导入解析端共用。
 */
public final class MergeFileFormat {

    public static final String HEADER_PREFIX = "// ======== ";
    public static final String HEADER_SUFFIX = " ========";
    public static final String BASE64_TAG = "[BASE64]";

    private MergeFileFormat() {}

    public static String header(String relativePath) {
        String rel = relativePath == null ? "" : relativePath.replace('\\', '/');
        return "\n" + HEADER_PREFIX + rel + HEADER_SUFFIX + "\n";
    }

    public static boolean isHeader(String line) {
        if (line == null) return false;
        String t = line.trim();
        return t.startsWith(HEADER_PREFIX) && t.endsWith(HEADER_SUFFIX);
    }

    public static String parseHeaderPath(String line) {
        if (!isHeader(line)) return null;
        String t = line.trim();
        return t.substring(HEADER_PREFIX.length(), t.length() - HEADER_SUFFIX.length()).trim();
    }

    public static String aiPrompt() {
        return "\n// ============================================================\n" +
                "// 📌 CodeStats 可导入合并文件\n" +
                "// ============================================================\n" +
                "// 每个文件以如下分隔头开始：\n" +
                "//     // ======== <相对路径> ========\n" +
                "// 分隔头后紧跟原始内容；二进制文件以 [BASE64] 标记，后接 base64。\n" +
                "// 导入时 targetRoot 设为原项目根目录，即可完整还原多模块结构。\n" +
                "// ============================================================\n";
    }
}