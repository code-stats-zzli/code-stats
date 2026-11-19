package com.omni.business.assistance.workbench.chat.controller;

import com.omni.business.assistance.workbench.chat.service.ChatService;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.spring.mvc.ResponseContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/** 对话功能域入口：POST /workbench/api/chat */
@Controller
@RequestMapping("/workbench/api")
public class ChatController {

    @Autowired private ChatService chatService;
    @Autowired private WbStore store;

    private final ObjectMapper mapper = new ObjectMapper();

    /** 构造一条 SSE data 帧（交给 Jackson 序列化，转义绝对可靠） */
    private String sse(String type, String textKey, String text, Long durationMs) {
        try {
            Map<String, Object> evt = new LinkedHashMap<>();
            evt.put("type", type);
            if (textKey != null) evt.put(textKey, text == null ? "" : text);
            if (durationMs != null) evt.put("durationMs", durationMs);
            return "data: " + mapper.writeValueAsString(evt) + "\n\n";
        } catch (Exception e) {
            return "data: {\"type\":\"error\",\"message\":\"事件序列化失败\"}\n\n";
        }
    }

    @RequestMapping("/chat")
    @ResponseBody
    public String chat() {
        try { return chatService.chat(store.parseBody()); }
        catch (Exception e) { return store.error(e.getMessage()); }
    }

    /** 流式对话：POST /workbench/api/chat/stream —— SSE 逐块推送 */
    @RequestMapping("/chat/stream")
    public void chatStream() {
        HttpServletResponse response = ResponseContextHolder.getResponse();
        if (response == null) return;
        long start = System.currentTimeMillis();
        try {
            JsonNode root = store.parseBody();
            response.beginStream("text/event-stream; charset=utf-8");

            String full = chatService.chatStream(root, token -> {
                try {
                    response.writeStream(sse("delta", "text", token, null));
                } catch (Exception ignore) {
                    // 客户端断开，忽略
                }
            });

            long duration = System.currentTimeMillis() - start;
            response.writeStream(sse("done", "text", full, duration));
            response.endStream();
        } catch (Exception e) {
            String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
            try {
                if (!response.isCommitted()) response.beginStream("text/event-stream; charset=utf-8");
                response.writeStream(sse("error", "message", msg, null));
                response.endStream();
            } catch (Exception ignore) {}
        }
    }
}
