package com.omni.business.assistance.repoarch.model;

/** 组件级依赖边：from 组件依赖 to 组件，weight 为 import 次数。 */
public class DependencyEdge {
    private final String from;
    private final String to;
    private int weight = 1;

    public DependencyEdge(String from, String to) {
        this.from = from;
        this.to = to;
    }

    public String getFrom() { return from; }
    public String getTo() { return to; }
    public int getWeight() { return weight; }
    public void addWeight(int n) { this.weight += n; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DependencyEdge)) return false;
        DependencyEdge e = (DependencyEdge) o;
        return from.equals(e.from) && to.equals(e.to);
    }

    @Override
    public int hashCode() { return 31 * from.hashCode() + to.hashCode(); }
}
