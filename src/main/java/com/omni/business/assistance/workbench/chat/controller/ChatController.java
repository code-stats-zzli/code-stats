package com.omni.business.assistance.workbench.chat.controller;

import com.omni.business.assistance.workbench.chat.service.ChatService;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.spring.mvc.ResponseContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletResponse;

/** 对话功能域入口：POST /workbench/api/chat （含 SSE 流式变体 /chat/stream） */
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

    /** SSE 流式聊天端点：POST /workbench/api/chat/stream，事件驱动 {@link ChatService#chatStream} */
    @RequestMapping("/chat/stream")
    @ResponseBody
    public String chatStream() {
        HttpServletResponse response = ResponseContextHolder.getResponse();
        if (response == null) return store.error("无法获取响应对象");
        try {
            response.setContentType("text/event-stream; charset=utf-8");
            response.setHeader("Cache-Control", "no-cache");
            response.setHeader("Connection", "keep-alive");
            response.beginStream();
            chatService.chatStream(store.parseBody(),
                    chunk -> response.writeSse(null, com.omni.framework.util.JsonUtil.toJson(
                            java.util.Map.of("type", "reasoning", "chunk", chunk))),
                    chunk -> response.writeSse(null, com.omni.framework.util.JsonUtil.toJson(
                            java.util.Map.of("type", "content", "chunk", chunk))));
            response.writeSse(null, com.omni.framework.util.JsonUtil.toJson(
                    java.util.Map.of("type", "done", "success", true)));
            response.endStream();
            return null;
        } catch (Exception e) {
            response.writeSse(null, com.omni.framework.util.JsonUtil.toJson(
                    java.util.Map.of("type", "error", "error", e.getMessage())));
            response.endStream();
            return null;
        }
    }
}
