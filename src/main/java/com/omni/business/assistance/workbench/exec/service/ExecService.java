package com.omni.business.assistance.workbench.exec.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.io.File;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** 命令执行功能域：本地 ProcessBuilder 执行，带超时与高危命令拦截。 */
@Service
public class ExecService {

    @Autowired private WbStore store;

    public String exec(JsonNode root) {
        try {
            String cmd = store.text(root, "cmd");
            String cwd = store.text(root, "cwd");
            int timeout = root.has("timeout") ? root.get("timeout").asInt(30) : 30;
            if (cmd == null || cmd.trim().isEmpty()) return store.error("缺少 cmd");
            if (timeout < 1 || timeout > 300) timeout = 30;

            String danger = store.checkDangerous(cmd);
            if (danger != null) {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("success", false);
                result.put("blocked", true);
                result.put("error", "已拦截高危命令 (" + danger + ")。如确需执行，请在本地终端手动操作。");
                return com.omni.framework.util.JsonUtil.toJson(result);
            }

            File workDir = null;
            if (cwd != null && !cwd.trim().isEmpty()) {
                File candidate = new File(cwd.trim());
                if (candidate.isDirectory()) workDir = candidate;
            }
            if (workDir == null) workDir = new File(System.getProperty("user.dir"));

            ProcessBuilder pb = store.isWindows()
                    ? new ProcessBuilder("cmd.exe", "/c", cmd)
                    : new ProcessBuilder("sh", "-c", cmd);
            pb.directory(workDir);
            pb.redirectErrorStream(true);

            long t0 = System.currentTimeMillis();
            Process process = pb.start();
            String output;
            try (InputStream in = process.getInputStream()) { output = store.readStream(in); }
            boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("success", false);
                result.put("error", "命令执行超时 (" + timeout + " 秒)");
                result.put("output", output);
                result.put("durationMs", System.currentTimeMillis() - t0);
                return com.omni.framework.util.JsonUtil.toJson(result);
            }
            int exitCode = process.exitValue();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", exitCode == 0);
            result.put("exitCode", exitCode);
            result.put("output", output);
            result.put("cwd", workDir.getAbsolutePath());
            result.put("durationMs", System.currentTimeMillis() - t0);
            return com.omni.framework.util.JsonUtil.toJson(result);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }
}
