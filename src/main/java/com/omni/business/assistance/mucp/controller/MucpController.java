package com.omni.business.assistance.mucp.controller;

import com.omni.business.assistance.mucp.service.MucpBatchProbeService;
import com.omni.business.assistance.mucp.service.MucpService;
import com.omni.business.assistance.mucp.service.ZprobeUnifiedService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Controller;
import com.omni.framework.spring.annotation.RequestBody;
import com.omni.framework.spring.annotation.RequestMapping;
import com.omni.framework.spring.annotation.RequestParam;
import com.omni.framework.spring.annotation.ResponseBody;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * MUCP Web 服务：把框架的探测/连接/会话/能力调用暴露为 HTTP 接口。
 *
 * <pre>
 *   GET  /mucp/api/catalog     目录：连接器 / 型号 / 能力 / 运行时开关
 *   GET  /mucp/api/connectors  当前注册的连接器与能力
 *   POST /mucp/api/probe       只读探测，不建连、不认证
 *   POST /mucp/api/connect     建连并托管会话，返回 sessionId
 *   POST /mucp/api/invoke      用 sessionId 执行一次能力（数据面）
 *   GET  /mucp/api/sessions    活动会话
 *   POST /mucp/api/close       关闭会话
 * </pre>
 *
 * <p>所有错误统一走 MUCP 错误信封：{@code type/code/message/retryable/detail}，
 * 不把堆栈、明文凭证或令牌回传给上层。</p>
 */
@Controller
@RequestMapping("/mucp/api")
public class MucpController {

    @Autowired
    private MucpService mucpService;

    @Autowired
    private MucpBatchProbeService batchProbeService;

    @Autowired
    private ZprobeUnifiedService zprobeService;

    /** 目录视图：前端据此渲染连接器与型号，不写死在页面里。 */
    @RequestMapping("/catalog")
    @ResponseBody
    public String catalog() {
        try {
            return ok(mucpService.catalog());
        } catch (Exception e) {
            return fail(e);
        }
    }

    /** 已注册连接器与能力清单。 */
    @RequestMapping("/connectors")
    @ResponseBody
    public String connectors() {
        try {
            return ok(mucpService.connectors());
        } catch (Exception e) {
            return fail(e);
        }
    }

    /**
     * 只读探测：请求体 {@code {"url": "...", "props": {...}}}。
     *
     * <p>props 只支持框架约定的控制面键（connector / system / driver / auth /
     * credential / homeUrl），业务参数走 URL。</p>
     */
    @RequestMapping("/probe")
    @ResponseBody
    public String probe(@RequestBody Map<String, Object> req) {
        try {
            if (req == null || blank(str(req.get("url")))) {
                return error("缺少 url");
            }
            Map<String, Object> result = mucpService.probe(str(req.get("url")), props(req));
            // 统一底层探测：叠加最新 zprobe 五层流程与结论（best-effort，不影响原字段）
            String endpoint = result.get("endpoint") == null ? str(req.get("url")) : String.valueOf(result.get("endpoint"));
            java.util.Properties p = props(req);
            String connector = p.getProperty("connector");
            String system = p.getProperty("system");
            // 优先用目录/指纹已判定的结果反推 preferred，避免对数据库/SSH 端口跑 WEB 交互式探针产生噪声
            if (blank(connector)) connector = str(result.get("connector"));
            if (blank(system)) system = str(result.get("verdictSystem"));
            if (blank(system)) system = str(result.get("system"));
            zprobeService.mergeInto(result, endpoint, ZprobeUnifiedService.preferredOf(connector, system));
            return ok(result);
        } catch (Exception e) {
            return fail(e);
        }
    }

    /**
     * 批量只读探测：请求体支持两种写法：
     * <pre>
     *   {"targets":[{"host":"127.0.0.1","port":22}, ...], "props":{"system":"..."}}
     *   {"hosts":"127.0.0.1,192.168.1.1-192.168.1.20", "ports":"22,80,8000-8100"}
     * </pre>
     * 先用短超时 TCP connect 找出开放端点，再逐个走 MUCP 指纹探测。
     */
    @RequestMapping("/probe/batch")
    @ResponseBody
    public String probeBatch(@RequestBody Map<String, Object> req) {
        try {
            return ok(batchProbeService.probe(req));
        } catch (Exception e) {
            return fail(e);
        }
    }

    /**
     * 建连并托管会话：请求体 {@code {"url": "...", "props": {...}}}。
     *
     * <p>返回 sessionId 与能力入口，上层拿 sessionId 调 invoke；凭证只接受引用。</p>
     */
    @RequestMapping("/connect")
    @ResponseBody
    public String connect(@RequestBody Map<String, Object> req) {
        try {
            if (req == null || blank(str(req.get("url")))) {
                return error("缺少 url");
            }
            return ok(mucpService.connect(str(req.get("url")), props(req)));
        } catch (Exception e) {
            return fail(e);
        }
    }

    /**
     * 执行一次能力：请求体 {@code {"sessionId":"...", "capability":"fetchPage",
     * "params":{"url":"..."}}}。
     */
    @RequestMapping("/invoke")
    @ResponseBody
    public String invoke(@RequestBody Map<String, Object> req) {
        try {
            if (req == null) return error("请求体为空");
            String sessionId = str(req.get("sessionId"));
            String capability = str(req.get("capability"));
            if (blank(sessionId)) return error("缺少 sessionId");
            if (blank(capability)) return error("缺少 capability");
            Map<String, String> params = stringMap(req.get("params"));
            return ok(mucpService.invoke(sessionId, capability, params));
        } catch (Exception e) {
            return fail(e);
        }
    }

    /** 活动会话列表（只含引用与元数据）。 */
    @RequestMapping("/sessions")
    @ResponseBody
    public String sessions() {
        try {
            List<Map<String, Object>> list = mucpService.sessions();
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("sessions", list);
            result.put("active", list.size());
            return ok(result);
        } catch (Exception e) {
            return fail(e);
        }
    }

    /** 关闭会话。 */
    @RequestMapping("/close")
    @ResponseBody
    public String close(@RequestBody Map<String, Object> req) {
        try {
            if (req == null || blank(str(req.get("sessionId")))) {
                return error("缺少 sessionId");
            }
            return ok(mucpService.close(str(req.get("sessionId"))));
        } catch (Exception e) {
            return fail(e);
        }
    }

    // ===== 响应封装 =====

    private String ok(Object data) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("success", true);
        result.put("data", data);
        return MucpService.json(result);
    }

    private String fail(Exception e) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("success", false);
        result.put("error", MucpService.errorEnvelope(e));
        return MucpService.json(result);
    }

    private String error(String message) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("success", false);
        result.put("error", message);
        return MucpService.json(result);
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /** 控制面 props：只有约定键进入，业务参数仍然走 URL。 */
    @SuppressWarnings("unchecked")
    private static Properties props(Map<String, Object> req) {
        Properties props = new Properties();
        Object raw = req.get("props");
        if (raw instanceof Map) {
            for (Map.Entry<Object, Object> entry : ((Map<Object, Object>) raw).entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    props.setProperty(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
                }
            }
        }
        return props;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> stringMap(Object raw) {
        Map<String, String> result = new LinkedHashMap<String, String>();
        if (raw instanceof Map) {
            for (Map.Entry<Object, Object> entry : ((Map<Object, Object>) raw).entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    result.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
                }
            }
        }
        return result;
    }
}
