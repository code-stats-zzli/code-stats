package com.omni.framework.ext.zprobe.model;

/** 一条可解释证据：哪一层、哪个来源、说人话的摘要、原始字节片段。 */
public record Evidence(
        String layer,
        String source,
        String summary,
        String rawSnippet) {

    public static Evidence of(String layer, String source, String summary, String raw) {
        return new Evidence(layer, source, summary, raw == null ? "" : truncate(raw, 240));
    }

    private static String truncate(String value, int limit) {
        String v = value.replaceAll("[\\r\\n\\t]+", " ").trim();
        return v.length() > limit ? v.substring(0, limit) + "…" : v;
    }
}
