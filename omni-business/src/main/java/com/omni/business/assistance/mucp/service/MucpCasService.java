package com.omni.business.assistance.mucp.service;

import com.omni.framework.ext.mucp.auth.AuthChallenge;
import com.omni.framework.ext.mucp.auth.AuthEngine;
import com.omni.framework.ext.mucp.auth.AuthOutcome;
import com.omni.framework.ext.mucp.auth.Credential;
import com.omni.framework.ext.mucp.auth.FlowOptions;
import com.omni.framework.ext.mucp.auth.Principal;
import com.omni.framework.ext.mucp.auth.SecurityContext;
import com.omni.framework.ext.mucp.auth.cas.Cas20TicketValidator;
import com.omni.framework.ext.mucp.auth.cas.CasAuthFlow;
import com.omni.framework.ext.mucp.auth.cas.CasHttp;
import com.omni.framework.ext.mucp.auth.cas.CasPrincipal;
import com.omni.framework.ext.mucp.auth.cas.InMemoryCookieJar;
import com.omni.framework.ext.mucp.auth.cas.JdkCasHttp;
import com.omni.framework.ext.mucp.auth.cas.NoOpBrowserAdapter;
import com.omni.framework.ext.mucp.auth.cas.RegexFormParser;
import com.omni.framework.ext.mucp.error.MucpException;
import com.omni.framework.ext.mucp.url.MucpUrl;
import com.omni.framework.spring.annotation.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * MUCP CAS 单点登录服务（v2 认证状态机接入）。
 *
 * <p>把 mucp v2 的 {@link CasAuthFlow} 作为多步认证流接入业务层：用 {@link AuthEngine}
 * 门面驱动完整的六步握手（GET login?service → 解析动态字段 → POST 凭证 → 302 ticket →
 * serviceValidate 校验 → GET service?ticket 收业务会话），返回逐步 trace 与
 * {@link SecurityContext} 摘要。</p>
 *
 * <p>两种传输模式：</p>
 * <ul>
 *   <li>{@code verify(...)}：{@link JdkCasHttp} + {@link Cas20TicketValidator} 真实连 CAS Server；</li>
 *   <li>{@code demo(...)}：内置内存假 CAS Server（动态字段每次不同），无需外部依赖即可验证状态机works。</li>
 * </ul>
 */
@Service
public class MucpCasService {

    private static final Logger LOG = LoggerFactory.getLogger(MucpCasService.class);

    private static final String DEMO_USER = "demo";
    private static final String DEMO_PASS = "mucp-demo";
    private static final String DEMO_LOGIN = "http://cas.local/cas/login";
    private static final String DEMO_SERVICE = "http://app.local/app/profile";
    private static final String DEMO_VALIDATE = "http://cas.local/cas/serviceValidate";

    /** demo 模式的一次性 ticket → 用户名（内存）。 */
    private final ConcurrentMap<String, String> demoTickets = new ConcurrentHashMap<String, String>();

    /** 场景元数据：前端从接口读取，避免硬编码协议说明。 */
    public Map<String, Object> describe() {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("protocol", "CAS 2.0 / service ticket");
        body.put("version", "v2.0.0");
        body.put("mode", "pure-http");
        body.put("browserRequired", false);
        body.put("flowId", "cas");
        body.put("steps", Arrays.asList(
                "1 GET login?service → 登录页 + CAS JSESSIONID",
                "2 解析每次都变的隐藏字段 execution / lt",
                "3 POST 用户名密码 + 动态字段 → 302 ?ticket=ST",
                "4 从 Location 提取一次性 ticket",
                "5 serviceValidate 校验 ticket → 用户身份",
                "6 GET service?ticket → 业务 JSESSIONID → 访问成功"));
        body.put("extensionPoints", Arrays.asList(
                "FormParser（登录页解析）", "TicketValidator（票据校验）",
                "CookieJar（按域隔离）", "BrowserAdapter（JS 兜底，默认不启用）"));
        body.put("fields", Arrays.asList(
                "casLoginUrl", "casValidateUrl", "serviceUrl", "username", "password", "captchaField"));
        return body;
    }

    /**
     * 真实 CAS 单点登录：用 JdkCasHttp + Cas20TicketValidator 连用户配置的 CAS Server。
     *
     * @param p casLoginUrl / casValidateUrl / serviceUrl / username / password / captchaField
     */
    public Map<String, Object> verify(Map<String, Object> p) {
        String loginUrl = str(p.get("casLoginUrl"));
        String validateUrl = str(p.get("casValidateUrl"));
        String serviceUrl = str(p.get("serviceUrl"));
        String user = str(p.get("username"));
        String pass = str(p.get("password"));
        String captchaField = trimToNull(p.get("captchaField"));
        if (captchaField == null) captchaField = "captcha";

        if (blank(loginUrl) || blank(validateUrl) || blank(serviceUrl)) {
            return invalid("需要 casLoginUrl / casValidateUrl / serviceUrl 三项 CAS 地址");
        }
        if (blank(user) || blank(pass)) {
            return invalid("需要用户名与密码才能走 CAS 自动化登录");
        }

        CasAuthFlow flow = new CasAuthFlow(
                new RegexFormParser(),
                new Cas20TicketValidator(validateUrl),
                new InMemoryCookieJar(),
                new NoOpBrowserAdapter(),
                new JdkCasHttp(6000),
                captchaField);
        AuthEngine engine = new AuthEngine();
        engine.register(flow);
        return runFlow(engine, "cas", loginUrl, serviceUrl, user, pass, false);
    }

