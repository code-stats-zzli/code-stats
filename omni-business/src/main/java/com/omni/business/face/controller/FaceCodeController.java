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