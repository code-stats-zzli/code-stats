package com.omni.business.assistance.webpreview.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.business.assistance.webpreview.model.PreviewProfile;
import com.omni.business.assistance.webpreview.service.GatewayUrls;
import com.omni.business.assistance.webpreview.service.PreviewProfileStore;
import com.omni.business.assistance.webpreview.service.WebProxyService;
import com.omni.framework.spring.annotation.*;
import com.omni.framework.tomcat.servlet.HttpServletRequest;
import com.omni.framework.tomcat.servlet.HttpServletResponse;
import com.omni.framework.util.JsonUtil;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 网页预览 HTTP 入口。
 *
 * <pre>
 * GET  /webpreview/api/profiles          列出配置
 * POST /webpreview/api/profile/save      保存配置 {profile}
 * POST /webpreview/api/profile/delete    删除配置 {id}
 * POST /webpreview/api/profiles/import   导入配置 {json}
 * GET  /webpreview/api/rewrite           预览改写结果 {url,p}
 * ANY  /webpreview/api/gw                代理网关（iframe 内所有请求走这里）
 * </pre>
 */
@Controller
@RequestMapping("/webpreview/api")
public class WebPreviewController {

    @Autowired private PreviewProfileStore store;
    @Autowired private WebProxyService proxy;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private String err(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return JsonUtil.toJson(m);
    }

    @RequestMapping("/profiles")
    @ResponseBody
    public String profiles() {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("profiles", store.list());
        return JsonUtil.toJson(resp);
    }

    @RequestMapping("/profile/save")
    @ResponseBody
    public String save(@RequestBody Map<String, Object> body) {
        try {
            if (body == null) return err("请求体为空");
            Object pf = body.get("profile");
            if (pf == null) return err("缺少 profile");
            PreviewProfile p = MAPPER.convertValue(pf, PreviewProfile.class);
            PreviewProfile saved = store.save(p);
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", true);
            resp.put("profile", saved);
            resp.put("message", "配置已保存");
            return JsonUtil.toJson(resp);
        } catch (Exception e) {
            return err("保存失败: " + e.getMessage());
        }
    }

    @RequestMapping("/profile/delete")
    @ResponseBody
    public String delete(@RequestBody Map<String, Object> body) {
        try {
            String id = body == null ? null : str(body.get("id"));
            if (id == null || id.isEmpty()) return err("缺少 id");
            store.delete(id);
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", true);
            resp.put("message", "配置已删除");
            return JsonUtil.toJson(resp);
        } catch (Exception e) {
            return err("删除失败: " + e.getMessage());
        }
    }

    @RequestMapping("/profiles/import")
    @ResponseBody
    public String importProfiles(@RequestBody Map<String, Object> body) {
        if (body == null) return err("请求体为空");
        return JsonUtil.toJson(store.importJson(str(body.get("json"))));
    }

    /** 调试接口：返回目标 URL 经配置替换后的实际请求地址 + 伪造 IP 头预览 */
    @RequestMapping("/rewrite")
    @ResponseBody
    public String rewrite(HttpServletRequest request) {
        try {
            Map<String, String> q = queryOf(request);
            String url = q.get("url");
            if (url == null || url.isEmpty()) return err("缺少 url");
            PreviewProfile p = store.get(q.get("p"));
            if (p == null) p = new PreviewProfile();
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", true);
            resp.put("originalUrl", url);
            resp.put("replacedUrl", proxy.applyReplace(url, p));
            resp.put("hostAfterReplace", WebProxyService.hostOf(proxy.applyReplace(url, p)));
            Map<String, String> headers = new LinkedHashMap<>();
            if (p.spoofEnabled && p.fakeIp != null && !p.fakeIp.isEmpty()) {
                String names = p.spoofHeaders == null || p.spoofHeaders.isEmpty()
                        ? "X-Forwarded-For,X-Real-IP" : p.spoofHeaders;
                for (String n : names.split(",")) {
                    headers.put(n.trim(), "Forwarded".equalsIgnoreCase(n.trim())
                            ? "for=" + p.fakeIp : p.fakeIp);
                }
            }
            resp.put("spoofHeaders", headers);
            resp.put("gatewayUrl", GatewayUrls.to(url, p.id));
            return JsonUtil.toJson(resp);
        } catch (Exception e) {
            return err("预览失败: " + e.getMessage());
        }
    }

