package com.omni.framework.ext.crawler;

import java.util.ArrayList;
import java.util.List;

/**
 * 爬取到的一条地址（页面 / 接口 / 表单 / 脚本 / 静态资源 / WebSocket）。
 */
public class DiscoveredUrl {

    public String url = "";
    /** 协议 + 域名 + 端口 */
    public String origin = "";
    /** 不含 query 的路径 */
    public String path = "";
    public String method = "GET";
    /** PAGE / API / FORM / SCRIPT / STYLE / ASSET / FILE / WS / EXTERNAL / OTHER */
    public String kind = "PAGE";
    /** 展示分类（中文） */
    public String category = "页面";
    /** 细分组（如「接口 · 3d」「页面 · article」） */
    public String group = "其他";
    /** 来源：SEED / LINK / SCRIPT / NETWORK / FORM / REDIRECT */
    public String source = "LINK";
    /** 发现该地址的页面 */
    public String referer = "";
    public int status;
    public String contentType = "";
    public int depth;
    public String title = "";
    public String note = "";
    public long firstSeenAt = System.currentTimeMillis();
    public List<UrlParam> params = new ArrayList<>();

    public String signature() {
        return method + " " + url;
    }
}
