package com.omni.business.assistance.workbench.bootstrap.controller;

import com.omni.business.assistance.workbench.bootstrap.service.BootstrapService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;

/** 引导功能域入口：GET /workbench/api/bootstrap */
@Controller
@RequestMapping("/workbench/api")
public class BootstrapController {

    @Autowired private BootstrapService bootstrapService;

    @RequestMapping("/bootstrap")
    @ResponseBody
    public String bootstrap() { return bootstrapService.bootstrap(); }
}
