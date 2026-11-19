package com.omni.business.assistance.workbench.session.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.business.assistance.workbench.session.service.SessionService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;

/** 会话功能域入口：/workbench/api/session/** */
@Controller
@RequestMapping("/workbench/api/session")
public class SessionController {

    @Autowired private SessionService sessionService;
    @Autowired private WbStore store;

    @RequestMapping("/save")
    @ResponseBody
    public String save() {
        try { return sessionService.save(store.parseBody()); }
        catch (Exception e) { return store.error(e.getMessage()); }
    }

    @RequestMapping("/delete")
    @ResponseBody
    public String delete() {
        try { return sessionService.delete(store.parseBody()); }
        catch (Exception e) { return store.error(e.getMessage()); }
    }

    @RequestMapping("/rename")
    @ResponseBody
    public String rename() {
        try { return sessionService.rename(store.parseBody()); }
        catch (Exception e) { return store.error(e.getMessage()); }
    }

    @RequestMapping("/list")
    @ResponseBody
    public String list() { return sessionService.list(); }
}
