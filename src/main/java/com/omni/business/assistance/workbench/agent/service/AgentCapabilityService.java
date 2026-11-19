package com.omni.business.assistance.workbench.agent.service;

import com.omni.business.assistance.api.service.SwagService;
import com.omni.business.assistance.sys.model.SshConnection;
import com.omni.business.assistance.sys.service.SshConnectionService;
import com.omni.framework.swag.SwagHandler;
import com.omni.framework.swag.core.ApiDefinition;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.business.datasource.service.DataSourceConfigService;
import com.omni.common.datasource.model.DataSourceConfig;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.io.File;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Agent 能力服务：把工作台已有的项目 / 系统 / 连接 / API 能力封装成模型可调用的文本工具。
 *
 * <p>全部复用项目已有服务与本地只读 API，不新建并行体系：</p>
 * <ul>
 *   <li>tree    —— 项目目录树（列文件，供模型梳理结构）</li>
 *   <li>search  —— 项目内代码搜索（关键字 / 扩展名过滤）</li>
 *   <li>read    —— 读项目文件（多文件、带行号）</li>
 *   <li>sysinfo —— 服务器系统信息（OS/CPU/内存/磁盘/网络/Java/进程）</li>
 *   <li>conn    —— 数据库连接 / SSH 连接的列举与测试</li>
 *   <li>api     —— 项目 API 功能清单（扫描 @RequestMapping）</li>
 * </ul>
 */
@Service
public class AgentCapabilityService {

    private static final List<String> IGNORED_DIRS = Arrays.asList(
            ".git", ".svn", ".hg", "node_modules", "target", "build", "dist",
            ".idea", ".gradle", "__pycache__", ".mvn", "logs", ".settings");

    private static final List<String> SKIP_EXT = Arrays.asList(
            ".jar", ".class", ".war", ".zip", ".gz", ".png", ".jpg", ".jpeg", ".gif",
            ".ico", ".pdf", ".exe", ".dll", ".so", ".dat", ".bin", ".db", ".sqlite");

    private static final int MAX_TREE_LINES = 400;
    private static final int MAX_SEARCH_HITS = 80;
    private static final int MAX_READ_BYTES = 200 * 1024;
    private static final int MAX_API_LINES = 200;
    private static final long MAX_SCAN_FILE_BYTES = 2 * 1024 * 1024;

    @Autowired private SshConnectionService sshService;
    @Autowired private DataSourceConfigService dataSourceService;
    @Autowired private CommandRunner commandRunner;
    @Autowired private WbStore store;
    @Autowired private SwagService swagService;

    // ==================== 项目目录树 ====================

    /** 列项目目录树。relPath 相对项目根，depth 控制层级（1-6）。 */
    public String tree(String root, String relPath, int depth) {
        int maxDepth = Math.max(1, Math.min(depth <= 0 ? 3 : depth, 6));
        Path base = resolve(root, relPath);
        if (!Files.isDirectory(base)) return "目录不存在：" + base;
        StringBuilder sb = new StringBuilder();
        sb.append(base.toString().replace('\\', '/')).append("\n");
        int[] count = {0};
        treeWalk(base, base, 1, maxDepth, "", count, sb);
        if (count[0] >= MAX_TREE_LINES) sb.append("\n...（目录条目过多，已截断）");
        return sb.toString();
    }

