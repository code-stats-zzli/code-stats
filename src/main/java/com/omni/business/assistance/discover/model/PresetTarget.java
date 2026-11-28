package com.omni.business.assistance.discover.model;

/**
 * 预置目标：常见网站 / 数据库 / 邮箱等。
 *
 * <p>publicTarget=true 的公网目标只做地址与端口提示，不自动深度爬取，避免对第三方站点造成压力。</p>
 */
public class PresetTarget {

    public String id = "";
    public String name = "";
    /** 网站 / 代码托管 / 数据库 / 邮箱 / 缓存 / 中间件 */
    public String category = "";
    public String host = "";
    public int port;
    /** http / https / tcp */
    public String protocol = "https";
    /** WEB / DATABASE / MAIL / SSH / CUSTOM */
    public String serviceType = "WEB";
    public String note = "";
    public boolean publicTarget;
}
