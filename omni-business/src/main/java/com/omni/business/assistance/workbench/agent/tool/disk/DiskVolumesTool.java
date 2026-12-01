package com.omni.business.assistance.workbench.agent.tool.disk;

import com.omni.business.assistance.diskmanager.model.DiskVolume;
import com.omni.business.assistance.diskmanager.service.DiskInfoService;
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

/** 磁盘列表：列出本机所有磁盘卷及容量使用情况 */
@Component
public class DiskVolumesTool implements AgentTool {

    @Autowired
    private DiskInfoService diskInfoService;

    @Override
    public String name() { return "disk_volumes"; }

    @Override
    public String label() { return "磁盘列表"; }

    @Override
    public String group() { return "disk"; }

    @Override
    public String description() {
        return "[磁盘管理]列出本机所有磁盘卷及容量使用情况（盘符/总量/可用/已用/使用率/类型），用于磁盘空间排查与定位扫描目标";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", Map.of());
        m.put("required", List.of());
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (diskInfoService == null) return AgentToolResult.fail("磁盘信息服务不可用");
        try {
            List<Map<String, Object>> arr = new ArrayList<>();
            for (DiskVolume v : diskInfoService.listVolumes()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", v.getName());
                m.put("displayName", v.getDisplayName());
                m.put("rootType", v.getRootType());
                m.put("totalSpace", v.getTotalSpace());
                m.put("usableSpace", v.getUsableSpace());
                m.put("usedSpace", v.getUsedSpace());
                m.put("usagePercent", v.getUsagePercent());
                m.put("type", v.getType());
                arr.add(m);
            }
            return AgentToolResult.ok(AgentToolRegistry.json(arr));
        } catch (Exception e) {
            return AgentToolResult.fail("读取磁盘失败: " + e.getMessage());
        }
    }
}