    private void treeWalk(Path base, Path dir, int level, int maxDepth, String prefix,
                          int[] count, StringBuilder sb) {
        if (level > maxDepth || count[0] >= MAX_TREE_LINES) return;
        File[] children = dir.toFile().listFiles();
        if (children == null || children.length == 0) return;
        Arrays.sort(children, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            return a.getName().compareToIgnoreCase(b.getName());
        });
        int shown = 0;
        for (File f : children) {
            if (count[0] >= MAX_TREE_LINES) return;
            if (IGNORED_DIRS.contains(f.getName())) continue;
            if (f.isHidden() && !f.getName().startsWith(".")) continue;
            boolean last = (shown == children.length - 1);
            String branch = prefix + (last ? "└─ " : "├─ ");
            if (f.isDirectory()) {
                sb.append(branch).append(f.getName()).append("/\n");
                count[0]++;
                treeWalk(base, f.toPath(), level + 1, maxDepth,
                        prefix + (last ? "   " : "│  "), count, sb);
            } else {
                sb.append(branch).append(f.getName())
                        .append("  (").append(humanSize(f.length())).append(")\n");
                count[0]++;
            }
            shown++;
        }
    }

    // ==================== 代码搜索 ====================

    /** 在项目内搜索关键字。keyword 必填；ext 逗号分隔（如 java,xml,yml）；relPath 限定子目录。 */
    public String search(String root, String keyword, String relPath, String ext) {
        if (keyword == null || keyword.trim().isEmpty()) return "缺少搜索关键字";
        String kw = keyword.trim().toLowerCase(Locale.ROOT);
        Path base = resolve(root, relPath);
        if (!Files.isDirectory(base)) return "目录不存在：" + base;
        List<String> exts = new ArrayList<>();
        if (ext != null && !ext.trim().isEmpty()) {
            for (String e : ext.split(",")) {
                String t = e.trim().toLowerCase(Locale.ROOT);
                if (!t.isEmpty()) exts.add(t.startsWith(".") ? t : "." + t);
            }
        }
        StringBuilder sb = new StringBuilder();
        int[] hits = {0};
        try {
            Files.walk(base, 8).filter(p -> Files.isRegularFile(p)).forEach(p -> {
                if (hits[0] >= MAX_SEARCH_HITS) return;
                String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                boolean skip = false;
                for (String e : SKIP_EXT) if (name.endsWith(e)) { skip = true; break; }
                if (skip) return;
                for (String part : p.toString().replace('\\', '/').split("/")) {
                    if (IGNORED_DIRS.contains(part)) return;
                }
                if (!exts.isEmpty()) {
                    boolean match = false;
                    for (String e : exts) if (name.endsWith(e)) { match = true; break; }
                    if (!match) return;
                }
                try {
                    if (Files.size(p) > MAX_SCAN_FILE_BYTES) return;
                    List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
                    for (int i = 0; i < lines.size() && hits[0] < MAX_SEARCH_HITS; i++) {
                        if (lines.get(i).toLowerCase(Locale.ROOT).contains(kw)) {
                            String rel = base.relativize(p).toString().replace('\\', '/');
                            String line = lines.get(i).trim();
                            if (line.length() > 180) line = line.substring(0, 180) + "…";
                            sb.append(rel).append(':').append(i + 1).append(": ").append(line).append('\n');
                            hits[0]++;
                        }
                    }
                } catch (Exception ignored) {}
            });
        } catch (Exception e) {
            return "搜索失败：" + e.getMessage();
        }
        if (hits[0] == 0) return "未找到包含「" + keyword + "」的内容";
        sb.append("\n共 ").append(hits[0]).append(" 处匹配");
        if (hits[0] >= MAX_SEARCH_HITS) sb.append("（已截断）");
        return sb.toString();
    }

    // ==================== 多文件读取 ====================

    /** 读取一个或多个项目文件，带行号。paths 为逗号分隔的相对路径。 */
    public String readMany(String root, String paths) {
        if (paths == null || paths.trim().isEmpty()) return "缺少文件路径";
        StringBuilder sb = new StringBuilder();
        int ok = 0;
        for (String raw : paths.split(",")) {
            String p = raw.trim();
            if (p.isEmpty()) continue;
            Path f = resolve(root, p);
            if (!Files.isRegularFile(f)) {
                sb.append("【").append(p).append("】不存在\n\n");
                continue;
            }
            try {
                long size = Files.size(f);
                if (size > MAX_READ_BYTES) {
                    sb.append("【").append(p).append("】文件过大（").append(humanSize(size))
                            .append("），已跳过，可用 search 定位内容\n\n");
                    continue;
                }
                List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
                sb.append("【").append(p).append("】 ").append(lines.size()).append(" 行\n");
                int max = Math.min(lines.size(), 600);
                for (int i = 0; i < max; i++) {
                    sb.append(String.format("%4d| %s%n", i + 1, lines.get(i)));
                }
                if (lines.size() > max) sb.append("...（共 ").append(lines.size()).append(" 行，已截断）\n");
                sb.append('\n');
                ok++;
            } catch (Exception e) {
                sb.append("【").append(p).append("】读取失败：").append(e.getMessage()).append("\n\n");
            }
        }
        return ok == 0 && sb.length() == 0 ? "没有可读取的文件" : sb.toString();
    }

    // ==================== 系统信息 ====================

    /** 系统信息。aspect: overview(默认)/disk/memory/java/network/process。 */
    public String sysInfo(String aspect, String root) {
        String a = (aspect == null || aspect.trim().isEmpty()) ? "overview" : aspect.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        switch (a) {
            case "disk":
                sb.append("【磁盘空间】\n");
                File[] roots = File.listRoots();
                if (roots != null) {
                    for (File f : roots) {
                        sb.append(f.getAbsolutePath())
                                .append("  总 ").append(humanSize(f.getTotalSpace()))
                                .append("  可用 ").append(humanSize(f.getFreeSpace()))
                                .append("  已用 ").append(humanSize(f.getUsableSpace() < f.getTotalSpace()
                                        ? f.getTotalSpace() - f.getFreeSpace() : 0))
                                .append('\n');
                    }
                }
                sb.append("\n【项目目录】\n").append(root == null ? "" : root).append('\n');
                try {
                    Path p = resolve(root, "");
                    sb.append("可用 ").append(humanSize(p.toFile().getUsableSpace())).append('\n');
                } catch (Exception ignored) {}
                return sb.toString();

            case "memory":
                Runtime rt = Runtime.getRuntime();
                sb.append("【JVM 内存】\n")
                        .append("最大堆: ").append(humanSize(rt.maxMemory())).append('\n')
                        .append("当前堆总量: ").append(humanSize(rt.totalMemory())).append('\n')
                        .append("空闲堆: ").append(humanSize(rt.freeMemory())).append('\n')
                        .append("已用堆: ").append(humanSize(rt.totalMemory() - rt.freeMemory())).append('\n');
                return sb.toString();

            case "java":
                sb.append("【Java / 构建环境】\n");
                for (String k : new String[]{"java.version", "java.home", "java.vendor", "os.name",
                        "os.arch", "os.version", "user.dir"}) {
                    sb.append(k).append(": ").append(System.getProperty(k, "")).append('\n');
                }
                sb.append("processors: ").append(rtProcessors()).append('\n');
                return sb.toString();

            case "network":
                sb.append("【网络】\n");
                try {
                    InetAddress local = InetAddress.getLocalHost();
                    sb.append("主机名: ").append(local.getHostName()).append('\n')
                            .append("IP: ").append(local.getHostAddress()).append('\n');
                } catch (Exception e) {
                    sb.append("本机地址获取失败: ").append(e.getMessage()).append('\n');
                }
                String netCmd = commandRunner.isWindows() ? "ipconfig" : "ip addr";
                CommandRunner.Result r = commandRunner.run(netCmd, "", "", 15, null);
                sb.append("\n--- ").append(netCmd).append(" ---\n")
                        .append(head(r.output, 60));
                return sb.toString();

            case "process":
                String procCmd = commandRunner.isWindows()
                        ? "tasklist /FO CSV /NH" : "ps -ef";
                CommandRunner.Result pr = commandRunner.run(procCmd, "", "", 15, null);
                sb.append("【进程 · ").append(procCmd).append("】\n").append(head(pr.output, 60));
                return sb.toString();

            case "env":
                sb.append("【环境变量（部分）】\n");
                for (String k : new String[]{"JAVA_HOME", "MAVEN_HOME", "PATH", "TMP", "TEMP"}) {
                    String v = System.getenv(k);
                    if (v != null && k.equals("PATH") && v.length() > 500) v = v.substring(0, 500) + "…";
                    sb.append(k).append(": ").append(v == null ? "(未设置)" : v).append('\n');
                }
                return sb.toString();

            case "overview":
            default:
                sb.append("【服务器概览】\n")
                        .append("操作系统: ").append(System.getProperty("os.name", ""))
                        .append(" ").append(System.getProperty("os.version", ""))
                        .append(" (").append(System.getProperty("os.arch", "")).append(")\n")
                        .append("Java: ").append(System.getProperty("java.version", ""))
                        .append("  [").append(System.getProperty("java.home", "")).append("]\n")
                        .append("CPU 核心: ").append(rtProcessors()).append('\n')
                        .append("用户: ").append(System.getProperty("user.name", "")).append('\n')
                        .append("工作目录: ").append(System.getProperty("user.dir", "")).append('\n');
                rt = Runtime.getRuntime();
                sb.append("JVM 堆: ").append(humanSize(rt.maxMemory()))
                        .append(" 最大 / ").append(humanSize(rt.totalMemory() - rt.freeMemory()))
                        .append(" 已用\n");
                File[] ds = File.listRoots();
                if (ds != null) {
                    for (File f : ds) {
                        sb.append("磁盘 ").append(f.getAbsolutePath())
                                .append(" 可用 ").append(humanSize(f.getFreeSpace()))
                                .append(" / ").append(humanSize(f.getTotalSpace())).append('\n');
                    }
                }
                return sb.toString();
        }
    }

    // ==================== 连接列举与测试 ====================

    /** 列出全部 SSH / 数据库连接（不含密码）。 */
    public String listConnections() {
        StringBuilder sb = new StringBuilder();
        sb.append("【SSH 连接】\n");
        try {
            List<SshConnection> ssh = sshService.list();
            if (ssh == null || ssh.isEmpty()) {
                sb.append("- 暂无已保存的 SSH 连接\n");
            } else {
                for (SshConnection c : ssh) {
                    sb.append("- id=").append(n(c.getId()))
                            .append("  ").append(n(c.getName()))
                            .append("  ").append(n(c.getUsername())).append("@").append(n(c.getHost()))
                            .append(":").append(c.getPort())
                            .append("  [").append(n(c.getOsType())).append("]\n");
                }
            }
        } catch (Exception e) {
            sb.append("- 读取失败：").append(e.getMessage()).append('\n');
        }
        sb.append("\n【数据库连接】\n");
        try {
            List<DataSourceConfig> dbs = dataSourceService.listAll();
            if (dbs == null || dbs.isEmpty()) {
                sb.append("- 暂无已保存的数据源\n");
            } else {
                for (DataSourceConfig c : dbs) {
                    sb.append("- id=").append(n(c.getId()))
                            .append("  ").append(n(c.getName()))
                            .append("  ").append(n(c.getDbType()))
                            .append("  ").append(n(c.getHost())).append(":").append(c.getPort())
                            .append("/").append(n(c.getDatabaseName())).append('\n');
                }
            }
        } catch (Exception e) {
            sb.append("- 读取失败：").append(e.getMessage()).append('\n');
        }
        return sb.toString();
    }

    /** 测试连接：target = ssh:<id> 或 db:<id>。 */
    public String testConnection(String target) {
        if (target == null || target.trim().isEmpty()) return "缺少连接目标（ssh:<id> 或 db:<id>）";
        String t = target.trim();
        try {
            if (t.startsWith("ssh:")) {
                String id = t.substring(4).trim();
                Map<String, Object> r = sshService.test(id);
                if (r == null) return "SSH 测试无返回：" + id;
                StringBuilder sb = new StringBuilder("SSH 连接 ").append(id).append(":\n");
                for (Map.Entry<String, Object> e : r.entrySet()) {
                    sb.append(e.getKey()).append(": ").append(n(e.getValue())).append('\n');
                }
                return sb.toString();
            }
            if (t.startsWith("db:")) {
                String id = t.substring(3).trim();
                DataSourceConfig cfg = dataSourceService.getById(id);
                if (cfg == null) return "数据源不存在：" + id;
                boolean ok = dataSourceService.testConnection(cfg);
                return "数据库连接 " + id + " (" + n(cfg.getDbType()) + " @ " + n(cfg.getHost())
                        + ":" + cfg.getPort() + "/" + n(cfg.getDatabaseName()) + "): "
                        + (ok ? "成功" : "失败");
            }
            return "无法识别的连接目标：" + t + "（应为 ssh:<id> 或 db:<id>）";
        } catch (Exception e) {
            return "测试失败：" + e.getMessage();
        }
    }

    // ==================== 项目 API 能力清单 ====================

    /**
     * 列出项目 API 的真实模块清单（供模型确定查询范围）。
     * 优先 swag 运行时反射；失败时回退源码扫描按 Controller 分组。
     */
    public String apiModules(String root) {
        try {
            List<SwagHandler.ModuleApiResult> mods = swagService.getModuleApis();
            if (mods != null && !mods.isEmpty()) {
                StringBuilder sb = new StringBuilder("【项目 API 模块清单 · swag 运行时扫描】\n");
                int total = 0;
                for (SwagHandler.ModuleApiResult m : mods) {
                    int cnt = m.getApis() == null ? 0 : m.getApis().size();
                    if (cnt == 0) continue;
                    sb.append("■ ").append(n(m.getModuleName()));
                    if (!n(m.getModuleDescription()).isEmpty()) sb.append(" — ").append(n(m.getModuleDescription()));
                    sb.append("（").append(cnt).append(" 个接口）\n");
                    total += cnt;
                }
                sb.append("\n共 ").append(mods.size()).append(" 个模块，").append(total).append(" 个接口。");
                return sb.toString();
            }
        } catch (Throwable ignore) { /* 回退源码 */ }
        return apiModulesFromSource(root);
    }

    /** 源码扫描兜底：按 Controller 类分组得到模块清单 */
    private String apiModulesFromSource(String root) {
        Path src = resolve(root, "src/main/java");
        if (!Files.isDirectory(src)) src = resolve(root, "");
        if (!Files.isDirectory(src)) return "未找到源码目录：" + src + "，无法确定 API 模块。";
        java.util.Set<String> mods = new java.util.TreeSet<>();
        try {
            Files.walk(src, 10).filter(p -> p.toString().endsWith(".java")).forEach(p -> {
                try {
                    if (Files.size(p) > MAX_SCAN_FILE_BYTES) return;
                    String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                    if (text.contains("@RequestMapping") || text.contains("@GetMapping")
                            || text.contains("@PostMapping") || text.contains("@RestController")) {
                        mods.add(p.getFileName().toString().replace(".java", ""));
                    }
                } catch (Exception ignore) {}
            });
        } catch (Exception e) {
            return "扫描 API 模块失败：" + e.getMessage();
        }
        if (mods.isEmpty()) return "未在源码中发现 API 模块。";
        StringBuilder sb = new StringBuilder("【项目 API 模块清单 · 源码扫描（Controller）】\n");
        for (String m : mods) sb.append("■ ").append(m).append("\n");
        sb.append("\n共 ").append(mods.size()).append(" 个模块。");
        return sb.toString();
    }

    /**
     * 按指定模块列出 API（模型选定范围后调用）。module 支持模块名子串匹配；
     * swag 失败时回退源码扫描按 module 关键字过滤。
     */
    public String apiListByModule(String root, String module) {
        if (module == null || module.trim().isEmpty()) return apiList(root, "");
        String m = module.trim().toLowerCase(Locale.ROOT);
        try {
            List<SwagHandler.ModuleApiResult> mods = swagService.getModuleApis();
            if (mods != null && !mods.isEmpty()) {
                StringBuilder sb = new StringBuilder("【模块「").append(module).append("」API 清单 · swag】\n");
                int cnt = 0;
                for (SwagHandler.ModuleApiResult mod : mods) {
                    String name = n(mod.getModuleName());
                    if (!name.toLowerCase(Locale.ROOT).contains(m)
                            && !n(mod.getModuleDescription()).toLowerCase(Locale.ROOT).contains(m)) continue;
                    sb.append("\n■ 模块：").append(name).append("\n");
                    for (ApiDefinition a : (mod.getApis() == null ? new java.util.ArrayList<ApiDefinition>() : mod.getApis())) {
                        sb.append("  ").append(n(a.getMethod())).append(" ").append(n(a.getPath()))
                                .append("  ->  ").append(n(a.getSummary())).append("\n");
                        cnt++;
                    }
                }
                if (cnt > 0) {
                    sb.append("\n共 ").append(cnt).append(" 个接口");
                    return sb.toString();
                }
            }
        } catch (Throwable ignore) { /* 回退源码 */ }
        return apiListFromSource(root, module);
    }

    /**
     * 项目 API 清单：优先使用 swag 运行时反射扫描的真实清单（含模块/摘要/参数），
     * 失败时回退到源码正则扫描。keyword 用于过滤。
     */
    public String apiList(String root, String keyword) {
        String swag = apiListFromSwag(keyword);
        if (swag != null && !swag.isEmpty()) return swag;
        return apiListFromSource(root, keyword);
    }

    /** 用 swag 模块（运行时反射 Controller）生成真实 API 清单 */
    private String apiListFromSwag(String keyword) {
        try {
            List<SwagHandler.ModuleApiResult> modules = swagService.getModuleApis();
            if (modules == null || modules.isEmpty()) return null;
            String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
            StringBuilder sb = new StringBuilder("【项目 API 接口清单 · swag 运行时扫描】\n");
            int total = 0;
            for (SwagHandler.ModuleApiResult mod : modules) {
                List<ApiDefinition> apis = mod.getApis();
                if (apis == null || apis.isEmpty()) continue;
                StringBuilder block = new StringBuilder();
                block.append("\n■ 模块：").append(n(mod.getModuleName()));
                if (n(mod.getModuleDescription()).isEmpty() == false) {
                    block.append(" — ").append(n(mod.getModuleDescription()));
                }
                block.append("\n");
                int inModule = 0;
                for (ApiDefinition a : apis) {
                    StringBuilder line = new StringBuilder();
                    line.append("  ").append(n(a.getMethod())).append(" ").append(n(a.getPath()))
                            .append("  ->  ").append(n(a.getSummary()));
                    String desc = n(a.getDescription());
                    if (!desc.isEmpty()) line.append("  [").append(desc).append("]");
                    if (a.getParameters() != null && !a.getParameters().isEmpty()) {
                        StringBuilder params = new StringBuilder();
                        for (ApiDefinition.ApiParameter p : a.getParameters()) {
                            if (params.length() > 0) params.append(", ");
                            params.append(n(p.getName())).append(":")
                                    .append(n(p.getIn())).append(p.isRequired() ? "*" : "");
                        }
                        line.append("  参数(").append(params).append(")");
                    }
                    if (a.isRequestBody()) line.append("  [JSON Body]");
                    String text = line.toString();
                    if (!kw.isEmpty() && text.toLowerCase(Locale.ROOT).indexOf(kw) < 0) continue;
                    block.append(text).append("\n");
                    inModule++;
                }
                if (inModule == 0) continue;
                sb.append(block);
                total += inModule;
            }
            if (total == 0) return kw.isEmpty() ? null : "swag 清单中无匹配「" + keyword + "」的接口";
            sb.append("\n共 ").append(total).append(" 个接口");
            return sb.toString();
        } catch (Throwable t) {
            return null; // 回退到源码扫描
        }
    }

    /** 回退方案：正则扫描源码中的 Controller / RequestMapping */
    private String apiListFromSource(String root, String keyword) {
        Path src = resolve(root, "src/main/java");
        if (!Files.isDirectory(src)) src = resolve(root, "");
        if (!Files.isDirectory(src)) return "未找到项目源码目录：" + src;
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder("【项目 API 功能清单 · 源码扫描】\n");
        final int[] count = {0};
        final Path scanRoot = src;
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        try {
            Files.walk(scanRoot, 10).filter(p -> p.toString().endsWith(".java")).forEach(p -> {
                if (count[0] >= MAX_API_LINES) return;
                try {
                    if (Files.size(p) > MAX_SCAN_FILE_BYTES) return;
                    String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                    String cls = p.getFileName().toString().replace(".java", "");
                    java.util.regex.Matcher cm = java.util.regex.Pattern
                            .compile("@RequestMapping\\s*\\(\\s*\"([^\"]+)\"").matcher(text);
                    String base = cm.find() ? cm.group(1) : "";
                    java.util.regex.Pattern pm = java.util.regex.Pattern.compile(
                            "@(RequestMapping|GetMapping|PostMapping|PutMapping|DeleteMapping)\\s*\\(([^)]*)\\)");
                    java.util.regex.Matcher m = pm.matcher(text);
                    String rel = scanRoot.relativize(p).toString().replace('\\', '/');
                    while (m.find() && count[0] < MAX_API_LINES) {
                        String verb = m.group(1).replace("Mapping", "").toUpperCase(Locale.ROOT);
                        if ("REQUEST".equals(verb)) verb = "ANY";
                        String arg = m.group(2);
                        java.util.regex.Matcher vm = java.util.regex.Pattern
                                .compile("value\\s*=\\s*\"([^\"]+)\"|\\(\\s*\"([^\"]+)\"").matcher(arg);
                        String sub = vm.find() ? (vm.group(1) != null ? vm.group(1) : vm.group(2)) : "";
                        String path = joinPath(base, sub);
                        String line = verb + "  " + path + "   ->  " + cls + "  (" + rel + ")";
                        if (!seen.add(line)) continue;
                        if (!kw.isEmpty() && line.toLowerCase(Locale.ROOT).indexOf(kw) < 0) continue;
                        sb.append(line).append('\n');
                        count[0]++;
                    }
                } catch (Exception ignored) {}
            });
        } catch (Exception e) {
            return "扫描 API 失败：" + e.getMessage();
        }
        if (count[0] == 0) return "未发现 API 映射" + (kw.isEmpty() ? "" : "（关键字：" + keyword + "）");
        sb.append("\n共 ").append(count[0]).append(" 个映射");
        if (count[0] >= MAX_API_LINES) sb.append("（已截断）");
        return sb.toString();
    }

    // ==================== 工具方法 ====================

    private Path resolve(String root, String rel) {
        String base = (root == null || root.trim().isEmpty())
                ? System.getProperty("user.dir") : root.trim();
        String p = (rel == null || rel.trim().isEmpty()) ? "" : rel.trim().replace('\\', '/');
        for (String seg : p.split("/")) {
            if ("..".equals(seg)) throw new SecurityException("路径包含非法片段：..");
        }
        Path b = Paths.get(base).toAbsolutePath().normalize();
        return p.isEmpty() ? b : b.resolve(p).normalize();
    }

    private static String joinPath(String base, String sub) {
        if (base == null || base.isEmpty()) return sub;
        if (sub == null || sub.isEmpty()) return base;
        if (base.endsWith("/") && sub.startsWith("/")) return base + sub.substring(1);
        if (!base.endsWith("/") && !sub.startsWith("/")) return base + "/" + sub;
        return base + sub;
    }

    private static int rtProcessors() {
        try { return Runtime.getRuntime().availableProcessors(); } catch (Exception e) { return -1; }
    }

    private static String head(String s, int lines) {
        if (s == null) return "";
        String[] arr = s.split("\\r?\\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(arr.length, lines); i++) sb.append(arr[i]).append('\n');
        if (arr.length > lines) sb.append("...（共 ").append(arr.length).append(" 行，已截断）\n");
        return sb.toString();
    }

    private static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    private static String n(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
