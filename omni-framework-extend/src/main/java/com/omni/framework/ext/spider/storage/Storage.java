package com.omni.framework.ext.spider.storage;

import com.omni.framework.ext.spider.model.Article;

public interface Storage {
    void save(Article article) throws Exception;
    void close();
}