package com.omni.business.assistance.discover.model;

/**
 * 预置目标：常见数据库 / 邮箱 / Web 站点 / 系统服务 / 中间件 / 文件服务。
 *
 * <p>每个预置项就是「主机:端口 + 服务类型」的一条注册记录，前端按分类目录树勾选，
 * 后端直接据此生成扫描目标，不需要用户再填 IP 和端口。</p>
 *
 * <p>publicTarget=true 的公网目标只做地址与端口提示，不自动深度爬取，避免对第三方站点造成压力。</p>
 */
public class PresetTarget {

    public String id = "";
    public String name = "";
    /** 分类中文名 */
    public String category = "";
    /** 分类 id：database / mail / web / remote / middleware / file */
    public String categoryId = "";
    public String host = "";
    public int port;
    /** http / https / tls / tcp */
    public String protocol = "tcp";
    /** WEB / DATABASE / MAIL / SSH / FTP / SMB / RDP / MQ / CUSTOM */
    public String serviceType = "CUSTOM";
    /** 服务产品名，用于扫描结果与连接器命名对齐 */
    public String product = "";
    public String note = "";
    /** 公网目标：只探测端口与首页，不做深度爬取 */
    public boolean publicTarget;
    /** 本机目标（127.0.0.1），前端显示「本机」标识 */
    public boolean local;
}
