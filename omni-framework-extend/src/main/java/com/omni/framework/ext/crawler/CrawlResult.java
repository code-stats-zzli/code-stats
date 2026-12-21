package com.omni.framework.ext.crawler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次爬取的完整结果：地址清单 + 分类分组统计 + 日志。
 */
public class CrawlResult {

    public String startUrl = "";
    public String finalUrl = "";
    public long startedAt = System.currentTimeMillis();
    public long finishedAt;
    public int crawledPages;
    public int requestCount;
    public int failedCount;
    public boolean stopped;
    public boolean usedBrowser;
    public String error = "";
    public String loginMessage = "";
    /** 实际生效的认证方式：anonymous / cookie / token / both / basic */
    public String authUsed = "anonymous";
    /** 使用的连接器名称 */
    public String connectorName = "";
    /** 凭据摘要（哪些 header / Cookie / token 成功带入） */
    public String credentialHint = "";

    public List<DiscoveredUrl> urls = new ArrayList<>();
    /** kind -> count */
    public Map<String, Integer> counters = new LinkedHashMap<>();
    public List<GroupInfo> groups = new ArrayList<>();
    public List<String> logs = new ArrayList<>();

    public void log(String msg) {
        if (msg == null) return;
        long t = System.currentTimeMillis() - startedAt;
        logs.add("[" + (t / 1000.0) + "s] " + msg);
        if (logs.size() > 400) logs.remove(0);
    }

    public static class GroupInfo {
        public String category = "";
        public String group = "";
        public String kind = "";
        public int total;
        public int apiCount;
        public int pageCount;
        public int paramCount;
        public List<String> samples = new ArrayList<>();
    }
}
