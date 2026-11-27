package com.omni.business.assistance.workbench.agent.tool.net;

import com.omni.business.assistance.workbench.agent.tool.AgentTool;
import com.omni.business.assistance.workbench.agent.tool.AgentToolRegistry;
import com.omni.business.assistance.workbench.agent.tool.AgentToolResult;
import com.omni.business.assistance.workbench.agent.tool.ToolContext;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 网页抓取：抓取指定 URL 的网页内容（HTML 转文本、或可选 JSON/纯文本） */
@Component
public class WebFetchTool implements AgentTool {

    @Override
    public String name() { return "web_fetch"; }

    @Override
    public String label() { return "网页抓取"; }

    @Override
    public String group() { return "net"; }

    @Override
    public String description() {
        return "[网络与API]抓取指定 URL 的网页内容（HTML 转文本、或可选 JSON/纯文本），用于查看在线文档、网页、接口报文。默认最多取前 20000 字符";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("url", Map.of("type", "string", "description", "要抓取的完整 URL（http/https）"));
        props.put("type", Map.of("type", "string", "description", "内容类型：html(转文本，默认) / json(原样返回) / text(纯文本)"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", props);
        m.put("required", java.util.List.of("url"));
        return m;
    }

    @Override
    public AgentToolResult execute(ToolContext ctx, Map<String, Object> args) {
        String url = AgentToolRegistry.str(args, "url");
        if (url == null || url.isEmpty()) return AgentToolResult.fail("缺少 url 参数");
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return AgentToolResult.fail("仅支持 http/https 协议");
        }
        try {
            String type = AgentToolRegistry.str(args, "type");
            if ("json".equals(type)) {
                String body = org.jsoup.Jsoup.connect(url).timeout(15000).ignoreContentType(true)
                        .execute().body();
                return AgentToolResult.ok(AgentToolRegistry.truncate(body, 200000));
            } else if ("text".equals(type)) {
                String body = org.jsoup.Jsoup.connect(url).timeout(15000).ignoreContentType(true)
                        .execute().body();
                return AgentToolResult.ok(AgentToolRegistry.truncate(body.replaceAll("\\s+", " ").trim(), 200000));
            } else {
                org.jsoup.nodes.Document doc = org.jsoup.Jsoup.connect(url)
                        .userAgent("Mozilla/5.0 OmniCode-Agent").timeout(15000).get();
                String title = doc.title();
                String text = doc.body() != null ? doc.body().text() : "";
                return AgentToolResult.ok(AgentToolRegistry.truncate(
                        (title.isEmpty() ? "" : "标题: " + title + "\n") + text, 200000));
            }
        } catch (Exception e) {
            return AgentToolResult.fail("网页抓取失败: " + e.getMessage());
        }
    }
}
