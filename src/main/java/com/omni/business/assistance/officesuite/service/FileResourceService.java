package com.omni.business.assistance.officesuite.service;

import com.omni.business.assistance.directory.service.DirectoryService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 导出文件资源服务：把 Agent / Office 工具生成的产物统一落盘到
 * resources/download/ 目录（资源管理界面"导出下载"类型可见），
 * 并返回绝对路径 + 可下载 URL（/directory/resources/download?type=download&path=...）。
 */
@Service
public class FileResourceService {

    @Autowired
    private DirectoryService directoryService;

    /** 把字节数组保存为下载资源，返回 {storedName, absolutePath, downloadUrl, size} */
    public Map<String, Object> storeBytes(byte[] content, String originalName) throws Exception {
        if (content == null) content = new byte[0];
        String safeName = sanitize(originalName);
        Map<String, Object> saved = directoryService.uploadResource(
                DirectoryService.RES_TYPE_DOWNLOAD, "", safeName, content);
        return buildResult(saved, content.length);
    }

    /** 把文本保存为下载资源（UTF-8） */
    public Map<String, Object> storeText(String content, String originalName) throws Exception {
        byte[] bytes = (content == null ? "" : content).getBytes(StandardCharsets.UTF_8);
        return storeBytes(bytes, originalName);
    }

    /** Base64 内容 → 二进制保存 */
    public Map<String, Object> storeBase64(String base64, String originalName) throws Exception {
        byte[] bytes = Base64.getDecoder().decode(base64 == null ? "" : base64);
        return storeBytes(bytes, originalName);
    }

    /** 组装返回结构（含绝对路径与下载 URL） */
    private Map<String, Object> buildResult(Map<String, Object> saved, int size) throws Exception {
        String storedName = String.valueOf(saved.get("storedName"));
        Path filePath = directoryService.getResourceFilePath(
                DirectoryService.RES_TYPE_DOWNLOAD, storedName);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("type", DirectoryService.RES_TYPE_DOWNLOAD);
        m.put("storedName", storedName);
        m.put("fileName", saved.get("displayName"));
        m.put("path", filePath.toString());
        m.put("size", size);
        m.put("downloadUrl", "/directory/resources/download?type=download&path="
                + java.net.URLEncoder.encode(storedName, "UTF-8"));
        return m;
    }

    private String sanitize(String name) {
        if (name == null || name.trim().isEmpty()) {
            name = "file_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        }
        String s = new java.io.File(name).getName(); // 去掉路径部分
        s = s.replaceAll("[\u0000/\\\\:*?\"<>|]", "_");
        if (s.contains("..")) s = s.replace("..", "__");
        return s;
    }
}
