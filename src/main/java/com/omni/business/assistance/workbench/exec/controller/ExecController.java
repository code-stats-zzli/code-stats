package com.omni.business.assistance.workbench.exec.controller;

import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.business.assistance.workbench.exec.service.ExecService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;

/** 命令执行功能域入口：POST /workbench/api/exec */
@Controller
@RequestMapping("/workbench/api")
public class ExecController {

    @Autowired private ExecService execService;
    @Autowired private WbStore store;

    @RequestMapping("/exec")
    @ResponseBody
    public String exec() {
        try { return execService.exec(store.parseBody()); }
        catch (Exception e) { return store.error(e.getMessage()); }
    }
}
