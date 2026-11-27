package com.omni.business.assistance.webpreview.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 网页预览代理配置。
 *
 * <p>三种能力：
 * <ol>
 *   <li><b>伪造来源 IP</b>：把配置里的 fakeIp 注入 X-Forwarded-For / X-Real-IP / Forwarded 等请求头，
 *       让读取这些头的目标应用以为是指定 IP（浏览器无法直接改这些头，必须由服务端代理注入）。</li>
 *   <li><b>替换目标 IP</b>：把页面 / 请求 URL 中命中的 host:port 替换成可访问的地址，Host 头保持原值。</li>
 *   <li><b>嵌套访问改写</b>：代理返回的 HTML / CSS 里资源 URL 改写成走网关，iframe 内所有请求都经代理。</li>
 * </ol>
 *
 * <p>边界：TCP 层真实源 IP 由操作系统内核决定，应用层无法修改；这里伪造的是 HTTP 请求头中的客户端 IP 标识。</p>
 */
public class PreviewProfile {

    public String id = "";
    public String name = "默认预览";

    /** 入口地址 */
    public String url = "";

    /** 伪造来源 IP（注入请求头） */
    public String fakeIp = "";

    /** 是否启用伪造 IP 头 */
    public boolean spoofEnabled = false;

    /** 要注入的头名，多个逗号分隔：X-Forwarded-For,X-Real-IP,Forwarded,X-Client-IP,CF-Connecting-IP */
    public String spoofHeaders = "X-Forwarded-For,X-Real-IP";

    /** Forwarded 头格式用的 IP（默认同 fakeIp） */
    public String forwardedFor = "";

    /** 目标地址替换规则列表 */
    public List<IpReplaceRule> replaceRules = new ArrayList<>();

    /** 自定义请求头 */
    public Map<String, String> headers = new LinkedHashMap<>();

    /** 是否改写 HTML / CSS 资源 URL 走代理 */
    public boolean rewrite = true;

    /** 是否透传浏览器 Cookie 到目标、回传目标 Set-Cookie */
    public boolean passCookie = true;

    /** 超时（秒） */
    public int timeoutSeconds = 20;

    /** 响应体上限（MB） */
    public int maxBodyMb = 20;

    public long createdAt = 0;
    public long updatedAt = 0;

    public static class IpReplaceRule {
        /** 原地址：IP 或 host[:port]，支持含协议的完整前缀 */
        public String from = "";
        /** 目标地址：IP 或 host[:port] */
        public String to = "";
        /** 是否保持原 Host 头（默认 true） */
        public boolean keepHost = true;
        public boolean enabled = true;

        public IpReplaceRule() {}
        public IpReplaceRule(String from, String to) { this.from = from; this.to = to; }
    }
}
