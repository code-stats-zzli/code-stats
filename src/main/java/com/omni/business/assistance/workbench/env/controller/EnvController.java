package com.omni.business.assistance.workbench.env.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.business.assistance.workbench.env.service.EnvScanService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.util.JsonUtil;

/**
 * 运行环境入口：POST /workbench/api/env/scan  {root}
 * 自动扫描 JDK / Maven 安装路径，并给出项目构建信息。
 */
@Controller
@RequestMapping("/workbench/api")
public class EnvController {

    @Autowired private EnvScanService envScanService;
    @Autowired private WbStore store;

    @RequestMapping("/env/scan")
    @ResponseBody
    public String scan() {
        try {
            JsonNode root = store.parseBody();
            String projectRoot = store.text(root, "root");
            return JsonUtil.toJson(envScanService.scan(projectRoot));
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }
}
