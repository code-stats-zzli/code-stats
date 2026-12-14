package com.omni.framework.crawler;

import java.util.ArrayList;
import java.util.List;

/**
 * 登录参数（与业务层解耦，由业务层从 Web 连接器映射而来）。
 */
public class LoginSpec {

    public String url = "";
    public String username = "";
    public String password = "";
    /** json（默认）或 form */
    public String type = "json";
    /** 登录响应中 token 的字段路径，如 data.token */
    public String tokenField = "token";
    public String tokenName = "Authorization";
    /** header 或 cookie */
    public String tokenPlacement = "header";
    public String tokenPrefix = "Bearer ";
    /** 连接器里已缓存的 token，登录失败时仍可用 */
    public String presetToken = "";
    /**
     * 业务成功标志字段名（如 success/ok/code）。设置后，登录成功不再只看 HTTP 2xx，
     * 还会校验响应 JSON 里该字段确实表示成功（true / 0 / "0" / "success"），
     * 避免「HTTP 200 + success:false」被误判为登录成功。默认空串=沿用仅 HTTP 判定的旧行为。
     */
    public String businessSuccessField = "";
    public List<CrawlOptions.Header> headers = new ArrayList<>();
    public int timeoutSeconds = 20;

    public boolean usable() {
        return url != null && !url.trim().isEmpty();
    }
}
