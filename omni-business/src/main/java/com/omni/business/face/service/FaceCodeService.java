package com.omni.business.face.service;

import com.omni.business.face.model.FaceCodeRequest;
import com.omni.business.face.model.FaceCodeResponse;
import com.omni.framework.ext.codestats.core.FileInfo;
import com.omni.framework.ext.codestats.core.ProgressMonitor;
import com.omni.framework.ext.codestats.core.StatisticsResult;
import com.omni.framework.ext.codestats.filter.CompositeFilter;
import com.omni.framework.ext.codestats.filter.ExcludePathFilter;
import com.omni.framework.ext.codestats.filter.ExtensionFilter;
import com.omni.framework.ext.codestats.filter.GitIgnoreFilter;
import com.omni.framework.ext.codestats.language.Language;
import com.omni.framework.ext.codestats.pipeline.CollectStage;
import com.omni.framework.ext.codestats.pipeline.MergeFilesStage;
import com.omni.framework.ext.codestats.pipeline.ParallelAnalyzeStage;
import com.omni.framework.ext.codestats.sorter.SorterRegistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Face 代码分析服务。
 *
 * <p>完全复用 omni-framework-extend 已有的 codestats pipeline：
 * CollectStage → ParallelAnalyzeStage → 排序 → StatisticsResult。
 * 不重复实现行数/注释/复杂度算法。</p>
 */
public class FaceCodeService {

    /**
     * 返回前端默认配置。优先级：
     * 1. 不读 yaml（Face 是独立入口，避免和 demo 的 config.yaml 耦合）
     * 2. 直接给安全默认值
     */
    public Map<String, Object> defaultConfig() {
        Map<String, Object> m = new LinkedHashMap<>();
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
        return m;
    }

    public FaceCodeResponse analyze(FaceCodeRequest req) {
        String rootDirStr = isBlank(req.getRootDir()) ? "." : req.getRootDir().trim();
        Path rootDir = Paths.get(rootDirStr).toAbsolutePath().normalize();

        // 1. 过滤器链
        CompositeFilter filter = new CompositeFilter();
        List<String> exts = split(req.getExtensions());
        if (!exts.isEmpty()) {
            filter.add(new ExtensionFilter(exts));
        }
        List<String> excludes = split(req.getExcludePaths());
        if (!excludes.isEmpty()) {
            filter.add(new ExcludePathFilter(excludes));
        }
        if (req.isUseGitIgnore()) {
            filter.add(new GitIgnoreFilter(rootDir));
        }

        // 2. 收集文件
        List<Path> files;
        try {
            files = new CollectStage(filter).process(rootDir);
        } catch (Exception e) {
            throw new RuntimeException("扫描目录失败: " + rootDir + " - " + e.getMessage(), e);
        }

        // 3. 额外路径
        List<String> extras = split(req.getExtraPaths());
        if (!extras.isEmpty()) {
            files = mergeExtraFiles(files, extras);
        }

        // 4. 并行分析（复用框架算法）
        int threads = req.getThreadCount() > 0 ? req.getThreadCount() : 4;
        ProgressMonitor monitor = new ProgressMonitor(files.size());
        List<FileInfo> infos;
        try {
            infos = new ParallelAnalyzeStage(threads, req.isExcludeComments(), monitor).process(files);
        } catch (Exception e) {
            throw new RuntimeException("分析失败: " + e.getMessage(), e);
        }

        // 5. 排序 + 聚合
        infos.sort(SorterRegistry.getComparator(req.getSortBy()));
        StatisticsResult result = new StatisticsResult();
        for (FileInfo info : infos) {
            result.addFileInfo(info);
        }

        // 6. 可选合并
        String mergeOutput = null;
        if (req.isMergeEnabled() && !isBlank(req.getMergeOutputFile())) {
            try {
                Path output = Paths.get(req.getMergeOutputFile()).toAbsolutePath().normalize();
                new MergeFilesStage(rootDir, Collections.emptyList(), output).process(files);
                mergeOutput = output.toString();
            } catch (Exception e) {
                // 合并失败不影响统计结果，仅记录
                mergeOutput = null;
            }
        }

        // 7. DTO 转换
        return toResponse(result, mergeOutput);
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
            } catch (Exception ignored) {
                // 单个额外路径失败不影响整体
            }
        }
        if (extraFiles.isEmpty()) {
            return files;
        }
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
        for (Map.Entry<Language, StatisticsResult.LanguageSummary> e : result.getLanguageSummary().entrySet()) {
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
        if (s == null || s.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        for (String t : s.split(",")) {
            String v = t.trim();
            if (!v.isEmpty()) {
                out.add(v);
            }
        }
        return out;
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}