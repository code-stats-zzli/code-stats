package com.omni.business.assistance.workbench.env.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.business.assistance.workbench.env.service.EnvService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;

/** 环境功能域入口：POST /workbench/api/env/scan */
@Controller
@RequestMapping("/workbench/api/env")
public class EnvController {

    @Autowired private EnvService envService;
    @Autowired private WbStore store;

    @RequestMapping("/scan")
    @ResponseBody
    public String scan() {
        try {
            JsonNode body = store.parseBody();
            String root = store.text(body, "root");
            return envService.scan(root);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }
}
