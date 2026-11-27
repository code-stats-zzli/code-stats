package com.omni.business.assistance.workbench.agent.tool.disk;

import com.omni.business.assistance.diskmanager.service.FileOperateService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 磁盘回收站：把文件移入隔离区（可恢复）、列出隔离区/恢复文件。破坏性操作需 allowWrite=true */
@Component
public class DiskRecycleTool implements AgentTool {

    @Autowired
    private FileOperateService fileOperateService;

    @Override
    public String name() { return "disk_recycle"; }

    @Override
    public String label() { return "磁盘回收站"; }

    @Override
    public String group() { return "disk"; }

    @Override
    public String description() {
        return "[磁盘管理]将文件移入隔离区（可恢复，非物理删除）/ 列出隔离区 / 恢复文件。action=delete 需要 allowWrite=true。paths 传绝对路径数组";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("action", Map.of("type", "string", "description", "delete(移入隔离区) / list(列隔离区) / restore(恢复)"));
        props.put("paths", Map.of("type", "object", "description", "要删除的文件绝对路径数组（action=delete 时必填），如 [\"D:\\\\a.txt\"]"));
        props.put("batchId", Map.of("type", "string", "description", "恢复时指定批次 id（可选，默认恢复全部）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", List.of());
        return m;
    }

    @Override
    @SuppressWarnings("unchecked")
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (fileOperateService == null) return AgentToolResult.fail("文件操作服务不可用");
        String action = AgentToolRegistry.str(args, "action");
        if (action == null || action.isEmpty()) action = "list";
        try {
            switch (action) {
                case "delete": {
                    if (ctx == null || !ctx.isAllowWrite()) {
                        return AgentToolResult.fail("移入隔离区是破坏性操作，当前权限不允许（allowWrite=false）");
                    }
                    Object p = args.get("paths");
                    List<String> paths = new ArrayList<>();
                    if (p instanceof List) {
                        for (Object o : (List<?>) p) if (o != null) paths.add(String.valueOf(o));
                    }
                    if (paths.isEmpty()) return AgentToolResult.fail("paths 不能为空，请提供要删除的绝对路径数组");
                    Map<String, Object> result = fileOperateService.moveToTrash(paths);
                    return AgentToolResult.ok(AgentToolRegistry.json(result));
                }
                case "restore": {
                    String batchId = AgentToolRegistry.str(args, "batchId");
                    Map<String, Object> result = fileOperateService.restore(batchId);
                    return AgentToolResult.ok(AgentToolRegistry.json(result));
                }
                case "list":
                default: {
                    Map<String, Object> result = fileOperateService.listTrash();
                    return AgentToolResult.ok(AgentToolRegistry.json(result));
                }
            }
        } catch (Exception e) {
            return AgentToolResult.fail("磁盘回收站操作失败: " + e.getMessage());
        }
    }
}
