package com.omni.business.assistance.pageanalysis.model;

import java.util.ArrayList;
import java.util.List;

/** 页面分析的内部结果容器。 */
public class PageAnalysisResult {

    public String startUrl = "";
    public String finalUrl = "";
    public String error = "";
    public boolean usedBrowser;
    public boolean stopped;
    public int interactionCount;
    public int canceledRequests;
    public int frameCount;
    public long startedAt = System.currentTimeMillis();
    public long finishedAt;

    public List<PageApi> items = new ArrayList<>();
    public List<PageAsset> assets = new ArrayList<>();
    public List<String> logs = new ArrayList<>();

    public void log(String msg) {
        if (msg == null || msg.trim().isEmpty()) return;
        logs.add(msg);
        if (logs.size() > 300) logs.remove(0);
    }
}
