package com.omni.business.assistance.workbench.chat.controller;

import com.omni.business.assistance.workbench.chat.service.ChatService;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;

/** 对话功能域入口：POST /workbench/api/chat */
@Controller
@RequestMapping("/workbench/api")
public class ChatController {

    @Autowired private ChatService chatService;
    @Autowired private WbStore store;

    @RequestMapping("/chat")
    @ResponseBody
    public String chat() {
        try { return chatService.chat(store.parseBody()); }
        catch (Exception e) { return store.error(e.getMessage()); }
    }
}
