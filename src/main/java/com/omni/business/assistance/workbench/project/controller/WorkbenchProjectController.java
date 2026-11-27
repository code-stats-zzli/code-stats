package com.omni.business.assistance.workbench.project.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.business.assistance.workbench.project.service.WorkbenchProjectService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.util.JsonUtil;

import java.util.LinkedHashMap;
import java.util.Map;

/** 项目功能域入口：/workbench/api/project/** —— 项目 CRUD、磁盘驱动/目录浏览、按项目列会话 */
@Controller
@RequestMapping("/workbench/api/project")
public class WorkbenchProjectController {

    @Autowired private WorkbenchProjectService projectService;
    @Autowired private WbStore store;

    @RequestMapping("/list")
    @ResponseBody
    public String list() {
        return JsonUtil.toJson(projectService.listProjects());
    }

    @RequestMapping("/add")
    @ResponseBody
    public String add() {
        try {
            JsonNode root = store.parseBody();
            Map<String, Object> p = projectService.addProject(
                    store.text(root, "path"), store.text(root, "name"));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("success", true);
            out.put("project", p);
            return JsonUtil.toJson(out);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    @RequestMapping("/remove")
    @ResponseBody
    public String remove() {
        try {
            JsonNode root = store.parseBody();
            String id = store.text(root, "id");
            if (id == null) return store.error("缺少 id");
            boolean ok = projectService.removeProject(id);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("success", ok);
            return JsonUtil.toJson(out);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    @RequestMapping("/drives")
    @ResponseBody
    public String drives() {
        return JsonUtil.toJson(projectService.listDrives());
    }

    @RequestMapping("/dir")
    @ResponseBody
    public String dir() {
        try {
            JsonNode root = store.parseBody();
            String path = store.text(root, "path");
            return JsonUtil.toJson(projectService.listDir(path));
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }

    @RequestMapping("/sessions")
    @ResponseBody
    public String sessions() {
        try {
            JsonNode root = store.parseBody();
            String projectId = store.text(root, "projectId");
            if (projectId == null) return store.error("缺少 projectId");
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("success", true);
            out.put("sessions", projectService.listProjectSessions(projectId));
            return JsonUtil.toJson(out);
        } catch (Exception e) {
            return store.error(e.getMessage());
        }
    }
}
