package com.omni.business.assistance.repoarch.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.repoarch.extractor.ExtractorRegistry;
import com.omni.business.assistance.repoarch.exporter.ExporterFactory;
import com.omni.business.assistance.repoarch.exporter.GraphExporter;
import com.omni.business.assistance.repoarch.grouper.ComponentGrouper;
import com.omni.business.assistance.repoarch.model.*;
import com.omni.business.assistance.repoarch.scorer.CentralityScorer;
import com.omni.business.assistance.repoarch.scanner.FileScanner;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.util.JsonUtil;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * RepoArch 编排服务：按 Scan → Extract → Group → Score → Build 流水线组装架构图。
 * 各阶段由独立职责类完成，本类只做协调，不实现具体算法。
 */
@Service
public class RepoArchService {

    /** 从请求体构造扫描配置 */
    public ScanOptions optionsFrom(JsonNode body) {
        ScanOptions o = new ScanOptions();
        if (body == null) return o;
        o.setRootDir(txt(body, "rootDir"));
        if (body.has("maxDepth")) o.setMaxDepth(body.get("maxDepth").asInt());
        if (body.has("maxFiles")) o.setMaxFiles(body.get("maxFiles").asInt());
        if (body.has("groupDepth")) o.setGroupDepth(body.get("groupDepth").asInt());
        if (body.has("excludeDirs") && body.get("excludeDirs").isTextual()) o.setExcludeDirsCsv(body.get("excludeDirs").asText());
        if (body.has("includeExts") && body.get("includeExts").isTextual()) o.setIncludeExtsCsv(body.get("includeExts").asText());
        return o;
    }

    /** 完整扫描流水线：返回统一 ArchGraph */
    public ArchGraph analyze(ScanOptions options) throws Exception {
        Path root = Paths.get(options.getRootDir()).toAbsolutePath().normalize();

        // 1) Scan
        FileScanner scanner = new FileScanner(options);
        List<SourceFile> files = scanner.scan();

        // 2) Extract
        for (SourceFile f : files) {
            String content = FileScanner.readContent(root, f);
            if (content.isEmpty()) continue;
            for (String imp : ExtractorRegistry.extract(f.getLanguage(), content)) f.addImport(imp);
        }

        // 3) Group
        ComponentGrouper grouper = new ComponentGrouper(options);
        Map<String, Component> components = grouper.group(files);

        // 4) 建边（import → 组件）
        Set<DependencyEdge> edgeSet = new LinkedHashSet<>();
        Map<String, DependencyEdge> edgeMap = new LinkedHashMap<>();
        int totalImports = 0;
        for (SourceFile f : files) {
            totalImports += f.getImports().size();
            for (String imp : f.getImports()) {
                String to = grouper.resolve(imp, f);
                if (to == null || to.equals(f.getComponent())) continue;
                DependencyEdge e = new DependencyEdge(f.getComponent(), to);
                DependencyEdge existing = edgeMap.get(e.getFrom() + "->" + e.getTo());
                if (existing != null) existing.addWeight(1);
                else { edgeMap.put(e.getFrom() + "->" + e.getTo(), e); edgeSet.add(e); }
            }
        }

        // 5) Score
        new CentralityScorer().score(components, edgeSet);

        // 6) Build 统一数据结构
        ArchGraph graph = new ArchGraph();
        graph.setRootDir(root.toString());
        graph.setGeneratedAt(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        graph.setFileCount(files.size());
        graph.setTotalImports(totalImports);
        graph.setSkippedFiles(scanner.getSkipped());

        List<Component> sorted = new ArrayList<>(components.values());
        sorted.sort((a, b) -> {
            int cmp = Integer.compare(a.getRank(), b.getRank());
            return cmp != 0 ? cmp : a.getName().compareTo(b.getName());
        });
        for (Component c : sorted) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", c.getName());
            m.put("files", c.getFileCount());
            m.put("imports", c.getImportCount());
            m.put("in", c.getInDegree());
            m.put("out", c.getOutDegree());
            m.put("score", c.getScore());
            m.put("rank", c.getRank());
            m.put("languages", new ArrayList<>(c.getLanguages()));
            graph.getComponents().add(m);
            for (String lang : c.getLanguages()) graph.addLanguage(lang, 1);
        }
        List<DependencyEdge> edges = new ArrayList<>(edgeSet);
        edges.sort((a, b) -> {
            int cmp = Integer.compare(b.getWeight(), a.getWeight());
            return cmp != 0 ? cmp : a.getFrom().compareTo(b.getFrom());
        });
        for (DependencyEdge e : edges) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("from", e.getFrom());
            m.put("to", e.getTo());
            m.put("weight", e.getWeight());
            graph.getEdges().add(m);
        }
        return graph;
    }

    /** 导出指定格式文本 */
    public String export(ArchGraph graph, String format) {
        GraphExporter exporter = ExporterFactory.get(format);
        if (exporter == null) throw new IllegalArgumentException("不支持的导出格式：" + format);
        return exporter.export(graph);
    }

    /** 从 JSON 请求体重建 ArchGraph（export 端点复用已扫描结果，避免重复扫描） */
    public ArchGraph graphFrom(JsonNode body) {
        if (body == null || !body.has("graph")) throw new IllegalArgumentException("缺少 graph 参数");
        JsonNode g = body.get("graph");
        ArchGraph graph = new ArchGraph();
        graph.setRootDir(txt(g, "rootDir"));
        graph.setGeneratedAt(txt(g, "generatedAt"));
        if (g.has("fileCount")) graph.setFileCount(g.get("fileCount").asInt());
        if (g.has("totalImports")) graph.setTotalImports(g.get("totalImports").asInt());
        if (g.has("skippedFiles")) graph.setSkippedFiles(g.get("skippedFiles").asInt());
        if (g.has("components") && g.get("components").isArray()) {
            for (JsonNode c : g.get("components")) {
                graph.getComponents().add(JsonUtil.parseJson(c.toString()));
            }
        }
        if (g.has("edges") && g.get("edges").isArray()) {
            for (JsonNode e : g.get("edges")) graph.getEdges().add(JsonUtil.parseJson(e.toString()));
        }
        return graph;
    }

    /** 默认配置（供前端初始化表单） */
    public Map<String, Object> defaultConfig() {
        ScanOptions o = new ScanOptions();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("rootDir", ".");
        m.put("maxDepth", o.getMaxDepth());
        m.put("maxFiles", o.getMaxFiles());
        m.put("groupDepth", o.getGroupDepth());
        m.put("excludeDirs", String.join(",", o.getExcludeDirs()));
        m.put("extensions", ExtractorRegistry.supportedExtensions());
        m.put("formats", ExporterFactory.formats());
        return m;
    }

    private static String txt(JsonNode n, String key) {
        if (n == null || !n.has(key) || n.get(key).isNull()) return null;
        String v = n.get(key).asText();
        return v == null || v.trim().isEmpty() ? null : v.trim();
    }
}
