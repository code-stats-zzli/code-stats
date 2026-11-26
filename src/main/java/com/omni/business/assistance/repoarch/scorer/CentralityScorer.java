package com.omni.business.assistance.repoarch.scorer;

import com.omni.business.assistance.repoarch.model.Component;
import com.omni.business.assistance.repoarch.model.DependencyEdge;

import java.util.*;

/**
 * Score 阶段：按依赖网络的中心性（入度/出度）为组件排名，识别核心组件。
 * 评分 = 入度 * 2 + 出度（入度权重更高：被依赖多的更"核心"），再按文件数微调。
 */
public class CentralityScorer {

    /**
     * 计算每个组件的入度/出度与评分，并按评分降序设置 rank。
     */
    public void score(Map<String, Component> components, Set<DependencyEdge> edges) {
        for (Component c : components.values()) {
            c.setInDegree(0);
            c.setOutDegree(0);
        }
        Set<String> in = new HashSet<>(), out = new HashSet<>();
        for (DependencyEdge e : edges) {
            if (e.getFrom().equals(e.getTo())) continue;   // 自依赖不计入中心性
            out.add(e.getFrom());
            in.add(e.getTo());
        }
        for (String name : out) {
            Component c = components.get(name);
            if (c != null) c.setOutDegree(c.getOutDegree() + 1);
        }
        for (String name : in) {
            Component c = components.get(name);
            if (c != null) c.setInDegree(c.getInDegree() + 1);
        }
        for (Component c : components.values()) {
            int base = c.getInDegree() * 2 + c.getOutDegree();
            int bonus = Math.min(3, c.getFileCount() / 10);   // 体量微调，最多 +3
            c.setScore(base + bonus);
        }
        List<Component> sorted = new ArrayList<>(components.values());
        sorted.sort((a, b) -> {
            int cmp = Integer.compare(b.getScore(), a.getScore());
            if (cmp != 0) return cmp;
            return a.getName().compareTo(b.getName());
        });
        int rank = 1;
        for (Component c : sorted) c.setRank(rank++);
    }
}
