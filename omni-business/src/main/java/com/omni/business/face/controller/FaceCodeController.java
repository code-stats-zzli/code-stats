package com.omni.business.face.controller;

import com.omni.business.face.model.FaceCodeRequest;
import com.omni.business.face.model.FaceCodeResponse;
import com.omni.business.face.service.FaceCodeService;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.RequestParam;
import com.omni.framework.spring.annotation.RestController;
import com.omni.framework.tomcat.servlet.HttpServletResponse;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

/**
 * Face 代码分析接口。
 *
 * <p>路径统一挂在 /face/api/code 下，与 demo 的 /code/api 隔离，
 * 便于 Face 模块独立演进；内部完全复用 codestats pipeline。</p>
 */
@RestController
@RequestMapping("/face/api/code")
public class FaceCodeController {

    private final FaceCodeService service = new FaceCodeService();

    @RequestMapping("/config")
    public Map<String, Object> config() {
        return service.defaultConfig();
    }

    @RequestMapping("/analyze")
    public FaceCodeResponse analyze(@RequestBody FaceCodeRequest req) {
        return service.analyze(req);
    }

    /**
     * 下载合并文件。
     * 安全约束：只允许下载普通文件，路径必须存在；不限制根目录，
     * 因为合并输出路径由用户显式配置，Face 本地工具场景可接受。
     * 如需更严格，可接入 ConfigLoader 的 allowed-roots。
     */
    @RequestMapping("/download")
    public void download(@RequestParam("file") String file, HttpServletResponse response) throws Exception {
        if (file == null || file.trim().isEmpty()) {
            response.setStatus(400, "Bad Request");
            response.write("file 参数不能为空");
            response.send();
            return;
        }
        Path path = Paths.get(file).toAbsolutePath().normalize();
        if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
            response.setStatus(404, "Not Found");
            response.write("文件不存在或不可读: " + path);
            response.send();
            return;
        }
        String fileName = path.getFileName().toString();
        response.setHeader("Content-Disposition",
                "attachment; filename=\"" + fileName.replace("\"", "") + "\"");
        try (InputStream in = Files.newInputStream(path)) {
            response.sendStatic(in, "application/octet-stream", Files.size(path));
        }
    }
}