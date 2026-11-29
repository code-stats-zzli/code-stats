package com.omni.business.assistance.pageanalysis.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 页面 API 目录：一个连接器下所有已分析页面及其 API 清单。
 *
 * <p>持久化到 resources/database/connector_page_catalog.json，每个连接器一条记录；
 * 每次页面分析完成后按页面 id 覆盖（相同）或新增（不存在）。</p>
 */
public class PageCatalog {

    /** 连接器 id（主键） */
    public String connectorId = "";
    /** 连接器名称（快照，便于下拉展示） */
    public String connectorName = "";
    public long updatedAt;
    /** 已分析页面 */
    public List<Page> pages = new ArrayList<>();

    /** 目录中的一个已分析页面 */
    public static class Page {
        /** 页面唯一 id（基于规范化 URL 的稳定 hash） */
        public String id = "";
        /** 页面完整地址 */
        public String url = "";
        /** 页面路径（path + query） */
        public String path = "";
        /** 页面名称（分析任务名，缺省为路径） */
        public String name = "";
        /** 来源分析任务 id */
        public String taskId = "";
        /** 来源类型：PAGE（页面分析）/ SITE（网站分析） */
        public String source = "PAGE";
        /** 最近分析时间 */
        public long analyzedAt;
        public int apiCount;
        public int paramCount;
        /** 页面下所有 API，每个 API 有稳定唯一 id */
        public List<PageApi> apis = new ArrayList<>();
        /** 分组（kind|group） */
        public List<String> groups = new ArrayList<>();
    }

    /** 目录树节点（供前端下拉/树形展示） */
    public static class TreeNode {
        public String id = "";
        public String name = "";
        public String type = "page"; // connector / page / group / api
        public String path = "";
        public String method = "";
        public int count;
        public List<TreeNode> children = new ArrayList<>();
    }

    /** 收集页面下所有分组（稳定顺序） */
    public static List<String> collectGroups(List<PageApi> apis) {
        Set<String> set = new LinkedHashSet<>();
        if (apis != null) {
            for (PageApi a : apis) {
                if (a == null) continue;
                String key = (a.kind == null ? "API" : a.kind) + "|" + (a.group == null ? "其他" : a.group);
                set.add(key);
            }
        }
        return new ArrayList<>(set);
    }
}
