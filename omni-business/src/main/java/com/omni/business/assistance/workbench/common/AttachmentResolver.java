package com.omni.business.assistance.workbench.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.directory.service.DirectoryService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 附件解析器：后端读取附件内容并拼进 question（前端只传路径）。
 * 超出总长上限按附件占比截断，防止网关 500 / 卡死。
 */
@Service
public class AttachmentResolver {

    /** 单次上下文总长上限（字符） */
    public static final int MAX_CTX_CHARS = 1000000;
    /** 每个附件最大读取字符数（3MB 按 3 字节/字符估算） */
    private static final int MAX_ATTACH_CHARS = (int) (2L * 1024 * 1024 / 3);

    @Autowired private DirectoryService directoryService;

    /**
     * 读取 body 里 attachments（[{path}]）的内容，拼接进 question。
     * 无附件时原样返回。
     */
    public String resolve(JsonNode root, String question) {
        if (question == null) question = "";
        if (!root.has("attachments") || !root.get("attachments").isArray()) return question;
        List<JsonNode> atts = new ArrayList<>();
        for (JsonNode a : root.get("attachments")) if (a.isObject()) atts.add(a);
        if (atts.isEmpty()) return question;

        List<String> pieces = new ArrayList<>();
        int total = question.length();
        for (JsonNode a : atts) {
            String path = a.has("path") ? a.get("path").asText("") : (a.has("name") ? a.get("name").asText("") : "");
            if (path == null || path.isEmpty()) continue;
            String content;
            try {
                content = directoryService.readFile("local", path);
            } catch (Exception e) {
                content = "(文件读取失败: " + e.getMessage() + ")";
            }
            if (content.length() > MAX_ATTACH_CHARS) {
                content = content.substring(0, MAX_ATTACH_CHARS) + "\n…(文件超出 3MB 上限，已截断)";
            }
            pieces.add("【文件: " + path + "】\n" + content);
            total += content.length();
        }
        if (pieces.isEmpty()) return question;

        StringBuilder sb = new StringBuilder(question);
        sb.append("\n\n--- 附加文件上下文 ---\n");
        if (total <= MAX_CTX_CHARS) {
            for (String p : pieces) sb.append(p).append("\n\n");
        } else {
            int budget = Math.max(0, MAX_CTX_CHARS - (question.length() + 200));
            long allLen = 0;
            for (String p : pieces) allLen += Math.max(1, p.length());
            for (String p : pieces) {
                int len = p.length();
                if (len <= 0) continue;
                int keep = Math.max(500, (int) (budget * len / allLen));
                sb.append(len > keep ? p.substring(0, keep) + "\n…(上下文总量超限，已截断)" : p).append("\n\n");
            }
        }
        return sb.toString();
    }
}
