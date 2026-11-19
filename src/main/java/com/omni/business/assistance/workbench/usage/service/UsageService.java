package com.omni.business.assistance.workbench.usage.service;

import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** 用量功能域：统计查询与重置。 */
@Service
public class UsageService {

    @Autowired private WbStore store;

    public String usage() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("usage", store.readUsage());
        return com.omni.framework.util.JsonUtil.toJson(result);
    }

    public String reset() {
        try {
            synchronized (WbStore.USAGE_LOCK) {
                store.writeJson(WbStore.USAGE_FILE, store.newUsage());
            }
            return store.ok(null);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }
}