    /** 代理网关：iframe 内所有资源请求走这里 */
    @RequestMapping("/gw")
    public void gateway(HttpServletRequest req, HttpServletResponse resp) {
        if (req == null || resp == null) return;

        Map<String, String> q = queryOf(req);
        String target = GatewayUrls.decodeTarget(q.get("u"));
        if (target.isEmpty()) { writeText(resp, 400, "缺少目标地址 u"); return; }
        // 只代理 http/https
        String low = target.toLowerCase(Locale.ROOT);
        if (!low.startsWith("http://") && !low.startsWith("https://")) {
            writeText(resp, 400, "仅支持 http/https 地址"); return;
        }

        PreviewProfile p = store.get(q.get("p"));
        if (p == null) p = new PreviewProfile();

        WebProxyService.FetchRequest fr = new WebProxyService.FetchRequest();
        fr.url = target;
        fr.method = req.getMethod();
        fr.profile = p;
        fr.body = readBodyBytes(req);

        // 透传请求头
        Enumeration<String> names = req.getHeaderNames();
        if (names != null) {
            while (names.hasMoreElements()) {
                String n = names.nextElement();
                String v = req.getHeader(n);
                if (n != null && v != null) fr.headers.put(n, v);
            }
        }
        // Cookie 透传
        if (p.passCookie) {
            String cookie = req.getHeader("Cookie");
            if (cookie != null && !cookie.isEmpty()) fr.headers.put("Cookie", cookie);
        }

        WebProxyService.ProxyResult out = proxy.fetch(fr);

        // 3xx：让 iframe 再请求网关包装后的重定向地址
        if (!out.redirectTo.isEmpty() && out.status >= 300 && out.status < 400) {
            resp.setStatus(out.status, "Redirect");
            try { resp.setHeader("Location", out.redirectTo); resp.send(); }
            catch (Exception e) { writeText(resp, 502, "重定向失败: " + e.getMessage()); }
            return;
        }

        // 写响应头
        for (Map.Entry<String, List<String>> e : out.headers.entrySet()) {
            String k = e.getKey();
            if (k == null || e.getValue().isEmpty()) continue;
            if (k.equalsIgnoreCase("Content-Length") || k.equalsIgnoreCase("Transfer-Encoding")) continue;
            try { resp.setHeader(k, e.getValue().get(0)); } catch (Exception ignored) {}
        }
        String ct = out.header("Content-Type");
        if (ct == null || ct.isEmpty()) ct = out.binary ? "application/octet-stream" : "text/html; charset=utf-8";

        byte[] body = out.body == null ? new byte[0] : out.body;
        if (body.length == 0 && out.error != null) {
            body = ("代理失败: " + out.error).getBytes(StandardCharsets.UTF_8);
            ct = "text/plain; charset=utf-8";
        }
        try {
            resp.setHeader("Content-Type", ct);
            resp.setHeader("X-Proxy-By", "CodeStats-WebPreview");
            resp.setHeader("X-Target-Url", out.finalUrl);
            resp.sendBytes(body);
        } catch (Exception e) {
            try { writeText(resp, 502, "写回响应失败: " + e.getMessage()); } catch (Exception ignored) {}
        }
    }

    private static byte[] readBodyBytes(HttpServletRequest req) {
        try {
            String body = req.getBody();
            return body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        } catch (Exception e) {
            return new byte[0];
        }
    }

    private static Map<String, String> queryOf(HttpServletRequest req) {
        Map<String, String> out = new LinkedHashMap<>();
        if (req == null) return out;
        Map<String, String[]> pm = req.getParameterMap();
        if (pm != null) {
            for (Map.Entry<String, String[]> e : pm.entrySet()) {
                if (e.getValue() != null && e.getValue().length > 0) out.put(e.getKey(), e.getValue()[0]);
            }
        }
        return out;
    }

    private static void writeText(HttpServletResponse resp, int status, String text) {
        try {
            resp.setStatus(status, "Error");
            resp.setHeader("Content-Type", "text/plain; charset=utf-8");
            resp.sendBytes(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {}
    }

    private static String str(Object o) { return o == null ? null : String.valueOf(o); }
}
