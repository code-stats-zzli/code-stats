package com.omni.business.assistance.workbench.config.controller;

import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.business.assistance.workbench.config.service.ConfigService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;

/** 配置功能域入口：POST /workbench/api/config/save */
@Controller
@RequestMapping("/workbench/api/config")
public class ConfigController {

    @Autowired private ConfigService configService;
    @Autowired private WbStore store;

    @RequestMapping("/save")
    @ResponseBody
    public String save() {
        try { return configService.save(store.parseBody()); }
        catch (Exception e) { return store.error(e.getMessage()); }
    }
}
