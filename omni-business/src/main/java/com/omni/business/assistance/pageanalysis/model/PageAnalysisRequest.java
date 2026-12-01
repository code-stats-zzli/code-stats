package com.omni.business.assistance.pageanalysis.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 页面分析请求参数。
 *
 * <p>与网站分析不同：只分析当前网页，不向下追踪链接；iframe 只取一层。</p>
 */
public class PageAnalysisRequest {

    public String startUrl = "";
    public String connectorId = "";
    public String name = "";

    /** 是否使用无头浏览器（静态 API 提取与交互模拟均依赖它） */
    public boolean useBrowser = true;
    /** 是否模拟页面交互，触发并捕获隐藏 API */
    public boolean interactions = true;
    /** 是否把一层 iframe 纳入分析 */
    public boolean includeIframes = true;
    /** 是否采集 JS 源码（仅影响结果内容，前端可自行隐藏） */
    public boolean showJs = true;

    public int maxInteractions = 40;
    /** 交互下钻轮数：1 表示只点初始界面，2 表示可继续点列表打开后的详情/弹窗 */
    public int interactionDepth = 2;
    /** iframe 递归层数：0 不分析 iframe，1 只分析一层 */
    public int iframeDepth = 1;
    /** 交互阶段是否放行安全 GET（列表/详情等），仅取消非 GET 与文件类请求 */
    public boolean allowSafeGet = true;
    public int interactionWaitMs = 400;
    public int timeoutSeconds = 25;

    public List<Header> headers = new ArrayList<>();

    public static class Header {
        public String name = "";
        public String value = "";
        public boolean enabled = true;

        public Header() {}

        public Header(String name, String value) {
            this.name = name;
            this.value = value;
        }
    }

    public String resolvedStartUrl() {
        String u = startUrl == null ? "" : startUrl.trim();
        if (u.isEmpty()) return "";
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://" + u;
        return u;
    }
}
