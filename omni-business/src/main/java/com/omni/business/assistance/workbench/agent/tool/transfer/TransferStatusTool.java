package com.omni.business.assistance.workbench.agent.tool.transfer;

import com.omni.business.assistance.transfer.service.TransferConfigService;
import com.omni.business.assistance.transfer.service.TransferFileService;
import com.omni.business.assistance.transfer.service.TransferService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 传输任务状态：查看上传/下载任务的运行状态、任务记录、工作目录文件清单 */
@Component
public class TransferStatusTool implements AgentTool {

    @Autowired
    private TransferService transferService;

    @Autowired
    private TransferConfigService configService;

    @Autowired
    private TransferFileService fileService;

    @Override
    public String name() { return "transfer_status"; }

    @Override
    public String label() { return "传输任务状态"; }

    @Override
    public String group() { return "transfer"; }

    @Override
    public String description() {
        return "[文件传输]查看上传/下载传输任务的运行状态、最近任务记录、工作目录文件清单与调度配置；用于了解传输任务的当前进展与结果";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("detail", Map.of("type", "string", "description", "tasks(最近任务记录，默认) / files(工作目录文件清单) / config(传输配置)"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of());
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (transferService == null) return AgentToolResult.fail("传输服务不可用");
        try {
            String detail = AgentToolRegistry.str(args, "detail");
            if (detail == null || detail.isEmpty()) detail = "tasks";
            Map<String, Object> out = new LinkedHashMap<>();
            switch (detail) {
                case "files": {
                    if (fileService == null) return AgentToolResult.fail("文件清单服务不可用");
                    out.put("files", fileService.list());
                    break;
                }
                case "config": {
                    if (configService == null) return AgentToolResult.fail("配置服务不可用");
                    out.put("config", configService.get());
                    out.put("configPath", configService.baseDir().toAbsolutePath().toString());
                    break;
                }
                default: {
                    out.put("status", transferService.status());
                    out.put("jobs", transferService.listJobs());
                    break;
                }
            }
            return AgentToolResult.ok(AgentToolRegistry.json(out));
        } catch (Exception e) {
            return AgentToolResult.fail("传输状态读取失败: " + e.getMessage());
        }
    }
}
