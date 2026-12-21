package com.omni.business.assistance.transfer.model;

import java.util.UUID;

/**
 * Web 连接器：保存一个远端站点的连接信息与登录凭据。
 *
 * <p>用途：</p>
 * <ul>
 *   <li>配置「地址 / 登录地址 / key」后点「测试连接」，实际访问登录地址拿 key；</li>
 *   <li>传输配置可绑定连接器，执行下载/上传时自动带上连接器的 key；</li>
 *   <li>持久化到 resources/transfer/connectors.json。</li>
 * </ul>
 */
public class WebConnector {

    public String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    public String name = "";
    /** IP 或域名（可含协议，如 https://example.com） */
    public String ip = "";
    /** 端口，0 / 空表示按协议默认 */
    public int port = 0;
    /** 业务根地址（如 /omni），最终 URL = ip:port + address + 具体路径 */
    public String address = "";
    /** 探测到的首页地址（完整 URL），网站分析选择连接器时用于回填起始页 */
    public String homeUrl = "";
    /** 登录地址（可为相对地址，基于 ip/port/address 拼接） */
    public String loginUrl = "";
    public String loginUsername = "";
    public String loginPassword = "";
    /** 登录响应中 token 的字段路径，如 token / data.token */
    public String tokenField = "token";
    /** 拿到的 key / token */
    public String key = "";
    /** key 放在 header 还是 cookie */
    public String keyPlacement = "header";
    /** key 名称 */
    public String keyName = "Authorization";
    /** header 模式前缀 */
    public String keyPrefix = "Bearer ";
    /** 测试连接时附带的额外请求头（从 curl / HAR / Postman 识别导入） */
    public java.util.List<TransferConfig.Param> headers = new java.util.ArrayList<>();
    /** 登录请求格式：auto（自动识别）/ json / form */
    public String loginType = "auto";
    /** 自动识别出的认证方式：cookie / token / both / basic / none */
    public String authMode = "";
    /** MUCP 内置授权策略 id：form-cookie / token-header / basic / api-key / password / imap-password / none */
    public String authStrategy = "";
    /** 表单登录的用户名/密码字段名（form-cookie / token-header 策略用，空则用策略默认） */
    public String usernameField = "";
    public String passwordField = "";
    /** 登录成功后捕获的 Cookie（SM4 加密落盘），形如 a=1; b=2 */
    public String cookieHeader = "";
    /** 智能探测到的登录页结构摘要（JSON 字符串，仅用于界面提示） */
    public String probeInfo = "";
    /** 最近一次「凭据有效性」验证结果 */
    public String lastVerifyMessage = "";
    /** 最近一次测试时间 */
    public long lastTestAt;
    /** 最近一次测试结果 */
    public String lastTestMessage = "";
    public long createdAt = System.currentTimeMillis();
    public long updatedAt = System.currentTimeMillis();

    /** 明文密码：已加密则解密，历史明文原样返回 */
    public String plainLoginPassword() {
        if (loginPassword == null || loginPassword.isEmpty()) return "";
        try {
            return com.omni.framework.ext.crypto.CryptoKeyStore.sm4Decrypt(loginPassword);
        } catch (Exception e) {
            return loginPassword;
        }
    }

    /** 明文 Cookie：已加密则解密，历史明文原样返回 */
    public String plainCookieHeader() {
        if (cookieHeader == null || cookieHeader.isEmpty()) return "";
        try {
            return com.omni.framework.ext.crypto.CryptoKeyStore.sm4Decrypt(cookieHeader);
        } catch (Exception e) {
            return cookieHeader;
        }
    }

    /** 解析 Cookie 为名值对，供爬虫会话直接复用 */
    public java.util.Map<String, String> cookieMap() {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        String raw = plainCookieHeader();
        if (raw == null || raw.isEmpty()) return out;
        for (String part : raw.split(";")) {
            String s = part.trim();
            if (s.isEmpty()) continue;
            int i = s.indexOf('=');
            if (i <= 0) continue;
            out.put(s.substring(0, i).trim(), s.substring(i + 1).trim());
        }
        return out;
    }

    /** 仅供接口展示：已保存的会话 Cookie 数量（不落盘） */
    public int getCookieCount() {
        return cookieMap().size();
    }

    /** 拼接完整 URL：相对路径自动补 ip:port + address */
    public String fullUrl(String path) {
        if (path == null || path.trim().isEmpty()) return baseUrl();
        String p = path.trim();
        if (p.startsWith("http://") || p.startsWith("https://")) return p;
        String base = baseUrl();
        if (p.startsWith("/")) return base + p;
        return base + "/" + p;
    }

    /** 基础地址：http(s)://ip:port/address */
    public String baseUrl() {
        String host = ip == null ? "" : ip.trim();
        if (host.isEmpty()) return address == null ? "" : address.trim();
        if (!host.startsWith("http://") && !host.startsWith("https://")) {
            host = "http://" + host;
        }
        StringBuilder sb = new StringBuilder(host);
        if (port > 0) {
            // 已有显式端口时不再追加（如 http://host:8080）
            String authority = host.substring(host.indexOf("://") + 3);
            int slash = authority.indexOf('/');
            if (slash >= 0) authority = authority.substring(0, slash);
            if (!authority.contains(":")) sb.append(':').append(port);
        }
        if (address != null && !address.trim().isEmpty()) {
            String a = address.trim();
            if (!a.startsWith("/")) sb.append('/');
            sb.append(a.replaceAll("/+$", ""));
        }
        return sb.toString();
    }
}
