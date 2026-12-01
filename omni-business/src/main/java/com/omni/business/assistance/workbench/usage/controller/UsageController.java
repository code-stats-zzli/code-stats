package com.omni.business.assistance.workbench.usage.controller;

import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.business.assistance.workbench.usage.service.UsageService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;

/** 用量功能域入口：/workbench/api/usage */
@Controller
@RequestMapping("/workbench/api")
public class UsageController {

    @Autowired private UsageService usageService;
    @Autowired private WbStore store;

    @RequestMapping("/usage")
    @ResponseBody
    public String usage() { return usageService.usage(); }

    @RequestMapping("/usage/reset")
    @ResponseBody
    public String reset() {
        try { return usageService.reset(); }
        catch (Exception e) { return store.error(e.getMessage()); }
    }
}
