package com.omni.business.assistance.discover.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 资产发现请求：目标来源 + 端口策略。
 *
 * <p>mode 三种取值：</p>
 * <ul>
 *   <li><b>preset</b>：target 为 {@link PresetTarget#id}，使用预置地址/端口；</li>
 *   <li><b>ip</b>：target 为单个 IP 或域名；</li>
 *   <li><b>range</b>：cidr（如 192.168.1.0/24）或 startIp/endIp 指定网段。</li>
 * </ul>
 */
public class DiscoverRequest {

    public String mode = "ip";
    public String target = "";
    public String cidr = "";
    public String startIp = "";
    public String endIp = "";

    /** full（1-65535）/ top100 / common / custom */
    public String portPolicy = "full";
    public List<Integer> customPorts = new ArrayList<>();

    /** 用户确认「仅扫描我有权限的目标」，未确认为 false 时拒绝扫描 */
    public boolean authorized = false;

    /** 会话备注名，留空自动生成 */
    public String name = "";
}
