package com.omni.business.assistance.repoarch.exporter;

import com.omni.business.assistance.repoarch.model.ArchGraph;

import java.util.Map;

/** Mermaid 导出：graph LR，节点带评分标签，核心组件（rank 靠前）高亮。 */
public class MermaidExporter implements GraphExporter {

    @Override public String format() { return "mermaid"; }

    @Override
    public String export(ArchGraph graph) {
        StringBuilder sb = new StringBuilder();
        sb.append("graph LR\n");
        sb.append("    %% OmniCode RepoArch · 自动生成\n");
        for (Map<String, Object> c : graph.getComponents()) {
            String id = id(String.valueOf(c.get("name")));
            String name = String.valueOf(c.get("name"));
            int score = intOf(c.get("score"));
            int rank = intOf(c.get("rank"));
            String label = name + "<br/>" + score + "分";
            if (rank <= 3) {
                sb.append("    ").append(id).append("[\"").append(label).append("\"]:::core\n");
            } else {
                sb.append("    ").append(id).append("[\"").append(label).append("\"]\n");
            }
        }
        for (Map<String, Object> e : graph.getEdges()) {
            String from = id(String.valueOf(e.get("from")));
            String to = id(String.valueOf(e.get("to")));
            int w = intOf(e.get("weight"));
            sb.append("    ").append(from).append(" -->|").append(w).append("| ").append(to).append("\n");
        }
        sb.append("    classDef core fill:#ffe8e8,stroke:#d94a4a,stroke-width:2px,color:#7a1f1f;\n");
        return sb.toString();
    }

    private static String id(String name) {
        return "C" + Integer.toHexString(name.hashCode()).replace("-", "0");
    }

    private static int intOf(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        try { return Integer.parseInt(String.valueOf(o)); } catch (Exception e) { return 0; }
    }
}
