package com.omni.business.assistance.pageanalysis.model;

/** 页面可展示资源：当前页 HTML 或一层 iframe / JS 源码。 */
public class PageAsset {

    public String id = "";
    /** HTML / JS */
    public String type = "HTML";
    public String url = "";
    public String frameUrl = "";
    /** HTML title 或 JS 文件名 */
    public String title = "";
    /** 源码文本（前端只展示，不执行） */
    public String content = "";
    public int size;
    public String note = "";

    public PageAsset() {}

    public PageAsset(String type, String url, String frameUrl, String title, String content) {
        this.type = type == null ? "HTML" : type;
        this.url = url == null ? "" : url;
        this.frameUrl = frameUrl == null ? "" : frameUrl;
        this.title = title == null || title.isEmpty() ? (url == null ? this.type : url) : title;
        this.content = content == null ? "" : content;
        this.size = this.content.length();
        this.id = this.type + "|" + this.url;
    }
}
