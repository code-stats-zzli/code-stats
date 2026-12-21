package com.omni.framework.ext.crawler;

import java.util.ArrayList;
import java.util.List;

/**
 * 通用爬虫配置项（全部为 public 字段，便于 JSON 直接映射）。
 *
 * <p>既支持「只给一个网页地址」的最简用法，也支持绑定 Web 连接器、
 * 从登录页开始、按深度/页面数/同域/正则筛选等完整用法。</p>
 */
public class CrawlOptions {

    /** 起始地址（必填，可带协议；不带协议自动补 http://） */
    public String startUrl = "";
    /** Web 连接器 ID；配置后可用其登录地址/账号/请求头/token */
    public String connectorId = "";
    /** 是否先登录再爬（从登录页面开始的场景） */
    public boolean loginFirst = false;
    /** 登录地址，留空则取连接器的登录地址 */
    public String loginUrl = "";
    /** 登录账号 / 密码，留空则取连接器配置 */
    public String username = "";
    public String password = "";
    /** 登录请求体格式：json（默认）/ form */
    public String loginType = "json";
    /** 登录响应中 token 字段路径，如 data.token */
    public String tokenField = "token";
    /** 额外请求头（会与连接器请求头合并） */
    public List<Header> headers = new ArrayList<>();

    /** 最大抓取深度（0 = 只抓起始页） */
    public int maxDepth = 2;
    /** 最大抓取页面/资源数（含脚本样式） */
    public int maxPages = 80;
    /** 最大记录接口数 */
    public int maxApis = 500;
    /** 并发抓取线程数（浏览器模式下强制为 1） */
    public int concurrency = 4;
    /** 每次请求间隔（毫秒），避免把目标站点打挂 */
    public long delayMs = 250;

    /** 是否限制同域（跨域链接只记录不抓取） */
    public boolean sameDomain = true;
    /** 只抓取匹配该正则的地址，留空不限制 */
    public String includePattern = "";
    /** 排除匹配该正则的地址 */
    public String excludePattern = "";

    /** 使用无头浏览器渲染（可执行 JS、可捕获 XHR/Fetch 请求） */
    public boolean useBrowser = false;
    /** 浏览器模式下是否捕获网络请求作为接口来源 */
    public boolean captureNetwork = true;
    /** 请求超时（秒） */
    public int timeoutSeconds = 25;
    /** 是否解析 JS 中的接口地址 */
    public boolean parseJs = true;
    /** 是否抓取并解析同域外链脚本（脚本里常含全部接口） */
    public boolean fetchScripts = true;
    /** 结果中是否保留静态资源（图片/字体/样式等） */
    public boolean keepAssets = true;
    /** 任务备注名 */
    public String name = "";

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

    public boolean hasHeader(String name) {
        if (name == null) return false;
        for (Header h : headers) {
            if (h != null && h.enabled && name.equalsIgnoreCase(h.name)) return true;
        }
        return false;
    }

    /** 规整后的起始地址；缺少协议时补 http:// */
    public String resolvedStartUrl() {
        String u = startUrl == null ? "" : startUrl.trim();
        if (u.isEmpty()) return "";
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://" + u;
        return u;
    }
}
