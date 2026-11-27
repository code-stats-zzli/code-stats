package com.omni.business.assistance.agent.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.agent.service.AIChatService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.ResponseBody;
import com.omni.framework.spring.mvc.RequestContextHolder;
import com.omni.framework.spring.mvc.ResponseContextHolder;
import com.omni.framework.tomcat.servlet.HttpServletRequest;
import com.omni.framework.tomcat.servlet.HttpServletResponse;
import com.omni.framework.util.JsonUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/agent/api")
public class AIChatController {

    @Autowired
    private AIChatService chatService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @RequestMapping("/chat")
    @ResponseBody
    public String chat() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        if (request == null) {
            return errorResponse("无法获取请求对象");
        }
        String body = request.getBody();
        try {
            JsonNode root = objectMapper.readTree(body);
            String sessionId = root.has("sessionId") ? root.get("sessionId").asText() : null;
            String question = root.has("question") ? root.get("question").asText() : null;
            String backend = root.has("backend") ? root.get("backend").asText() : null;
            String model = root.has("model") ? root.get("model").asText() : null;
            double temperature = root.has("temperature") ? root.get("temperature").asDouble() : 0.7;
            String customUrl = root.has("customUrl") ? root.get("customUrl").asText() : null;
            String customKey = root.has("customKey") ? root.get("customKey").asText() : null;

            // 提取消息历史
            List<Map<String, String>> messages = new ArrayList<>();
            if (root.has("messages") && root.get("messages").isArray()) {
                for (JsonNode msg : root.get("messages")) {
                    Map<String, String> m = new HashMap<>();
                    if (msg.has("role")) m.put("role", msg.get("role").asText());
                    if (msg.has("content")) m.put("content", msg.get("content").asText());
                    messages.add(m);
                }
            } else if (question != null && !question.trim().isEmpty()) {
                messages.add(Map.of("role", "user", "content", question));
            }

            if (messages.isEmpty()) {
                return errorResponse("缺少消息内容");
            }

            String reply = chatService.chat(sessionId, question, messages, backend, model, temperature, customUrl, customKey);
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("response", reply);
            return JsonUtil.toJson(result);

        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    /**
     * 流式聊天端点（SSE）。
     * 说明：此处不直接返回，而是手动 beginStream() 后持续 writeSse；
     * DispatcherServlet 检测到响应已 committed 不会再调用 send()。
     * 若在写入流的过程中发生异常（如后端不可用），仍可输出一个 error 事件让前端感知。
     */
    @RequestMapping("/chat/stream")
    @ResponseBody
    public String chatStream() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        if (request == null) {
            return errorResponse("无法获取请求对象");
        }
        try {
            JsonNode root = objectMapper.readTree(request.getBody());
            String sessionId = root.has("sessionId") ? root.get("sessionId").asText() : null;
            String question = root.has("question") ? root.get("question").asText() : null;
            String backend = root.has("backend") ? root.get("backend").asText() : null;
            String model = root.has("model") ? root.get("model").asText() : null;
            double temperature = root.has("temperature") ? root.get("temperature").asDouble() : 0.7;
            String customUrl = root.has("customUrl") ? root.get("customUrl").asText() : null;
            String customKey = root.has("customKey") ? root.get("customKey").asText() : null;

            List<Map<String, String>> messages = new ArrayList<>();
            if (root.has("messages") && root.get("messages").isArray()) {
                for (JsonNode msg : root.get("messages")) {
                    Map<String, String> m = new HashMap<>();
                    if (msg.has("role")) m.put("role", msg.get("role").asText());
                    if (msg.has("content")) m.put("content", msg.get("content").asText());
                    messages.add(m);
                }
            } else if (question != null && !question.trim().isEmpty()) {
                messages.add(Map.of("role", "user", "content", question));
            }

            if (messages.isEmpty()) {
                writeJsonEvent(null, "error", Map.of("success", false, "error", "缺少消息内容"));
                return null;
            }

            HttpServletResponse response = ResponseContextHolder.getResponse();
            if (response == null) {
                return errorResponse("无法获取响应对象");
            }
            response.setContentType("text/event-stream; charset=utf-8");
            response.setHeader("Cache-Control", "no-cache");
            response.setHeader("Connection", "keep-alive");
            response.beginStream();

            chatService.chatStream(sessionId, question, messages, backend, model, temperature,
                    customUrl, customKey,
                    chunk -> writeJsonEvent(null, "reasoning", Map.of("chunk", chunk)),
                    chunk -> writeJsonEvent(null, "content", Map.of("chunk", chunk)));

            writeJsonEvent(null, "done", Map.of("success", true));
            response.endStream();
            return null;
        } catch (Exception e) {
            try {
                writeJsonEvent(null, "error", Map.of("success", false, "error", String.valueOf(e.getMessage())));
            } catch (Exception ignored) {
            }
            try {
                HttpServletResponse resp = ResponseContextHolder.getResponse();
                if (resp != null) resp.endStream();
            } catch (Exception ignored) {
            }
            return null;
        }
    }

    private void writeJsonEvent(String eventName, String type, Map<String, Object> payload) {
        HttpServletResponse response = ResponseContextHolder.getResponse();
        if (response == null) return;
        Map<String, Object> wrapper = new HashMap<>();
        wrapper.put("type", type);
        wrapper.putAll(payload);
        response.writeSse(eventName, JsonUtil.toJson(wrapper));
    }

    @RequestMapping("/close")
    @ResponseBody
    public String closeSession() {
        HttpServletRequest request = RequestContextHolder.getRequest();
        if (request == null) return errorResponse("无法获取请求对象");
        String body = request.getBody();
        try {
            JsonNode root = objectMapper.readTree(body);
            String sessionId = root.has("sessionId") ? root.get("sessionId").asText() : null;
            if (sessionId != null) chatService.closeSession(sessionId);
            return JsonUtil.toJson(Map.of("success", true));
        } catch (Exception e) {
            return errorResponse(e.getMessage());
        }
    }

    private String errorResponse(String msg) {
        return JsonUtil.toJson(Map.of("success", false, "error", msg));
    }
}