    /**
     * 内置内存假 CAS Server 演示：动态字段每次不同，无需外部 CAS 即可验证六步状态机。
     * demo 传 demo/demo 或留空用演示账号。
     */
    public Map<String, Object> demo(String username, String password, boolean captcha) {
        String user = blank(username) ? DEMO_USER : username.trim();
        String pass = blank(password) ? DEMO_PASS : password;

        // 演示模式自洽：把用户提交的账号密码作为假 CAS 登录页期望的凭证，
        // 这样无论前端预填的默认用户名是什么，都能走通六步（演示的是流程，不是校验真实账号）。
        final ConcurrentMap<String, String> tickets = demoTickets;
        final String loginUser = user;
        final String loginPass = pass;
        CasAuthFlow flow = new CasAuthFlow(
                new RegexFormParser(),
                new Cas20TicketValidator(DEMO_VALIDATE) {
                    @Override
                    public CasPrincipal validate(String ticket, String service) {
                        String u = tickets.get(ticket);
                        if (u == null) return null;
                        Map<String, String> attrs = new LinkedHashMap<String, String>();
                        attrs.put("displayName", "Demo User");
                        return new CasPrincipal(u, attrs, null);
                    }
                },
                new InMemoryCookieJar(),
                new NoOpBrowserAdapter(),
                new FakeCasHttp(tickets, loginUser, loginPass, captcha),
                "captcha");
        AuthEngine engine = new AuthEngine();
        engine.register(flow);
        return runFlow(engine, "cas", DEMO_LOGIN, DEMO_SERVICE, user, pass, captcha);
    }

    /** 驱动 prepared → challenge → verifyDirect，逐步 trace，产出结构化结果。 */
    private Map<String, Object> runFlow(AuthEngine engine, String flowId, String loginUrl,
                                        String serviceUrl, String user, String pass, boolean captcha) {
        long started = System.currentTimeMillis();
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("version", "v2.0.0");
        body.put("flowId", flowId);
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();

        FlowOptions options = FlowOptions.builder()
                .put("loginUrl", loginUrl)
                .put("serviceUrl", serviceUrl)
                .put("captcha", captcha ? "true" : "false")
                .build();
        MucpUrl url = MucpUrl.builder(hostOf(loginUrl), portOf(loginUrl), pathOf(loginUrl)).create();
        Credential credential = new Credential("vault://cas", Credential.Type.PASSWORD, user, pass);
        Principal principal = Principal.of("cas-client", credential);

        try {
            AuthEngine.Prepared prepared = engine.prepared(flowId, url, principal, options);
            trace(steps, "prepare", "生成 attemptId=" + prepared.attemptId() + "，一次性 state");

            AuthChallenge challenge = prepared.challenge;
            trace(steps, "challenge", challenge == null ? "NONE"
                    : challenge.type().name() + (challenge.requiresUser() ? "（需用户参与）" : "（自动化）"));

            AuthOutcome outcome = engine.verifyDirect(flowId, prepared, user, pass);
            if (outcome.kind() == AuthOutcome.Kind.CHALLENGE_AGAIN) {
                trace(steps, "verify", "触发验证码挑战，attempt 挂起待 resume");
                body.put("success", false);
                body.put("challenge", "IMAGE_CAPTCHA");
                body.put("attemptId", prepared.attemptId());
                body.put("hint", "验证码场景需 resume(attemptId, answer) 补答；无验证码时自动完成");
                body.put("trace", steps);
                body.put("elapsedMs", System.currentTimeMillis() - started);
                return body;
            }
            if (!outcome.success()) {
                trace(steps, "verify", "失败：" + outcome.errorCode() + " - " + outcome.message());
                body.put("success", false);
                body.put("error", outcome.errorCode() + ": " + outcome.message());
                body.put("trace", steps);
                body.put("elapsedMs", System.currentTimeMillis() - started);
                return body;
            }

            trace(steps, "verify", "六步握手完成：ticket 校验通过，收到业务 JSESSIONID");
            SecurityContext ctx = outcome.context();
            trace(steps, "SecurityContext", ctx.describe());

            body.put("success", true);
            body.put("data", profileData(ctx));
            body.put("username", ctx.principal().name());
            body.put("contextRef", ctx.contextRef());
            body.put("authScheme", ctx.state().scheme().code());
            body.put("tokenRef", ctx.state().tokenRef());
            body.put("trace", steps);
            body.put("elapsedMs", System.currentTimeMillis() - started);
            return body;
        } catch (MucpException e) {
            LOG.warn("CAS 认证失败: {}", e.getMessage());
            trace(steps, "error", e.getCode() + ": " + e.getMessage());
            body.put("success", false);
            body.put("error", e.getCode() + ": " + e.getMessage());
            body.put("trace", steps);
            body.put("elapsedMs", System.currentTimeMillis() - started);
            return body;
        } catch (Exception e) {
            LOG.warn("CAS 认证异常: {}", e.getMessage());
            trace(steps, "error", brief(e));
            body.put("success", false);
            body.put("error", brief(e));
            body.put("trace", steps);
            body.put("elapsedMs", System.currentTimeMillis() - started);
            return body;
        }
    }

