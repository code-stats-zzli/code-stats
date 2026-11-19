package com.omni.business.assistance.workbench.config.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

/** 配置功能域：工作台配置（模型/温度/权限/最后会话）持久化。 */
@Service
public class ConfigService {

    @Autowired private WbStore store;

    public String save(JsonNode root) {
        try {
            JsonNode cfg = root.get("config");
            if (cfg == null || !cfg.isObject()) return store.error("缺少 config 对象");
            store.writeJson(WbStore.CONFIG_FILE, cfg);
            return store.ok(null);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }
}
