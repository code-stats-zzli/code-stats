package com.omni.framework.ext.crawler;

import java.util.ArrayList;
import java.util.List;

/**
 * 页面抓取器抽象：HTTP 抓取与无头浏览器抓取两种实现。
 */
public interface PageFetcher extends AutoCloseable {

    FetchedPage fetch(String url, String referer, int depth) throws Exception;

    @Override
    void close();

    /** 一次抓取的返回 */
    class FetchedPage {
        public String url = "";
        public int status;
        public String contentType = "";
        public String body = "";
        public String error = "";
        public long elapsedMs;
        public List<Captured> captured = new ArrayList<>();
        /** 是否文本正文（HTML/JSON/JS...），二进制不解析 */
        public boolean textual = true;
    }

    /** 浏览器模式下捕获的网络请求（用于提取接口与参数） */
    class Captured {
        public String url = "";
        public String method = "GET";
        public String resourceType = "";
        public String postData = "";
        public String contentType = "";
        public String referer = "";
    }
}
