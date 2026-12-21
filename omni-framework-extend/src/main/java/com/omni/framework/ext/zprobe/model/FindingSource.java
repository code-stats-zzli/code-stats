package com.omni.framework.ext.zprobe.model;

/**
 * 交互式探测中每条发现的来源标记。来源决定可信度基线与采信优先级。
 *
 * <p>优先级（高→低）：PROBE/CROSS（网络实证） > JS（页面真实交互） >
 * FORM（HTML 表单） > CATALOG（目录/指纹基线） > CONFIG（用户填写） > DERIVED（推断） > FALLBACK（回退，不可靠）。</p>
 */
public enum FindingSource {
    CONFIG("填写", "来自用户填写，未经探测验证"),
    PROBE("探测", "来自网络探测实证"),
    CROSS("交叉验证", "填写值与探测值互相印证"),
    JS("页面JS", "来自页面 JS 的 fetch/apiUrl 真实交互调用"),
    FORM("HTML表单", "来自 HTML <form> 的 action 与 input"),
    LINK("登录链接", "来自页面疑似登录链接"),
    CATALOG("目录", "来自指纹/目录基线推断"),
    DERIVED("推断", "由页面特征推断，未实证"),
    FALLBACK("回退", "表单无 action 的兜底值，不可靠"),
    BROWSER("浏览器", "来自无头浏览器运行时观测"),
    NONE("无", "无来源");

    private final String label;
    private final String desc;

    FindingSource(String label, String desc) {
        this.label = label;
        this.desc = desc;
    }

    public String label() { return label; }
    public String desc() { return desc; }
}
