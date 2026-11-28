package com.omni.business.assistance.discover.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 资产发现请求：目标来源 + 端口策略。
 *
 * <p>mode 取值：</p>
 * <ul>
 *   <li><b>preset</b>：预置目标，{@code presetIds} 支持多选，也可用单个 {@code target} 指定 id；</li>
 *   <li><b>ip</b>：target 为单个 IP 或域名；</li>
 *   <li><b>range</b>：cidr（如 192.168.1.0/24）或 startIp/endIp 指定网段；</li>
 *   <li><b>local</b>：本机扫描，{@code useListening=true} 时直接读取系统监听端口。</li>
 * </ul>
 */
public class DiscoverRequest {

    public String mode = "ip";
    public String target = "";

    /** 预置目标多选：PresetTarget.id 列表 */
    public List<String> presetIds = new ArrayList<>();

    public String cidr = "";
    public String startIp = "";
    public String endIp = "";

    /** full（1-65535）/ top100 / common / custom */
    public String portPolicy = "full";
    public List<Integer> customPorts = new ArrayList<>();

    /** 本机扫描：是否直接采用系统监听端口（默认 true，最快） */
    public boolean useListening = true;

    /** 用户确认「仅扫描我有权限的目标」，未确认为 false 时拒绝扫描 */
    public boolean authorized = false;

    /** 会话备注名，留空自动生成 */
    public String name = "";
}
