package com.omni.framework.ext.crawler;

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
    /**
     * 登录后要真实请求的验证接口（如首页或一个只读业务接口）。设置后，登录成功会再用
     * 拿到的会话（Cookie + Token）请求此地址，只有请求真正成功才算「登录有效」，
     * 避免「登录接口 200 但没有任何凭证、也没有验证请求」的假成功。默认空=沿用旧行为。
     */
    public String verifyUrl = "";
    /** 验证方式：GET（默认）或 POST */
    public String verifyMethod = "GET";
    /**
     * 是否要求验证接口的响应证明「已登录」（如出现登出按钮/用户名、且未跳回登录页）。
     * 默认 true；关闭时只判断 HTTP 2xx。
     */
    public boolean verifyExpectAuthenticated = true;

    public boolean usable() {
        return url != null && !url.trim().isEmpty();
    }
}
