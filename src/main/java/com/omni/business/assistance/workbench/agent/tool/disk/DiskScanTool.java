package com.omni.business.assistance.workbench.agent.tool.disk;

import com.omni.business.assistance.diskmanager.model.ScanReport;
import com.omni.business.assistance.diskmanager.service.DiskScanService;
import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 磁盘扫描分析：只读地统计大文件、疑似垃圾文件、按类型分类汇总 */
@Component
public class DiskScanTool implements AgentTool {

    @Autowired
    private DiskScanService diskScanService;

    @Override
    public String name() { return "disk_scan"; }

    @Override
    public String label() { return "磁盘扫描分析"; }

    @Override
    public String group() { return "disk"; }

    @Override
    public String description() {
        return "[磁盘管理]磁盘目录扫描分析（只读，不修改/删除任何文件）：统计大文件（Top50）、疑似垃圾文件、按类型分类汇总。rootType 如 disk:D:\\，path 为相对子目录；largeThreshold 大文件阈值字节（默认 100MB）";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("rootType", Map.of("type", "string", "description", "磁盘根标识，如 disk:C:\\（先 disk_volumes 拿）"));
        props.put("path", Map.of("type", "string", "description", "相对磁盘根的子目录（可选）"));
        props.put("largeThreshold", Map.of("type", "string", "description", "大文件阈值字节（默认 104857600=100MB）"));
        props.put("timeLimit", Map.of("type", "string", "description", "扫描时间上限（毫秒，默认 12000）"));
        props.put("scanGarbage", Map.of("type", "string", "description", "是否扫描垃圾文件（true/false，默认 true）"));
        props.put("scanLarge", Map.of("type", "string", "description", "是否扫描大文件（true/false，默认 true）"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of());
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (diskScanService == null) return AgentToolResult.fail("磁盘扫描服务不可用");
        try {
            DiskScanService.Options opt = new DiskScanService.Options();
            opt.rootType = AgentToolRegistry.str(args, "rootType");
            if (opt.rootType == null || opt.rootType.trim().isEmpty()) {
                opt.rootType = "disk:" + java.io.File.listRoots()[0].getAbsolutePath();
            }
            opt.path = AgentToolRegistry.str(args, "path");
            String lt = AgentToolRegistry.str(args, "largeThreshold");
            if (lt != null && !lt.trim().isEmpty()) {
                try { opt.largeThreshold = Long.parseLong(lt.trim()); } catch (Exception ignored) {}
            }
            String tl = AgentToolRegistry.str(args, "timeLimit");
            if (tl != null && !tl.trim().isEmpty()) {
                try { opt.timeLimitMs = Long.parseLong(tl.trim()); } catch (Exception ignored) {}
            }
            String sg = AgentToolRegistry.str(args, "scanGarbage");
            if (sg != null) opt.scanGarbage = !"false".equalsIgnoreCase(sg);
            String sl = AgentToolRegistry.str(args, "scanLarge");
            if (sl != null) opt.scanLarge = !"false".equalsIgnoreCase(sl);
            ScanReport report = diskScanService.scan(opt);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("scope", report.getScope());
            out.put("scannedFiles", report.getScannedFiles());
            out.put("scannedDirs", report.getScannedDirs());
            out.put("totalSize", report.getTotalSize());
            out.put("elapsedMs", report.getElapsedMs());
            out.put("truncated", report.isTruncated());
            out.put("largeFiles", report.getLargeFiles().isEmpty()
                    ? "无" : report.getLargeFiles().subList(0, Math.min(20, report.getLargeFiles().size())));
            out.put("garbageFiles", report.getGarbageFiles().isEmpty()
                    ? "无" : report.getGarbageFiles().subList(0, Math.min(20, report.getGarbageFiles().size())));
            out.put("categories", report.getCategories());
            if (!report.getErrors().isEmpty()) out.put("errors", report.getErrors());
            return AgentToolResult.ok(AgentToolRegistry.json(out));
        } catch (Exception e) {
            return AgentToolResult.fail("磁盘扫描失败: " + e.getMessage());
        }
    }
}
