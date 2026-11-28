package com.omni.business.assistance.discover.model;

/**
 * 一个开放端口及其服务指纹。
 *
 * <p>端口扫描阶段只填 port/state/latency；服务识别阶段再补 serviceName/product/version/banner/confidence，
 * 前端据此决定下一步是「Web 登录」「SSH 登录」还是「数据库连接」。</p>
 */
public class PortFinding {

    public String host = "";
    public int port;
    public String protocol = "TCP";
    /** OPEN / CLOSED / FILTERED */
    public String state = "OPEN";
    public long latencyMs;

    public String serviceName = "未知";
    public String serviceCategory = "其他";
    /** WEB / SSH / DATABASE / MAIL / FTP / SMB / RDP / MQ / CUSTOM */
    public String serviceType = "CUSTOM";
    public String product = "";
    public String version = "";
    public String banner = "";
    /** 本机扫描时系统给出的监听进程名，如 java / mysqld */
    public String process = "";
    /** 0-100，banner 精确匹配置信度高，仅端口映射偏低 */
    public int confidence;
    /** 连接是否需要账号密码 */
    public boolean needsCredential = true;
    /** Web 服务探测到的登录地址 */
    public String loginUrl = "";
    /** Web 服务探测到的首页地址（含协议与端口） */
    public String homeUrl = "";

    public PortFinding() {}

    public PortFinding(String host, int port, long latencyMs) {
        this.host = host;
        this.port = port;
        this.latencyMs = latencyMs;
    }
}
