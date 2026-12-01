package com.omni.business.assistance.repoarch.exporter;

import com.omni.business.assistance.repoarch.model.ArchGraph;

import java.util.Map;

/** Graphviz DOT 导出：digraph，节点带 file/score 属性，核心组件红色高亮。 */
public class GraphvizExporter implements GraphExporter {

    @Override public String format() { return "graphviz"; }

    @Override
    public String export(ArchGraph graph) {
        StringBuilder sb = new StringBuilder();
        sb.append("digraph RepoArch {\n");
        sb.append("  rankdir=LR;\n");
        sb.append("  node [shape=box, style=\"rounded,filled\", fillcolor=\"#f5f7fa\", fontname=\"Helvetica\"];\n");
        for (Map<String, Object> c : graph.getComponents()) {
            String name = String.valueOf(c.get("name"));
            int score = intOf(c.get("score"));
            int rank = intOf(c.get("rank"));
            int files = intOf(c.get("files"));
            String label = name + "\\n" + files + " files · score " + score;
            String fill = rank <= 3 ? "#ffe0e0" : "#f5f7fa";
            sb.append("  \"").append(esc(name)).append("\" [label=\"").append(esc(label))
                    .append("\", fillcolor=\"").append(fill).append("\"];\n");
        }
        for (Map<String, Object> e : graph.getEdges()) {
            int w = intOf(e.get("weight"));
            sb.append("  \"").append(esc(String.valueOf(e.get("from")))).append("\" -> \"")
                    .append(esc(String.valueOf(e.get("to")))).append("\" [label=\"")
                    .append(w).append("\"];\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static String esc(String s) { return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\""); }
    private static int intOf(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        try { return Integer.parseInt(String.valueOf(o)); } catch (Exception e) { return 0; }
    }
}
