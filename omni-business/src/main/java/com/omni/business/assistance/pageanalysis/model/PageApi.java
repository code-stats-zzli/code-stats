package com.omni.business.assistance.pageanalysis.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 页面分析发现的一条 API 记录。
 *
 * <p>同一个接口可能被多个交互触发，重复项会合并动作与来源。</p>
 */
public class PageApi {

    /** method + URL */
    public String id = "";
    public String url = "";
    public String method = "GET";
    /** API / FILE / WS / FORM */
    public String kind = "API";
    public String category = "接口";
    public String group = "其他";
    /** STATIC_HTML / STATIC_JS / FORM / BROWSER_LOAD / INTERACTION / IFRAME */
    public String source = "STATIC_HTML";
    public String sourceLabel = "页面静态解析";
    public String referer = "";
    public String frameUrl = "";
    /** 触发该请求的交互动作，如「button: 上传」 */
    public String action = "";
    public String note = "";
    public boolean canceled;
    public int status;
    public String contentType = "";
    /** 原始请求体预览（已截断） */
    public String postDataRaw = "";
    /** GET 请求的响应体样例（用于列表下钻、ID 传播），已截断 */
    public String responseSample = "";

    public List<NameValue> headers = new ArrayList<>();
    public List<ParamDetail> params = new ArrayList<>();

    private final Set<String> paramKeys = new LinkedHashSet<>();
    private final Set<String> actions = new LinkedHashSet<>();
    private final Set<String> sources = new LinkedHashSet<>();
    public long firstSeenAt = System.currentTimeMillis();

    public PageApi() {}

    public PageApi(String url, String method) {
        this.url = url == null ? "" : url;
        this.method = method == null || method.isEmpty() ? "GET" : method.toUpperCase();
        this.id = this.method + " " + this.url;
    }

    public String signature() {
        if (id == null || id.isEmpty()) id = method + " " + url;
        return id;
    }

    public void addParam(ParamDetail p) {
        if (p == null || p.name == null || p.name.isEmpty()) return;
        String key = p.location + "|" + p.name + "|" + p.partIndex;
        if (paramKeys.add(key)) {
            if (p.samples.isEmpty() && p.sample != null && !p.sample.isEmpty()) p.samples.add(p.sample);
            params.add(p);
            return;
        }
        // 同名参数多次出现：保留所有不同示例值，便于查看全量参数空间
        for (ParamDetail existing : params) {
            String k = existing.location + "|" + existing.name + "|" + existing.partIndex;
            if (!k.equals(key)) continue;
            for (String s : p.samples.isEmpty() ? java.util.Collections.singletonList(p.sample) : p.samples) {
                if (s != null && !s.isEmpty() && !existing.samples.contains(s)) {
                    existing.samples.add(s);
                    if (existing.sample == null || existing.sample.isEmpty()) existing.sample = s;
                    else existing.sample = existing.sample + " | " + s;
                }
            }
            break;
        }
    }

    public void addAction(String a) {
        if (a == null || a.trim().isEmpty()) return;
        if (actions.add(a.trim())) {
            action = String.join("；", actions);
        }
    }

    public void addSource(String s) {
        if (s == null || s.trim().isEmpty()) return;
        if (sources.add(s.trim())) {
            source = String.join(" + ", sources);
        }
    }

    public void addNote(String n) {
        if (n == null || n.trim().isEmpty()) return;
        if (note == null || note.isEmpty()) note = n.trim();
        else if (!note.contains(n.trim())) note = note + "；" + n.trim();
    }
}
