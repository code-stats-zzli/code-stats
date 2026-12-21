package com.omni.framework.ext.zprobe.web;

import com.omni.framework.ext.zprobe.model.WebFingerprint;

/** L4.2 浏览器探测 SPI：默认不启用；Playwright 实现与回放实现均在 zprobe 模块内。 */
public interface BrowserProbe {
    /** 是否可用（浏览器内核就绪 / 回放样本已配置）。 */
    boolean available();

    WebFingerprint probe(String url);
}
