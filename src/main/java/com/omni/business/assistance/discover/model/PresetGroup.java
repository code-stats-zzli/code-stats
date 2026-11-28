package com.omni.business.assistance.discover.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 预置目标分组（目录树的一级节点）。
 *
 * <p>前端按 {@code id/name/icon/desc} 渲染可折叠分组，{@code items} 为叶子节点（可勾选）。</p>
 */
public class PresetGroup {

    /** database / mail / web / remote / middleware / file */
    public String id = "";
    public String name = "";
    public String icon = "";
    public String desc = "";
    public int order;
    public List<PresetTarget> items = new ArrayList<>();

    public PresetGroup() {}

    public PresetGroup(String id, String name, String icon, String desc, int order) {
        this.id = id;
        this.name = name;
        this.icon = icon;
        this.desc = desc;
        this.order = order;
    }
}
