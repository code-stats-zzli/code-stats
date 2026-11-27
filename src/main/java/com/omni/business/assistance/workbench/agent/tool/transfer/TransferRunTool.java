package com.omni.business.assistance.workbench.agent.tool.transfer;

import com.omni.business.assistance.transfer.model.TransferJob;
import com.omni.business.assistance.transfer.service.TransferService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 传输任务执行：立即触发一次上传或下载任务（按传输配置执行），确认/取消待确认任务 */
@Component
public class TransferRunTool implements AgentTool {

    @Autowired
    private TransferService transferService;

    @Override
    public String name() { return "transfer_run"; }

    @Override
    public String label() { return "执行传输任务"; }

    @Override
    public String group() { return "transfer"; }

    @Override
    public String description() {
        return "[文件传输]立即触发一次上传或下载任务（按传输配置执行）；或确认/取消一个待确认任务（action=confirm|cancel + id）。用于主动发起文件上传下载";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("action", Map.of("type", "string", "description", "download(立即下载) / upload(立即上传) / confirm(确认待确认任务) / cancel(取消待确认任务)"));
        props.put("id", Map.of("type", "string", "description", "待确认任务 id（action=confirm/cancel 时必填）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("action"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (transferService == null) return AgentToolResult.fail("传输服务不可用");
        String action = AgentToolRegistry.str(args, "action");
        if (action == null || action.isEmpty()) action = "upload";
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            switch (action) {
                case "download": {
                    TransferJob job = transferService.downloadNow("AGENT");
                    out.put("success", true);
                    out.put("job", job);
                    out.put("message", "下载任务已启动（异步执行，稍后用 transfer_status 查看结果）");
                    break;
                }
                case "confirm":
                case "cancel": {
                    String id = AgentToolRegistry.str(args, "id");
                    if (id == null || id.isEmpty()) return AgentToolResult.fail("缺少 id 参数（待确认任务 id）");
                    Map<String, Object> r = transferService.confirm(id, "confirm".equals(action));
                    return AgentToolResult.ok(AgentToolRegistry.json(r));
                }
                case "upload":
                default: {
                    TransferJob job = transferService.uploadNow("AGENT");
                    out.put("success", true);
                    out.put("job", job);
                    out.put("message", "上传任务已启动（异步执行，稍后用 transfer_status 查看结果）");
                    break;
                }
            }
            return AgentToolResult.ok(AgentToolRegistry.json(out));
        } catch (Exception e) {
            return AgentToolResult.fail("传输任务操作失败: " + e.getMessage());
        }
    }
}
