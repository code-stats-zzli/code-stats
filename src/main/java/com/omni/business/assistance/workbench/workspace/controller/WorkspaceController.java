package com.omni.business.assistance.workbench.workspace.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.business.assistance.workbench.workspace.service.WorkspaceService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.util.JsonUtil;

/**
 * 工作区目录树入口：
 *   POST /workbench/api/workspace/roots  —— 根节点（本地磁盘 / 项目目录 / SSH 服务器）
 *   POST /workbench/api/workspace/list   —— 列举目录 {source, path}
 */
@Controller
@RequestMapping("/workbench/api")
public class WorkspaceController {

    @Autowired private WorkspaceService workspaceService;
    @Autowired private WbStore store;

    @RequestMapping("/workspace/roots")
    @ResponseBody
    public String roots() {
        try { return JsonUtil.toJson(workspaceService.roots()); }
        catch (Exception e) { return store.error(e.getMessage()); }
    }

    @RequestMapping("/workspace/list")
    @ResponseBody
    public String list() {
        try {
            JsonNode root = store.parseBody();
            String source = store.text(root, "source");
            String path = store.text(root, "path");
            return JsonUtil.toJson(workspaceService.list(source, path));
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }
}
