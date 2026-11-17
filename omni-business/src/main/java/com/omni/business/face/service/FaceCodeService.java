package com.omni.business.face.service;

import com.omni.business.face.model.DirectoryNode;
import com.omni.business.face.model.FaceCodeRequest;
import com.omni.business.face.model.FaceCodeResponse;
import com.omni.business.face.model.ImportModels;
import com.omni.framework.extend.codestats.config.Config;
import com.omni.framework.extend.codestats.config.ConfigLoader;
import com.omni.framework.extend.codestats.core.FileInfo;
import com.omni.framework.extend.codestats.core.ProgressMonitor;
import com.omni.framework.extend.codestats.core.StatisticsResult;
import com.omni.framework.extend.codestats.filter.CompositeFilter;
import com.omni.framework.extend.codestats.filter.ExcludePathFilter;
import com.omni.framework.extend.codestats.filter.ExtensionFilter;
import com.omni.framework.extend.codestats.filter.GitIgnoreFilter;
import com.omni.framework.extend.codestats.pipeline.CollectStage;
import com.omni.framework.extend.codestats.pipeline.MergeFilesStage;
import com.omni.framework.extend.codestats.pipeline.ParallelAnalyzeStage;
import com.omni.framework.extend.codestats.sorter.SorterRegistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class FaceCodeService {
    private static final Set<String> IGNORE_MODULE_DIRS = new HashSet<>(Arrays.asList(
            "target", "node_modules", "build", "dist", "out", "bin", "logs", ".git", ".idea", ".vscode"
    ));

    public Map<String, Object> defaultConfig() {
        Map<String, Object> m = new LinkedHashMap<>();
        try {
            Config cfg = ConfigLoader.load(new String[0]);
            m.put("rootDir", cfg.getRootDir() != null ? cfg.getRootDir().toString() : ".");
            m.put("extensions", String.join(",", cfg.getExtensions()));
            m.put("excludePaths", String.join(",", cfg.getExcludePaths()));
            m.put("extraPaths", String.join(",", cfg.getExtraPaths()));
            m.put("excludeComments", cfg.isExcludeComments());
            m.put("threadCount", cfg.getThreadCount());
            m.put("sortBy", cfg.getSortBy());
            m.put("mergeEnabled", cfg.getDefaultOutputPath() != null);
            m.put("mergeOutputFile",
                    cfg.getDefaultOutputPath() != null ? cfg.getDefaultOutputPath().toString() : "");
            m.put("useGitIgnore", cfg.isUseGitIgnore());
            m.put("granularity", "method");
        } catch (Throwable t) {
            m.put("rootDir", ".");
            m.put("extensions", "java");
            m.put("excludePaths", "target,node_modules,.git");
            m.put("extraPaths", "");
            m.put("excludeComments", true);
            m.put("threadCount", 4);
            m.put("sortBy", "lines");
            m.put("mergeEnabled", false);
            m.put("mergeOutputFile", "");
            m.put("useGitIgnore", false);
            m.put("granularity", "method");
        }
        return m;
    }

    public List<Map<String, Object>> scanModules(String rootDirStr) {
        List<Map<String, Object>> result = new ArrayList<>();
        try {
            Path rootDir = Paths.get(isBlank(rootDirStr) ? "." : rootDirStr.trim())
                    .toAbsolutePath().normalize();
            if (!Files.isDirectory(rootDir)) return result;
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(rootDir)) {
                for (Path child : stream) {
                    if (!Files.isDirectory(child)) continue;
                    String name = child.getFileName().toString();
                    if (name.startsWith(".") || IGNORE_MODULE_DIRS.contains(name)) continue;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", name);
                    m.put("path", child.toString());
                    m.put("relativePath", rootDir.relativize(child).toString().replace('\\', '/'));
                    m.put("selected", name.startsWith("omni-"));
                    result.add(m);
                }
            }
            result.sort(Comparator.comparing(a -> ((String) a.get("name")).toLowerCase()));
        } catch (Throwable ignored) {
        }
        return result;
    }

    public DirectoryNode browseDirectory(String pathStr) {
        Config cfg = ConfigLoader.load(new String[0]);
        Path root = cfg.getRootDir() != null
                ? cfg.getRootDir().toAbsolutePath().normalize()
                : Paths.get(".").toAbsolutePath().normalize();
        Path target;
        if (pathStr == null || pathStr.trim().isEmpty()) {
            target = root;
        } else {
            Path p = Paths.get(pathStr.trim());
            target = (p.isAbsolute() ? p : root.resolve(p)).normalize();
        }
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("路径越界: " + target);
        }
        if (!Files.exists(target)) {
            throw new IllegalArgumentException("路径不存在: " + target);
        }
        DirectoryNode node = new DirectoryNode();
        String rel = root.relativize(target).toString().replace('\\', '/');
        node.setRelativePath(rel);
        node.setPath(target.toString());
        node.setName(target.getFileName() == null ? target.toString() : target.getFileName().toString());
        node.setDirectory(Files.isDirectory(target));
        if (!Files.isDirectory(target)) {
            try {
                node.setSize(Files.size(target));
                node.setModified(Files.getLastModifiedTime(target).toMillis());
            } catch (Exception ignored) {}
            return node;
        }
        List<DirectoryNode> children = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(target)) {
            for (Path child : stream) {
                DirectoryNode cn = new DirectoryNode();
                cn.setName(child.getFileName().toString());
                cn.setPath(child.toString());
                cn.setRelativePath(root.relativize(child).toString().replace('\\', '/'));
                cn.setDirectory(Files.isDirectory(child));
                if (cn.isDirectory()) {
                    try (DirectoryStream<Path> sub = Files.newDirectoryStream(child)) {
                        cn.setHasChildren(sub.iterator().hasNext());
                    } catch (Exception ignored) {}
                } else {
                    try {
                        cn.setSize(Files.size(child));
                        cn.setModified(Files.getLastModifiedTime(child).toMillis());
                    } catch (Exception ignored) {}
                }
                children.add(cn);
            }
        } catch (Exception e) {
            throw new RuntimeException("读取目录失败: " + target + " - " + e.getMessage(), e);
        }
        children.sort(Comparator
                .comparing(DirectoryNode::isDirectory).reversed()
                .thenComparing(c -> c.getName().toLowerCase()));
        node.setChildren(children);
        node.setHasChildren(!children.isEmpty());
        return node;
    }

    /**
     * 根据extraFullCodePaths收集文件，做canonicalPath路径越界校验
     * @param rootDir 项目根目录
     * @param pathList 前端传入的文件/目录路径
     * @param filter 文件过滤器（复用原有CompositeFilter）
     * @return 合法文件Path列表
     * @throws IOException IO、路径校验异常
     */
    private List<Path> collectExtraFiles(Path rootDir, List<String> pathList, CompositeFilter filter) throws IOException {
        List<Path> result = new ArrayList<>();
        Path rootAbs = rootDir.toAbsolutePath().normalize();
        for (String rawPathStr : pathList) {
            if (isBlank(rawPathStr)) continue;
            Path inputPath = Paths.get(rawPathStr).toAbsolutePath().normalize();
            Path canonicalInput = inputPath.toRealPath();
            Path canonicalRoot = rootAbs.toRealPath();
            if (!canonicalInput.startsWith(canonicalRoot)) {
                continue;
            }
            if (Files.isRegularFile(inputPath)) {
                result.add(inputPath);
            } else if (Files.isDirectory(inputPath)) {
                List<Path> dirFiles = new CollectStage(filter).process(inputPath);
                result.addAll(dirFiles);
            }
        }
        return new ArrayList<>(new LinkedHashSet<>(result));
    }

    /**
     * 生成纯原始行级merge可导入文本，不执行任何骨架过滤；使用临时文件防止OOM
     * @param rootDir 根目录
     * @param fileList 文件集合
     * @return merge格式字符串；无内容返回null
     * @throws IOException IO异常
     */
    private String generateRawLineMerge(Path rootDir, List<Path> fileList) throws IOException {
        if (fileList == null || fileList.isEmpty()) return null;
        Path tmp = Files.createTempFile("face‑extra‑raw‑", ".txt");
        try {
            new MergeFilesStage(rootDir, Collections.emptyList(), tmp).process(fileList);
            String content = new String(Files.readAllBytes(tmp), StandardCharsets.UTF_8);
            if (content.isBlank()) return null;
            return content;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public FaceCodeResponse analyze(FaceCodeRequest req) {
        String rootDirStr = isBlank(req.getRootDir()) ? "." : req.getRootDir().trim();
        Path rootDir = Paths.get(rootDirStr).toAbsolutePath().normalize();
        CompositeFilter filter = new CompositeFilter();
        List<String> exts = split(req.getExtensions());
        if (!exts.isEmpty()) filter.add(new ExtensionFilter(exts));
        List<String> excludes = split(req.getExcludePaths());
        if (!excludes.isEmpty()) filter.add(new ExcludePathFilter(excludes));
        if (req.isUseGitIgnore()) filter.add(new GitIgnoreFilter(rootDir));
        List<Path> files;
        try {
            List<String> modules = split(req.getModules());
            if (!modules.isEmpty()) {
                Set<Path> merged = new LinkedHashSet<>();
                for (String m : modules) {
                    Path modPath;
                    try {
                        Path p = Paths.get(m.trim());
                        modPath = p.isAbsolute() ? p.normalize() : rootDir.resolve(p).normalize();
                    } catch (Exception ignored) {
                        continue;
                    }
                    if (Files.isDirectory(modPath)) {
                        merged.addAll(new CollectStage(filter).process(modPath));
                    }
                }
                files = new ArrayList<>(merged);
            } else {
                files = new CollectStage(filter).process(rootDir);
            }
        } catch (Exception e) {
            throw new RuntimeException("扫描目录失败: " + rootDir + " - " + e.getMessage(), e);
        }
        List<String> extras = split(req.getExtraPaths());
        if (!extras.isEmpty()) files = mergeExtraFiles(files, extras);
        int threads = req.getThreadCount() > 0 ? req.getThreadCount() : 4;
        ProgressMonitor monitor = new ProgressMonitor(files.size());
        List<FileInfo> infos;
        try {
            infos = new ParallelAnalyzeStage(threads, req.isExcludeComments(), monitor).process(files);
        } catch (Exception e) {
            throw new RuntimeException("分析失败: " + e.getMessage(), e);
        }
        infos.sort(SorterRegistry.getComparator(req.getSortBy()));
        StatisticsResult result = new StatisticsResult();
        for (FileInfo info : infos) result.addFileInfo(info);
        String mergeOutput = null;
        String mergeToken = null;
        String mergeFileName = null;
        String mergeGranularity = null;

        if (req.isMergeEnabled() && !isBlank(req.getMergeOutputFile())) {
            String granularity = req.getGranularity();
            if (granularity == null || granularity.trim().isEmpty()) granularity = "method";
            granularity = granularity.trim().toLowerCase();
            if (!"line".equals(granularity)
                    && !"method".equals(granularity)
                    && !"class".equals(granularity)) {
                granularity = "method";
            }
            Path tmp = null;
            try {
                Path output = Paths.get(req.getMergeOutputFile()).toAbsolutePath().normalize();
                if (output.getParent() != null) {
                    Files.createDirectories(output.getParent());
                }
                if ("line".equals(granularity)) {
                    tmp = Files.createTempFile("face‑merge‑line‑", ".txt");
                    new MergeFilesStage(rootDir, Collections.emptyList(), tmp).process(files);
                    String rawLineContent = new String(Files.readAllBytes(tmp), StandardCharsets.UTF_8);
                    com.omni.business.face.config.SkillsConfig skillsCfg = com.omni.business.face.util.SkillsLoader.loadSkillsConfig();
                    String skillsPrefix = com.omni.business.face.util.SkillsLoader.buildPrependContent(skillsCfg);
                    if (!skillsPrefix.isEmpty()) {
                        rawLineContent = skillsPrefix + rawLineContent;
                    }
                    String finalContent = rawLineContent;
                    List<String> extraPaths = req.getExtraFullCodePaths();
                    if(extraPaths != null && !extraPaths.isEmpty()){
                        List<Path> extraFileList = collectExtraFiles(rootDir, extraPaths, filter);
                        String extraRaw = generateRawLineMerge(rootDir, extraFileList);
                        if(extraRaw != null && !extraRaw.isBlank()){
                            finalContent += "\n// ===================== EXTRA FULL LINE CODE START =====================\n";
                            finalContent += extraRaw;
                            finalContent += "\n// ===================== EXTRA FULL LINE CODE END =====================\n";
                        }
                    }
                    Files.write(output, finalContent.getBytes(StandardCharsets.UTF_8));
                } else {
                    tmp = Files.createTempFile("face‑merge‑", ".txt");
                    new MergeFilesStage(rootDir, Collections.emptyList(), tmp).process(files);
                    String raw = new String(Files.readAllBytes(tmp), StandardCharsets.UTF_8);
                    String filtered = SourceMerger.filter(raw, granularity,
                            req.getRemoveJavaImports(),
                            req.getRemovePojoGetterSetter(),
                            req.getStripJsTemplateStyle()
                    );
                    com.omni.business.face.config.SkillsConfig skillsCfg = com.omni.business.face.util.SkillsLoader.loadSkillsConfig();
                    String skillsPrefix = com.omni.business.face.util.SkillsLoader.buildPrependContent(skillsCfg);
                    if (!skillsPrefix.isEmpty()) {
                        filtered = skillsPrefix + filtered;
                    }
                    String finalContent = filtered;
                    List<String> extraPaths = req.getExtraFullCodePaths();
                    if(extraPaths != null && !extraPaths.isEmpty()){
                        List<Path> extraFileList = collectExtraFiles(rootDir, extraPaths, filter);
                        String extraRaw = generateRawLineMerge(rootDir, extraFileList);
                        if(extraRaw != null && !extraRaw.isBlank()){
                            finalContent += "\n// ===================== EXTRA FULL LINE CODE START =====================\n";
                            finalContent += extraRaw;
                            finalContent += "\n// ===================== EXTRA FULL LINE CODE END =====================\n";
                        }
                    }
                    Files.write(output, finalContent.getBytes(StandardCharsets.UTF_8));
                }
                mergeOutput = output.toString();
                mergeToken = MergeOutputRegistry.register(output);
                mergeFileName = output.getFileName().toString();
                mergeGranularity = granularity;
            } catch (Exception ignored) {
                mergeOutput = null;
                mergeToken = null;
                mergeFileName = null;
                mergeGranularity = null;
            } finally {
                if (tmp != null) {
                    try { Files.deleteIfExists(tmp); } catch (Exception ignored) {}
                }
            }
        }

        FaceCodeResponse resp = toResponse(result, mergeOutput);
        resp.setMergeToken(mergeToken);
        resp.setMergeFileName(mergeFileName);
        resp.setMergeGranularity(mergeGranularity);
        return resp;
    }

    public ImportModels.ParseResponse parseMergeText(String content) {
        ImportModels.ParseResponse resp = new ImportModels.ParseResponse();
        if (content == null || content.trim().isEmpty()) {
            resp.setError("内容为空");
            return resp;
        }
        String[] lines = content.split("\r?\n", -1);
        String currentPath = null;
        StringBuilder currentContent = new StringBuilder();
        long totalSize = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (com.omni.framework.extend.codestats.format.MergeFileFormat.isHeader(line)) {
                if (currentPath != null) {
                    long size = currentContent.toString().getBytes(StandardCharsets.UTF_8).length;
                    resp.getFiles().add(new ImportModels.FileNode(currentPath, size));
                    totalSize += size;
                }
                currentPath = com.omni.framework.extend.codestats.format.MergeFileFormat.parseHeaderPath(line);
                currentContent = new StringBuilder();
            } else if (currentPath != null) {
                currentContent.append(line);
                if (i < lines.length - 1) currentContent.append("\n");
            }
        }
        if (currentPath != null) {
            long size = currentContent.toString().getBytes(StandardCharsets.UTF_8).length;
            resp.getFiles().add(new ImportModels.FileNode(currentPath, size));
            totalSize += size;
        }
        resp.setTotal(resp.getFiles().size());
        resp.setTotalSize(totalSize);
        return resp;
    }

    public ImportModels.ImportResponse executeImport(ImportModels.ImportRequest req) {
        ImportModels.ImportResponse resp = new ImportModels.ImportResponse();
        if (req.getTargetRoot() == null || req.getTargetRoot().trim().isEmpty()) {
            return resp;
        }
        if (req.getContent() == null) {
            return resp;
        }
        Set<String> selectedPaths = new HashSet<>();
        if (req.getSelectedPaths() != null) {
            for (String p : req.getSelectedPaths()) {
                if (p != null && !p.trim().isEmpty()) {
                    selectedPaths.add(p.trim().replace('\\', '/'));
                }
            }
        }
        boolean selectAll = selectedPaths.isEmpty();
        Path targetRoot = Paths.get(req.getTargetRoot()).toAbsolutePath().normalize();
        String[] lines = req.getContent().split("\r?\n", -1);
        String currentPath = null;
        StringBuilder currentContent = new StringBuilder();
        int total = 0;
        int skipped = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (com.omni.framework.extend.codestats.format.MergeFileFormat.isHeader(line)) {
                if (currentPath != null) {
                    if (selectAll || selectedPaths.contains(currentPath)) {
                        total++;
                        writeFile(targetRoot, currentPath, currentContent.toString(),
                                req.getConflictStrategy(), resp);
                    } else {
                        skipped++;
                    }
                }
                currentPath = com.omni.framework.extend.codestats.format.MergeFileFormat.parseHeaderPath(line);
                currentContent = new StringBuilder();
            } else if (currentPath != null) {
                currentContent.append(line);
                if (i < lines.length - 1) currentContent.append("\n");
            }
        }
        if (currentPath != null) {
            if (selectAll || selectedPaths.contains(currentPath)) {
                total++;
                writeFile(targetRoot, currentPath, currentContent.toString(),
                        req.getConflictStrategy(), resp);
            } else {
                skipped++;
            }
        }
        resp.setTotal(total);
        resp.setSkipped(skipped);
        return resp;
    }

    private void writeFile(Path root, String relPath, String content,
                           String strategy, ImportModels.ImportResponse resp) {
        if (relPath == null || relPath.trim().isEmpty()) {
            resp.getLogs().add(new ImportModels.ImportLog("", "FAILED", "路径为空"));
            resp.setFailed(resp.getFailed() + 1);
            return;
        }
        try {
            Path file = root.resolve(relPath).normalize();
            if (!file.startsWith(root)) {
                resp.getLogs().add(new ImportModels.ImportLog(relPath, "FAILED", "路径越界"));
                resp.setFailed(resp.getFailed() + 1);
                return;
            }
            if (Files.exists(file) && "skip".equals(strategy)) {
                resp.getLogs().add(new ImportModels.ImportLog(relPath, "SKIPPED", "文件已存在，跳过"));
                return;
            }
            Path parent = file.getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            Files.write(file, content.getBytes(StandardCharsets.UTF_8));
            resp.getLogs().add(new ImportModels.ImportLog(relPath, "SUCCESS", "已覆盖/写入"));
            resp.setSuccess(resp.getSuccess() + 1);
        } catch (Exception e) {
            resp.getLogs().add(new ImportModels.ImportLog(relPath, "FAILED", e.getMessage()));
            resp.setFailed(resp.getFailed() + 1);
        }
    }

    private List<Path> mergeExtraFiles(List<Path> files, List<String> extras) {
        List<Path> extraFiles = new ArrayList<>();
        for (String s : extras) {
            try {
                Path p = Paths.get(s).toAbsolutePath().normalize();
                if (Files.isDirectory(p)) {
                    try (java.util.stream.Stream<Path> stream = Files.walk(p)) {
                        stream.filter(Files::isRegularFile).forEach(extraFiles::add);
                    }
                } else if (Files.isRegularFile(p)) {
                    extraFiles.add(p);
                }
            } catch (Exception ignored) {}
        }
        if (extraFiles.isEmpty()) return files;
        Set<Path> merged = new LinkedHashSet<>(files);
        merged.addAll(extraFiles);
        return new ArrayList<>(merged);
    }

    private FaceCodeResponse toResponse(StatisticsResult result, String mergeOutput) {
        FaceCodeResponse resp = new FaceCodeResponse();
        List<FaceCodeResponse.FileItem> fileItems = new ArrayList<>();
        for (FileInfo f : result.getFileInfos()) {
            FaceCodeResponse.FileItem item = new FaceCodeResponse.FileItem();
            item.setPath(f.getPath().toString());
            item.setLines(f.getLines());
            item.setCodeLines(f.getCodeLines());
            item.setCommentLines(f.getCommentLines());
            item.setBlankLines(f.getBlankLines());
            item.setLanguage(f.getLanguage().name());
            item.setComplexity(f.getComplexity());
            fileItems.add(item);
        }
        resp.setFiles(fileItems);
        FaceCodeResponse.Summary summary = new FaceCodeResponse.Summary();
        summary.setTotalFiles(result.getFileInfos().size());
        summary.setTotalLines(result.getTotalLines());
        summary.setTotalCodeLines(result.getTotalCodeLines());
        summary.setTotalCommentLines(result.getTotalCommentLines());
        summary.setTotalBlankLines(result.getTotalBlankLines());
        resp.setSummary(summary);
        Map<String, FaceCodeResponse.LanguageSummary> langs = new LinkedHashMap<>();
        for (Map.Entry<com.omni.framework.extend.codestats.language.Language, StatisticsResult.LanguageSummary> e : result.getLanguageSummary().entrySet()) {
            StatisticsResult.LanguageSummary src = e.getValue();
            FaceCodeResponse.LanguageSummary dst = new FaceCodeResponse.LanguageSummary();
            dst.setFiles(src.getFiles());
            dst.setLines(src.getLines());
            dst.setCode(src.getCode());
            dst.setComments(src.getComments());
            dst.setBlanks(src.getBlanks());
            langs.put(e.getKey().name(), dst);
        }
        resp.setLanguages(langs);
        resp.setMergeOutput(mergeOutput);
        return resp;
    }

    private List<String> split(String s) {
        if (s == null || s.trim().isEmpty()) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        for (String t : s.split(",")) {
            String v = t.trim();
            if (!v.isEmpty()) out.add(v);
        }
        return out;
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}