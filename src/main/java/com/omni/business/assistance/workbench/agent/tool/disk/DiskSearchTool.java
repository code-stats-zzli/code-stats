package com.omni.business.assistance.workbench.agent.tool.disk;

import com.omni.business.assistance.diskmanager.service.FileSearchService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 磁盘文件检索：按文件名/路径关键字跨磁盘递归查找（支持 * ? 通配、扩展名/大小过滤） */
@Component
public class DiskSearchTool implements AgentTool {

    @Autowired
    private FileSearchService fileSearchService;

    @Override
    public String name() { return "disk_search"; }

    @Override
    public String label() { return "磁盘文件检索"; }

    @Override
    public String group() { return "disk"; }

    @Override
    public String description() {
        return "[磁盘管理]按文件名/路径关键字跨磁盘递归查找文件（支持 * ? 通配、扩展名/大小过滤），返回匹配文件列表（路径/大小/修改时间/分类）；rootType 如 disk:D:\\";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("rootType", Map.of("type", "string", "description", "磁盘根标识，如 disk:D:\\（先 disk_volumes 拿；缺省 C:\\）"));
        props.put("keyword", Map.of("type", "string", "description", "文件名/路径关键字，支持 * ? 通配"));
        props.put("ext", Map.of("type", "string", "description", "扩展名过滤（逗号分隔，如 java,xml）"));
        props.put("minSize", Map.of("type", "string", "description", "最小字节"));
        props.put("maxSize", Map.of("type", "string", "description", "最大字节"));
        props.put("limit", Map.of("type", "string", "description", "返回条数上限（默认 500，最大 2000）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("keyword"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (fileSearchService == null) return AgentToolResult.fail("文件检索服务不可用");
        try {
            FileSearchService.Query q = new FileSearchService.Query();
            q.rootType = AgentToolRegistry.str(args, "rootType");
            if (q.rootType == null || q.rootType.trim().isEmpty()) {
                q.rootType = "disk:" + java.io.File.listRoots()[0].getAbsolutePath();
            }
            q.keyword = AgentToolRegistry.str(args, "keyword", "");
            q.ext = AgentToolRegistry.str(args, "ext");
            String minS = AgentToolRegistry.str(args, "minSize");
            if (minS != null && !minS.trim().isEmpty()) {
                try { q.minSize = Long.parseLong(minS.trim()); } catch (Exception ignored) {}
            }
            String maxS = AgentToolRegistry.str(args, "maxSize");
            if (maxS != null && !maxS.trim().isEmpty()) {
                try { q.maxSize = Long.parseLong(maxS.trim()); } catch (Exception ignored) {}
            }
            String lim = AgentToolRegistry.str(args, "limit");
            if (lim != null && !lim.trim().isEmpty()) {
                try { q.resultLimit = Integer.parseInt(lim.trim()); } catch (Exception ignored) {}
            }
            Map<String, Object> result = fileSearchService.search(q);
            return AgentToolResult.ok(AgentToolRegistry.json(result));
        } catch (Exception e) {
            return AgentToolResult.fail("磁盘检索失败: " + e.getMessage());
        }
    }
}
