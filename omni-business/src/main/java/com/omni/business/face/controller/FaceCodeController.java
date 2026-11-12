package com.omni.business.face.controller;

import com.omni.business.face.model.DirectoryNode;
import com.omni.business.face.model.FaceCodeRequest;
import com.omni.business.face.model.FaceCodeResponse;
import com.omni.business.face.service.FaceCodeService;
import com.omni.business.face.service.MergeOutputRegistry;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.RequestParam;
import com.omni.framework.spring.annotation.RestController;
import com.omni.framework.tomcat.servlet.HttpServletResponse;

import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

@RestController
@RequestMapping("/face/api/code")
public class FaceCodeController {

    private final FaceCodeService service = new FaceCodeService();

    @RequestMapping("/config")
    public Map<String, Object> config() {
        return service.defaultConfig();
    }

    /**
     * 目录浏览（懒加载）。
     * <p>path 为空时返回 config.yaml 的 rootDir；否则返回该目录下一层子节点。</p>
     */
    @RequestMapping("/browse")
    public DirectoryNode browse(@RequestParam(value = "path", required = false) String path) {
        return service.browseDirectory(path);
    }

    @RequestMapping("/analyze")
    public FaceCodeResponse analyze(@RequestBody FaceCodeRequest req) {
        return service.analyze(req);
    }

    @RequestMapping("/download")
    public void download(
            @RequestParam(value = "token", required = false) String token,
            @RequestParam(value = "file", required = false) String file,
            HttpServletResponse response) throws Exception {

        Path path = MergeOutputRegistry.resolve(token);

        // 兼容旧参数：只允许下载确实存在的文件；新前端只传 token
        if (path == null && file != null && !file.trim().isEmpty()) {
            Path legacy = Paths.get(file).toAbsolutePath().normalize();
            if (Files.isRegularFile(legacy) && Files.isReadable(legacy)) {
                path = legacy;
            }
        }

        if (path == null || !Files.isRegularFile(path) || !Files.isReadable(path)) {
            response.setStatus(404, "Not Found");
            response.write("合并文件不存在或已过期");
            response.send();
            return;
        }

        String fileName = path.getFileName().toString();
        String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8.name()).replace("+", "%20");
        response.setHeader("Content-Disposition",
                "attachment; filename=\"" + fileName.replace("\"", "") + "\"; filename*=UTF-8''" + encoded);

        try (InputStream in = Files.newInputStream(path)) {
            response.sendStatic(in, "application/octet-stream", Files.size(path));
        }
    }
}