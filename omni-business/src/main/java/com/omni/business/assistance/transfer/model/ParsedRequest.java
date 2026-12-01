package com.omni.business.assistance.transfer.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 从 curl / HAR / Postman / fetch / JSON / 原始 HTTP 中识别出的单个请求。
 *
 * <p>所有字段都按「可直接填入配置表单」的语义组织：</p>
 * <ul>
 *   <li>{@link #url} 为去掉查询串的地址，查询串单独放到 {@link #query}；</li>
 *   <li>Authorization / Cookie 中的 token 不放入 {@link #headers}，而是单独放 token* 字段；</li>
 *   <li>{@link #headers} 只保留普通请求头，元素为 name/value/enabled。</li>
 * </ul>
 */
public class ParsedRequest {

    /** 请求显示名（Postman item 名 / HAR URL / curl 地址） */
    public String name = "";
    /** HTTP 方法 */
    public String method = "GET";
    /** 不含查询串的地址 */
    public String url = "";
    /** 原始地址（含查询串），仅用于展示 */
    public String originalUrl = "";

    public String scheme = "http";
    public String host = "";
    public int port = 0;
    /** URL 路径（不含查询串），如 /omni/api/login */
    public String path = "";
    /** URL 查询串（不含 ?），用于连接器地址推断 */
    public String queryString = "";

    /** URL 查询参数 */
    public List<TransferConfig.Param> query = new ArrayList<>();
    /** 请求体参数（JSON 顶层字段 / form 字段 / multipart 文本字段） */
    public List<TransferConfig.Param> body = new ArrayList<>();
    /** 普通请求头（已剔除 Authorization / Cookie） */
    public List<TransferConfig.Param> headers = new ArrayList<>();
    /** 除 token 外的其它 Cookie，值为原始 "a=1; b=2" 形式 */
    public String otherCookies = "";

    /** 请求体类型：json / form / multipart / raw */
    public String bodyType = "";
    /** 无法拆成键值参数时的原始请求体 */
    public String bodyRaw = "";
    /** multipart 文件字段名 */
    public String fileField = "";
    /** -o 输出文件或 Content-Disposition 推断出的文件名 */
    public String filename = "";

    public String tokenPlacement = "header";
    public String tokenName = "Authorization";
    public String tokenPrefix = "";
    public String token = "";
    /** 登录响应中 token 的字段路径建议 */
    public String tokenField = "token";

    /** 识别出的登录地址（绝对或相对） */
    public String loginUrl = "";
    public String loginUsername = "";
    public String loginPassword = "";
    /** 是否就是一个登录请求 */
    public boolean loginRequest;

    /** 识别说明（如 Basic 认证已编码、响应 token 已提取等） */
    public List<String> notes = new ArrayList<>();

    /** 追加一个普通请求头，自动去重并跳过运行时决定项 */
    public void addHeader(String name, String value) {
        if (name == null || value == null) return;
        String n = name.trim();
        if (n.isEmpty()) return;
        for (TransferConfig.Param p : headers) {
            if (p.name != null && p.name.equalsIgnoreCase(n)) {
                p.value = value;
                p.enabled = true;
                return;
            }
        }
        TransferConfig.Param p = new TransferConfig.Param(n, value);
        p.enabled = true;
        headers.add(p);
    }

    /** 追加请求体/查询参数 */
    public static void addParam(List<TransferConfig.Param> list, String name, String value) {
        if (name == null || name.trim().isEmpty()) return;
        TransferConfig.Param p = new TransferConfig.Param(name.trim(), value == null ? "" : value);
        p.enabled = true;
        list.add(p);
    }

    /** 供前端展示的摘要 */
    public Map<String, Object> summary() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("method", method);
        m.put("url", originalUrl.isEmpty() ? url : originalUrl);
        m.put("queryCount", query.size());
        m.put("bodyCount", body.size());
        m.put("headerCount", headers.size());
        m.put("token", token.isEmpty() ? "" : mask(token));
        m.put("loginRequest", loginRequest);
        m.put("notes", new ArrayList<>(notes));
        return m;
    }

    private static String mask(String s) {
        if (s == null) return "";
        if (s.length() <= 8) return s;
        return s.substring(0, 4) + "…" + s.substring(s.length() - 4);
    }
}
