package com.omni.business.assistance.repoarch.exporter;

import java.util.LinkedHashMap;
import java.util.Map;

/** 导出器工厂：集中注册所有格式，按 format 标识取用。 */
public final class ExporterFactory {

    private static final Map<String, GraphExporter> EXPORTERS = new LinkedHashMap<>();
    static {
        register(new JsonExporter());
        register(new MermaidExporter());
        register(new GraphvizExporter());
        register(new HtmlExporter());
    }

    private ExporterFactory() {}

    public static void register(GraphExporter e) { EXPORTERS.put(e.format(), e); }

    public static GraphExporter get(String format) {
        return EXPORTERS.get(format == null ? "" : format.toLowerCase());
    }

    public static Map<String, String> formats() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("json", "JSON 数据");
        m.put("mermaid", "Mermaid 图");
        m.put("graphviz", "Graphviz DOT");
        m.put("html", "自包含 HTML（无服务器）");
        return m;
    }
}