    private Map<String, Object> profileData(SecurityContext ctx) {
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("message", "CAS 单点登录成功，已访问受保护页面");
        data.put("user", ctx.principal().name());
        data.put("displayName", ctx.claims().get("displayName"));
        data.put("page", "GET /app/profile");
        data.put("cookie", "JSESSIONID=******（业务系统会话，已脱敏）");
        return data;
    }

    private static void trace(List<Map<String, Object>> steps, String phase, String detail) {
        Map<String, Object> s = new LinkedHashMap<String, Object>();
        s.put("phase", phase);
        s.put("detail", detail);
        steps.add(s);
    }

    private static Map<String, Object> invalid(String msg) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("success", false);
        body.put("error", msg);
        return body;
    }

    /** 内存假 CAS Server 传输：与 sample 一致，动态字段每次不同。 */
    private static final class FakeCasHttp implements CasHttp {
        private final ConcurrentMap<String, String> tickets;
        private final String loginUser;
        private final String loginPass;
        private final boolean captcha;

        FakeCasHttp(ConcurrentMap<String, String> tickets, String loginUser, String loginPass, boolean captcha) {
            this.tickets = tickets;
            this.loginUser = loginUser;
            this.loginPass = loginPass;
            this.captcha = captcha;
        }

        @Override
        public String id() { return "fake-cas-omni-dev"; }

        @Override
        public Response get(String url, String cookieHeader) {
            if (url.contains("serviceValidate")) {
                return new Response(200, "<cas:authenticationSuccess/>", null, null);
            }
            if (url.contains("/app/profile")) {
                return new Response(200, "{\"ok\":true}", null,
                        Arrays.asList("JSESSIONID=" + UUID.randomUUID().toString() + "; Path=/"));
            }
            String execution = "e" + UUID.randomUUID().toString().substring(0, 8);
            String lt = "LT-" + UUID.randomUUID().toString();
            String html = "<form action='/cas/login' method='POST'>"
                    + "<input type='hidden' name='execution' value='" + execution + "'/>"
                    + "<input type='hidden' name='_eventId' value='submit'/>"
                    + "<input type='hidden' name='lt' value='" + lt + "'/>"
                    + (captcha ? "<img src='/cas/captcha.jpg?lt=" + lt + "' alt='captcha'/>"
                        + "<input type='text' name='captcha'/>" : "")
                    + "</form>";
            return new Response(200, html, null,
                    Arrays.asList("CASTGC=TGT-" + UUID.randomUUID().toString() + "; Path=/cas"));
        }

        @Override
        public Response post(String url, String body, String cookieHeader) {
            String user = formValue(body, "username");
            String pass = formValue(body, "password");
            if (loginUser.equals(user) && loginPass.equals(pass)) {
                String ticket = "ST-" + UUID.randomUUID().toString();
                tickets.put(ticket, user);
                return new Response(302, "", "http://app.local/app/profile?ticket=" + ticket, null);
            }
            String html = "<form action='/cas/login' method='POST'>"
                    + "<input type='hidden' name='execution' value='e" + System.nanoTime() + "'/>"
                    + "<div class='error'>用户名或密码错误</div></form>";
            return new Response(200, html, null, null);
        }
    }

    private static String formValue(String body, String key) {
        if (body == null) return null;
        for (String pair : body.split("&")) {
            if (pair.startsWith(key + "=")) return pair.substring(key.length() + 1);
        }
        return null;
    }

    private static String hostOf(String url) {
        try { return new java.net.URL(url).getHost(); } catch (Exception e) { return "127.0.0.1"; }
    }

    private static int portOf(String url) {
        try {
            java.net.URL u = new java.net.URL(url);
            return u.getPort() > 0 ? u.getPort() : ("https".equals(u.getProtocol()) ? 443 : 80);
        } catch (Exception e) { return 80; }
    }

    private static String pathOf(String url) {
        try {
            String p = new java.net.URL(url).getPath();
            return p == null || p.isEmpty() ? "/" : p;
        } catch (Exception e) { return "/"; }
    }

    private static String str(Object v) { return v == null ? "" : String.valueOf(v).trim(); }
    private static String trimToNull(Object v) {
        String s = str(v);
        return s.isEmpty() ? null : s;
    }
    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }
    private static String brief(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }
}
