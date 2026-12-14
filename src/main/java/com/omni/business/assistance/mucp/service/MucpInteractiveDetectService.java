package com.omni.business.assistance.mucp.service;

import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.framework.crawler.LoginHelper;
import com.omni.framework.crawler.LoginSpec;
import com.omni.framework.crawler.SessionState;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import com.omni.framework.spring.annotation.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 交互式智能探测：在只读指纹探测之外，按用户在弹窗里填写的信息真正访问目标站点，
 * 探测首页地址、登录接口，并在有账号密码时尝试登录以验证授权方式。
 *
 * <p>设计要点：
 * <ul>
 *   <li>只在调用方显式开启（interactive=true）时执行网络访问；关闭时返回空结果，链路与原只读探测一致。</li>
 *   <li>每一步都标注来源（config=用户填写 / probe=探测得出 / catalog=目录默认）与可信度，
 *       失败时给出缺什么（missing），不臆造字段。</li>
 *   <li>复用网站分析/页面分析的同源能力（HttpClient + Jsoup + LoginHelper），不新造爬虫。</li>
 * </ul>
 */
@Service
public class MucpInteractiveDetectService {

    private static final Logger LOG = LoggerFactory.getLogger(MucpInteractiveDetectService.class);

    private static final String SRC_CONFIG = "config";
    private static final String SRC_PROBE = "probe";
    private static final String SRC_CATALOG = "catalog";
    private static final String SRC_DERIVED = "derived";
    private static final String SRC_CROSS = "cross"; // 填写 × 探测交叉验证一致

    /** HTTP 探测统一超时，避免弹窗卡死。 */
    private static final int CONNECT_SEC = 4;
    private static final int READ_SEC = 6;

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36";

    /**
     * 交互探测主入口。
     *
     * @param c          弹窗当前填写的 WEB 连接器字段
     * @param catalogAuth 指纹/目录阶段推断出的授权类型（作为对比基线，可被探测结果覆盖）
     * @param enabled    是否交互探测（前端"是否交互"勾选框，默认 true）
     */
    public Map<String, Object> detect(WebConnector c, String catalogAuth, boolean enabled) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("enabled", enabled);
        if (!enabled) {
            out.put("summary", "未开启交互探测，结果仅来自只读指纹与目录配置。");
            out.put("steps", new ArrayList<Map<String, Object>>());
            out.put("findings", new LinkedHashMap<String, Object>());
            out.put("loginAttempt", new LinkedHashMap<String, Object>());
            out.put("confidence", null);
            out.put("missing", new ArrayList<String>());
            return out;
        }

        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        Map<String, Object> findings = new LinkedHashMap<String, Object>();
        List<String> missing = new ArrayList<String>();

        String home = firstNonBlank(c.homeUrl, baseUrl(c));
        String login = firstNonBlank(c.loginUrl, "");
        String host = firstNonBlank(c.ip, c.address, "127.0.0.1");
        int port = c.port > 0 ? c.port : 80;

        // ---------- 步骤 1：首页探测 ----------
        HttpResult homeResp = null;
        String finalHome = home;
        String httpAuth = null;
        if (blank(home)) {
            step(steps, "首页探测", "skip", SRC_CONFIG, 0,
                    "未提供首页地址，且无法从主机/端口拼出可用地址", "");
            missing.add("缺少首页地址：请填写首页地址（homeUrl），或填写可解析的主机与端口。");
        } else {
            homeResp = httpGet(home, false);
            if (homeResp.ok) {
                finalHome = blank(homeResp.finalUrl) ? home : homeResp.finalUrl;
                httpAuth = homeResp.wwwAuthenticate;
                step(steps, "首页探测", "ok", SRC_PROBE, 92,
                        "HTTP " + homeResp.status + "，最终地址 " + finalHome
                                + (blank(homeResp.title) ? "" : "，标题“" + abbrev(homeResp.title, 40) + "”"),
                        finalHome);
                // 首页地址来源：用户填了就是 config（未改），被重定向改写则标注 probe
                findings.put("homeUrl", finding(
                        blank(c.homeUrl) ? baseUrl(c) : c.homeUrl,
                        blank(c.homeUrl) ? SRC_DERIVED : SRC_CONFIG,
                        blank(c.homeUrl) ? 60 : 100,
                        blank(c.homeUrl) ? "由主机:端口推导，未验证" : "来自弹窗填写"));
                if (!home.equalsIgnoreCase(finalHome)) {
                    findings.put("homeUrlFinal", finding(finalHome, SRC_PROBE, 92, "跟随重定向后的最终首页"));
                }
            } else {
                step(steps, "首页探测", "fail", SRC_PROBE, 0, homeResp.error, "");
                findings.put("homeUrl", finding(home, SRC_CONFIG, 100, "来自填写，但探测未能访问"));
                missing.add("首页地址不可访问（" + abbrev(homeResp.error, 90) + "）：请检查地址、协议(http/https)、主机与端口。");
            }
        }

        // ---------- 步骤 2：登录接口探测（填写值 × 页面探测 交叉验证） ----------
        // 关键：即使弹窗填了登录地址，也不能直接 100% 采信；只要首页可访问就做页面分析，
        // 再用探测结果去印证/推翻填写值。填写与探测一致才给高可信度，冲突则下调并列出分歧。
        PageFacts page = new PageFacts();
        String filledLogin = firstNonBlank(c.loginUrl, "");
        login = filledLogin;
        String loginSource = SRC_CONFIG;
        int loginConfidence = 0;
        String loginEvidence = "";
        // 本次登录测试实际采用哪个地址、与填写值的关系，随结果返回给前端「说明情况」
        String loginFilledNote = "";

        if (homeResp != null && homeResp.ok && !blank(homeResp.body)) {
            page = analyzePage(homeResp.body, finalHome);
        }

        String probedLogin = blank(page.loginUrl) ? "" : page.loginUrl;
        if (!blank(filledLogin) && !blank(probedLogin)) {
            // 两边都有：交叉验证
            if (sameLogin(filledLogin, probedLogin)) {
                login = filledLogin;
                loginSource = SRC_CROSS;
                loginConfidence = 96;
                loginEvidence = "填写地址与页面探测一致（" + login + "），互相印证；探测来源：" + page.loginEvidence;
                step(steps, "登录接口探测", "ok", SRC_CROSS, loginConfidence,
                        loginEvidence + (blank(page.usernameField) ? "" : "；用户名字段 " + page.usernameField
                                + "，密码字段 " + (blank(page.passwordField) ? "?" : page.passwordField)),
                        login);
            } else {
                // 填写与探测冲突：以探测为准。填写的地址不一定对，探测到的 JS 真实交互接口
                // （fetch/apiUrl 调用）才是浏览器实际提交的接口，登录测试一律用它。
                // 仅当探测来源可靠（JS 调用或明确的 <form action>）时才覆盖填写值；
                // 若只是「表单无 action 回退当前页」，探测本身不可靠，才退回填写值。
                if (page.loginFromJs || !page.noAction) {
                    int probeConf = page.loginFromJs ? 90 : (page.formFound ? 88 : 70);
                    login = probedLogin;
                    loginSource = SRC_PROBE;
                    loginConfidence = probeConf;
                    loginEvidence = "填写地址 " + filledLogin + " 与探测 " + probedLogin
                            + " 不一致，登录测试以探测地址为准（" + page.loginEvidence + "）";
                    step(steps, "登录接口探测", "warn", SRC_PROBE, loginConfidence, loginEvidence, login);
                    findings.put("loginUrlFilled", finding(filledLogin, SRC_CONFIG, 100,
                            "弹窗填写，与探测不一致，未被采用"));
                    loginFilledNote = "登录接口填写值 " + filledLogin + " 与探测值 " + probedLogin
                            + " 不一致；按「以探测为准」采用探测地址进行登录测试。";
                    missing.add(loginFilledNote);
                } else {
                    login = filledLogin;
                    loginSource = SRC_CONFIG;
                    loginConfidence = 55;
                    loginEvidence = "填写地址 " + filledLogin + " 与页面探测 " + probedLogin
                            + " 不一致，且探测来源为表单无 action 回退（不可靠），暂用填写值";
                    step(steps, "登录接口探测", "warn", SRC_CONFIG, loginConfidence, loginEvidence, login);
                    findings.put("loginUrlProbed", finding(probedLogin, SRC_PROBE, 60,
                            "表单无 action 回退当前页，来源不可靠，未采用"));
                    loginFilledNote = "探测到 " + probedLogin + " 但来源不可靠（表单无 action 回退），"
                            + "暂用填写地址 " + filledLogin + "；请核对填写地址。";
                    missing.add("登录接口填写值与页面探测不一致：" + filledLogin + " vs " + probedLogin
                            + "，探测来源不可靠，已用填写值，请核对。");
                }
            }
        } else if (!blank(filledLogin)) {
            // 只有填写值：不能 100% 采信，下调并说明未经探测验证
            login = filledLogin;
            loginSource = SRC_CONFIG;
            loginConfidence = 60;
            loginEvidence = "仅来自弹窗填写，页面分析未发现登录表单/链接，未能交叉验证";
            step(steps, "登录接口探测", "warn", SRC_CONFIG, loginConfidence,
                    loginEvidence + "：" + login, login);
            loginFilledNote = "页面未探测到可信登录接口，本次登录测试使用填写地址 " + filledLogin
                    + "（未经交叉验证）；若登录失败请核对首页地址与登录接口。";
            missing.add("登录接口仅来自填写（" + filledLogin
                    + "），页面未能验证；请确认首页可访问且含登录表单，或核对填写地址。");
        } else if (!blank(probedLogin)) {
            // 只有探测值：JS 真实交互接口 > 表单 action > 链接/回退
            login = probedLogin;
            loginSource = SRC_PROBE;
            if (page.loginFromJs) {
                loginConfidence = 90;
                loginEvidence = "从页面 JS 真实交互调用提取：" + login;
            } else if (page.noAction) {
                loginConfidence = 60;
                loginEvidence = "表单无 action 且 JS 未找到真实接口，回退当前页地址（不可靠）：" + login;
            } else if (page.formFound) {
                loginConfidence = 88;
                loginEvidence = "HTML 登录表单 action：" + login;
            } else {
                loginConfidence = 70;
                loginEvidence = "页面疑似登录链接：" + login;
            }
            step(steps, "登录接口探测", "ok", SRC_PROBE, loginConfidence,
                    loginEvidence + (blank(page.usernameField) ? "" : "；用户名字段 " + page.usernameField
                    + "，密码字段 " + (blank(page.passwordField) ? "?" : page.passwordField)),
                    login);
        } else {
            // 两边都没有
            if (homeResp == null || !homeResp.ok) {
                step(steps, "登录接口探测", "skip", SRC_PROBE, 0,
                        "首页不可访问，无法做页面分析提取登录接口", "");
                missing.add("缺少登录接口：首页不可访问，无法分析页面，请手动填写登录地址。");
            } else {
                step(steps, "登录接口探测", "fail", SRC_PROBE, 0,
                        "已分析首页 HTML，未发现登录表单或登录链接（form=0，登录链接=0）", "");
                missing.add("未发现登录接口：请在弹窗填写登录地址，或确认首页包含 <form> 登录表单。");
            }
        }

        if (!blank(login)) {
            findings.put("loginUrl", finding(login, loginSource, loginConfidence, loginEvidence));
        }
        if (!blank(page.usernameField)) {
            findings.put("usernameField", finding(page.usernameField,
                    blank(c.usernameField) ? SRC_PROBE : SRC_CONFIG,
                    blank(c.usernameField) ? 85 : 100,
                    blank(c.usernameField) ? "页面表单 input 名称" : "来自填写"));
        }
        if (!blank(page.passwordField)) {
            findings.put("passwordField", finding(page.passwordField,
                    blank(c.passwordField) ? SRC_PROBE : SRC_CONFIG,
                    blank(c.passwordField) ? 85 : 100,
                    blank(c.passwordField) ? "页面表单 input 名称" : "来自填写"));
        }

        // ---------- 步骤 3：授权方式探测 ----------
        Map<String, Object> authFinding = detectAuth(c, homeResp, httpAuth, page, login, catalogAuth, steps, findings, missing);
        String authValue = str(authFinding.get("value"));
        String authSource = str(authFinding.get("source"));
        int authConf = authFinding.get("confidence") instanceof Number
                ? ((Number) authFinding.get("confidence")).intValue() : 0;
        findings.put("authStrategy", authFinding);

        // ---------- 步骤 4：登录尝试（有账号密码 + 登录接口才做） ----------
        Map<String, Object> loginAttempt = new LinkedHashMap<String, Object>();
        boolean hasUser = !blank(c.loginUsername);
        boolean hasPass = !blank(c.plainLoginPassword());
        if (hasUser && hasPass && !blank(login)) {
            loginAttempt = tryLogin(c, login, loginSource, loginFilledNote, home, page,
                    steps, findings, missing, authValue, authSource, authConf);
        } else {
            loginAttempt.put("attempted", false);
            String why = !hasUser || !hasPass ? "未提供用户名或密码" : "缺少登录接口";
            loginAttempt.put("result", "skip");
            loginAttempt.put("detail", why + "，未进行登录尝试");
            step(steps, "登录尝试", "skip", SRC_CONFIG, 0, why + "，跳过登录验证", "");
            missing.add("无法进行登录尝试：" + why
                    + "。填写用户名与密码后，可交互验证表单/Cookie 类授权方式。");
        }
        out.put("loginAttempt", loginAttempt);

        // ---------- 综合可信度 ----------
        int conf = confidence(findings);
        out.put("confidence", conf);

        // ---------- 摘要 ----------
        StringBuilder sb = new StringBuilder();
        sb.append("交互探测完成：首页 ")
                .append(homeResp != null && homeResp.ok ? "可访问" : (homeResp == null ? "未提供" : "不可访问"))
                .append("；登录接口 ").append(blank(login) ? "未发现" : login)
                .append("（").append(sourceLabel(loginSource)).append(" ")
                .append(loginConfidence).append("%）")
                .append("；授权方式 ").append(blank(authValue) ? "未识别" : authValue)
                .append("（").append(sourceLabel(authSource)).append("）")
                .append("。综合可信度 ").append(conf).append("%");
        if (!missing.isEmpty()) sb.append("。仍有 ").append(missing.size()).append(" 项缺失，详见下方说明。");
        out.put("summary", sb.toString());
        out.put("steps", steps);
        out.put("findings", findings);
        out.put("missing", missing);
        return out;
    }

    /** 授权方式探测：HTTP 挑战头 > API Key/Bearer 头 > 登录成功反推 > 目录基线 > 匿名。 */
    private Map<String, Object> detectAuth(WebConnector c, HttpResult homeResp, String httpAuth,
                                           PageFacts page, String login, String catalogAuth,
                                           List<Map<String, Object>> steps,
                                           Map<String, Object> findings, List<String> missing) {
        // 1) HTTP Basic 挑战
        if (!blank(httpAuth) && httpAuth.toLowerCase(Locale.ROOT).startsWith("basic")) {
            step(steps, "授权方式探测", "ok", SRC_PROBE, 95,
                    "服务端返回 WWW-Authenticate: " + abbrev(httpAuth, 50) + " → 判定 basic", "");
            return finding("basic", SRC_PROBE, 95, "HTTP 401 挑战头 Basic");
        }
        // 2) 显式填写 API Key / Bearer
        String keyName = firstNonBlank(c.keyName);
        if (!blank(c.key) && !blank(keyName)) {
            if ("authorization".equalsIgnoreCase(keyName) && blank(c.keyPrefix)) {
                step(steps, "授权方式探测", "ok", SRC_CONFIG, 90,
                        "填写了 Authorization 头且无前缀 → token-header", "");
                return finding("token-header", SRC_CONFIG, 90, "头 " + keyName + " 直传 Token");
            }
            step(steps, "授权方式探测", "ok", SRC_CONFIG, 90,
                    "填写了请求头 " + keyName + " → api-key", "");
            return finding("api-key", SRC_CONFIG, 90, "头 " + keyName + " 传 API Key");
        }
        // 3) 目录/指纹基线（无网络证据时保留，标注来源）
        if (!blank(catalogAuth) && !"none".equalsIgnoreCase(catalogAuth)) {
            step(steps, "授权方式探测", "ok", SRC_CATALOG, 55,
                    "未取得更强证据，沿用指纹/目录推断：" + catalogAuth, "");
            return finding(catalogAuth, SRC_CATALOG, 55, "来自 MUCP 探测器/目录");
        }
        // 4) 匿名可访问
        if (homeResp != null && homeResp.ok && homeResp.status == 200 && !page.formFound) {
            step(steps, "授权方式探测", "ok", SRC_PROBE, 80,
                    "首页 HTTP 200 且无登录表单 → 判定 none（匿名可访问）", "");
            return finding("none", SRC_PROBE, 80, "匿名访问成功，无认证挑战");
        }
        // 5) 兜底：登录表单存在但无凭证验证
        if (page.formFound) {
            step(steps, "授权方式探测", "warn", SRC_DERIVED, 60,
                    "发现登录表单但未完成登录验证，暂按 form-cookie 推断", "");
            return finding("form-cookie", SRC_DERIVED, 60, "页面表单推断，未经登录验证");
        }
        step(steps, "授权方式探测", "fail", SRC_PROBE, 0,
                "无挑战头、无 API Key、无登录表单，且目录未给出授权类型", "");
        missing.add("未能识别授权方式：请填写授权策略、登录地址或请求头信息。");
        return finding("", SRC_DERIVED, 0, "无可用证据");
    }

    /** 有账号密码时尝试登录，用真实结果校验/纠正授权方式。 */
    private Map<String, Object> tryLogin(WebConnector c, String login, String loginSource, String loginFilledNote,
                                         String verifyHome, PageFacts page,
                                         List<Map<String, Object>> steps,
                                         Map<String, Object> findings, List<String> missing,
                                         String authValue, String authSource, int authConf) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("attempted", true);
        out.put("url", login);
        // 说明本次登录测试用的地址来源：探测/填写/互证，以及填写值与探测值的关系
        out.put("urlSource", sourceLabel(loginSource).equals("未知") ? loginSource : sourceLabel(loginSource));
        out.put("urlNote", blank(loginFilledNote) ? ("本次登录测试使用" + sourceLabel(loginSource)
                + "的登录接口 " + login + "。") : loginFilledNote);

        LoginSpec spec = new LoginSpec();
        spec.url = login;
        spec.username = c.loginUsername;
        spec.password = c.plainLoginPassword();
        spec.tokenField = firstNonBlank(c.tokenField, "token");
        spec.tokenName = firstNonBlank(c.keyName, "Authorization");
        spec.timeoutSeconds = READ_SEC;
        // 交互探测必须校验业务成功标志：HTTP 200 + success:false 不算登录成功
        spec.businessSuccessField = "success";
        // 真实接口验证：登录后用拿到的会话请求一个「未登录会跳登录页、登录后能进」的受保护地址。
        // 关键：不能用登录页本身做验证（它永远返回登录页，没有区分度）。优先用首页的 context 根
        // （如 /omni/login/index.html → /omni/），其次退回站点根 /；这样未登录 302→login、登录后 2xx。
        String verifyTarget = contextRoot(verifyHome);
        if (blank(verifyTarget)) verifyTarget = contextRoot(baseUrl(c));
        if (!blank(verifyTarget)) {
            spec.verifyUrl = verifyTarget;
            spec.verifyMethod = "GET";
            spec.verifyExpectAuthenticated = false; // 只要求 HTTP 2xx 且未跳回登录页
        }
        // 从 JS 探测出的真实接口通常是 JSON fetch；表单 action 且为 urlencoded 才用 form
        spec.type = (!page.loginFromJs && page.formFound && "form".equalsIgnoreCase(page.formMethod))
                ? "form" : "json";

        String loginOrigin = page.loginFromJs
                ? "登录接口来自页面 JS 真实交互调用" : "登录接口来自" + (page.noAction ? "表单回退" : "页面分析");
        try {
            SessionState st = LoginHelper.login(spec);
            out.put("result", st.loggedIn ? "success" : "fail");
            out.put("detail", st.message);
            out.put("extractFrom", page.loginFromJs ? "js" : (page.noAction ? "fallback" : "form"));
            out.put("businessChecked", true);
            out.put("authMode", nullToEmpty(st.authMode));
            out.put("cookies", st.cookies.size());
            out.put("hasToken", st.hasToken());
            // 真实接口验证结果
            out.put("verifyAttempted", st.verifyAttempted);
            out.put("verifyUrl", nullToEmpty(st.verifyUrl));
            out.put("verifyStatus", st.verifyStatus);
            out.put("verifyPassed", st.verifyPassed);
            out.put("verifyDetail", nullToEmpty(st.verifyDetail));

            if (st.loggedIn) {
                // 登录成功：有 token 走 token-header，否则 form-cookie；用探测结果纠正授权方式
                String verified = st.hasToken() ? "token-header" : (st.cookies.isEmpty() ? "" : "form-cookie");
                String evidence = "登录接口业务成功（HTTP 2xx + success=true）";
                if (st.hasToken()) evidence += "，响应含 token";
                if (!st.cookies.isEmpty()) evidence += "，Cookie " + st.cookies.size() + " 个";
                if (st.verifyAttempted) evidence += "；" + st.verifyDetail;
                if (!blank(verified)) {
                    String detail = "真实登录成功：" + evidence + "；" + loginOrigin + " " + login;
                    step(steps, "登录+真实接口验证", "ok", SRC_PROBE, 96, detail, login);
                    findings.put("authStrategy", finding(verified, SRC_PROBE, 96, "真实登录验证：" + detail));
                    if (!verified.equalsIgnoreCase(authValue)) {
                        missing.add("授权方式已由真实登录从 " + (blank(authValue) ? "未识别" : authValue)
                                + " 纠正为 " + verified + "（原来源 " + sourceLabel(authSource)
                                + "，可信度 " + authConf + "%）。");
                    }
                } else {
                    // 登录接口返回成功且真实接口也通过了，但没识别出凭证种类（匿名可访问的站点）
                    String detail = "登录接口业务成功且真实接口可访问，但未获得 Cookie/Token：" + evidence;
                    step(steps, "登录+真实接口验证", "warn", SRC_PROBE, 70, detail, login);
                    missing.add("登录接口返回成功、真实接口也可访问，但未获得 Cookie 或 Token（可能是无需登录的匿名接口或凭据在别处传递），无法确认授权方式。");
                }
            } else {
                step(steps, "登录+真实接口验证", "fail", SRC_PROBE, 0, st.message, login);
                missing.add("真实登录验证失败：" + abbrev(st.message, 120)
                        + "。可能原因：账号密码错误、授权方式不符、登录接口探测不准、或登录接口需要浏览器渲染/验证码。");
            }
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            LOG.warn("交互探测登录尝试失败: {}", msg);
            out.put("attempted", true);
            out.put("result", "fail");
            out.put("detail", msg);
            step(steps, "登录+真实接口验证", "fail", SRC_PROBE, 0, "登录异常：" + abbrev(msg, 100), login);
            missing.add("登录尝试异常：" + abbrev(msg, 100) + "。");
        }
        return out;
    }

    /**
     * 页面分析：从首页 HTML 提取登录表单 / 登录链接与字段名，
     * 并进一步抓取页面引用的 JS，从 fetch/apiUrl('/auth/api/login') 这类真实交互调用里提取登录接口。
     * JS 里发现的接口优先于「表单无 action 回退当前页」，因为它才是浏览器真实提交的接口。
     */
    private PageFacts analyzePage(String html, String baseUrl) {
        PageFacts p = new PageFacts();
        Document doc = null;
        try {
            doc = Jsoup.parse(html, blank(baseUrl) ? "http://localhost/" : baseUrl);
            // 1) 含 password 输入框的表单
            Elements forms = doc.select("form");
            for (Element form : forms) {
                Elements pw = form.select("input[type=password]");
                if (pw.isEmpty()) continue;
                String action = form.absUrl("action");
                if (blank(action)) action = form.attr("action");
                String method = form.attr("method");
                p.formFound = true;
                p.formMethod = blank(method) ? "post" : method;
                p.usernameField = firstInputName(form, "input[name~=(?i)(user|account|email|login|username|uname)]",
                        "input[type=text],input[type=email],input[name]");
                p.passwordField = firstNonBlank(pw.first().attr("name"), pw.first().attr("id"));
                p.loginUrl = absolute(action, baseUrl);
                if (blank(p.loginUrl)) p.noAction = true; // 表单无 action，等待 JS 探测确认真实接口
                break;
            }
            // 2) 没有密码表单，找疑似登录链接
            if (blank(p.loginUrl)) {
                Elements links = doc.select("a[href]");
                for (Element a : links) {
                    String href = a.attr("href");
                    if (blank(href)) continue;
                    if (looksLikeLogin(href) || looksLikeLogin(a.text())) {
                        p.loginUrl = absolute(a.absUrl("href"), baseUrl);
                        p.formFound = false;
                        p.loginEvidence = "页面登录链接 <a href>";
                        break;
                    }
                }
            }
        } catch (Exception e) {
            LOG.warn("交互探测页面分析失败: {}", e.getMessage());
        }

        // 3) 关键：抓取页面引用的 JS，从真实 fetch/apiUrl 调用里提取登录接口。
        //    取到后覆盖表单回退值（含 noAction 的当前页地址），因为 JS 调用才是浏览器实际提交的接口。
        if (doc != null && !blank(baseUrl)) {
            String jsLogin = discoverLoginFromScripts(doc, baseUrl);
            if (!blank(jsLogin)) {
                p.loginUrl = jsLogin;
                p.loginFromJs = true;
                p.noAction = false;
                p.formFound = true; // JS fetch 登录通常发 JSON，登录尝试仍按需要先探测
                p.loginEvidence = "页面 JS fetch/apiUrl 调用（真实交互登录接口）";
            }
        }
        if (blank(p.loginUrl) && p.noAction) {
            // JS 也没找到真实接口，才回退当前页地址，并明确标注不可靠
            p.loginUrl = blank(baseUrl) ? "" : baseUrl;
        }
        if (blank(p.loginEvidence)) {
            p.loginEvidence = p.loginFromJs ? "页面 JS" : (p.formFound ? "HTML <form action>" : "链接/回退");
        }
        return p;
    }

    /**
     * 抓取 HTML 引用的同源 JS，从 JS 源码中提取登录接口路径（真实交互调用）。
     * 支持：fetch(apiUrl('/auth/api/login'))、apiUrl("/login")、url:'/xxx/login'、axios.post('/login') 等，
     * 以及 apiUrl 定义的 contextPath 拼接。返回可访问的绝对 URL，取不到返回空串。
     */
    private String discoverLoginFromScripts(Document doc, String baseUrl) {
        Elements scripts = doc.select("script[src]");
        if (scripts.isEmpty()) return "";
        java.net.URI base;
        try { base = java.net.URI.create(baseUrl); } catch (Exception e) { return ""; }
        String origin = base.getScheme() + "://" + base.getAuthority();
        // apiUrl = CONTEXT_PATH + path；CONTEXT_PATH 取首页 path 第一段（如 /omni）
        String contextPath = "";
        String bp = base.getPath() == null ? "" : base.getPath();
        String[] segs = bp.split("/");
        if (segs.length > 1 && !segs[1].isEmpty()) contextPath = "/" + segs[1];

        int checked = 0;
        for (Element s : scripts) {
            if (checked++ >= 8) break; // 最多查 8 个脚本，避免探测过慢
            String src = s.attr("src");
            if (blank(src)) continue;
            String scriptUrl = absolute(src, baseUrl);
            // 只抓同源脚本
            if (!scriptUrl.startsWith(origin)) continue;
            HttpResult js = httpGet(scriptUrl, true);
            if (!js.ok || blank(js.body)) continue;
            String found = extractLoginPathFromJs(js.body);
            if (blank(found)) continue;
            // 归一化：去掉 apiUrl(...) 包装后，拼 contextPath
            String path = found.trim();
            if (path.startsWith("http://") || path.startsWith("https://")) return path;
            if (!path.startsWith("/")) path = "/" + path;
            // apiUrl 语义：contextPath + path；若 path 已含 contextPath 则不重复加
            String full;
            if (!blank(contextPath) && path.startsWith(contextPath + "/")) full = origin + path;
            else full = origin + contextPath + path;
            LOG.info("交互探测 JS 登录接口：脚本 {} → {}", scriptUrl, full);
            return full;
        }
        return "";
    }

    /** 从 JS 源码里提取含 login/signin/auth 等关键字的请求路径。 */
    private static String extractLoginPathFromJs(String js) {
        if (blank(js)) return "";
        // 形如：fetch(apiUrl('/auth/api/login'))、apiUrl("/login")、url:'/api/login'、post("/login")
        String[] patterns = {
            "apiUrl\\s*\\(\\s*['\"]([^'\"]+)['\"]\\s*\\)",
            "fetch\\s*\\(\\s*['\"]([^'\"]+)['\"]",
            "(?:url|action|path|endpoint)\\s*[:=]\\s*['\"]([^'\"]+)['\"]",
            "(?:post|get|request)\\s*\\(\\s*['\"]([^'\"]+)['\"]"
        };
        for (String regex : patterns) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(js);
            while (m.find()) {
                String candidate = m.group(1).trim();
                if (blank(candidate)) continue;
                String low = candidate.toLowerCase(Locale.ROOT);
                if ((low.contains("login") || low.contains("signin") || low.contains("sign-in")
                        || low.contains("logon")) && !low.endsWith(".js") && !low.endsWith(".html")) {
                    return candidate;
                }
            }
        }
        return "";
    }

    private static boolean looksLikeLogin(String s) {
        if (blank(s)) return false;
        String v = s.toLowerCase(Locale.ROOT);
        return v.contains("login") || v.contains("signin") || v.contains("sign-in")
                || v.contains("logon") || v.contains("/auth") || v.contains("登录")
                || v.contains("登錄");
    }

    private static String firstInputName(Element form, String prefer, String fallback) {
        try {
            Elements e = form.select(prefer);
            if (!e.isEmpty() && !blank(e.first().attr("name"))) return e.first().attr("name");
            Elements f = form.select(fallback);
            for (Element el : f) {
                String n = el.attr("name");
                if (!blank(n) && !"password".equalsIgnoreCase(n)) return n;
            }
        } catch (Exception ignore) {
        }
        return "username";
    }

    private static String absolute(String url, String base) {
        if (blank(url)) return "";
        String u = url.trim();
        if (u.startsWith("http://") || u.startsWith("https://")) return u;
        try {
            URI b = URI.create(blank(base) ? "http://localhost/" : base);
            return b.resolve(u).toString();
        } catch (Exception e) {
            if (u.startsWith("/")) {
                try {
                    URI b = URI.create(blank(base) ? "http://localhost" : base);
                    return b.getScheme() + "://" + b.getAuthority() + u;
                } catch (Exception ignore) {
                }
            }
            return u;
        }
    }

    /** 轻量 GET：跟随重定向，记录状态码/最终 URL/标题/挑战头/正文（截断）。 */
    private HttpResult httpGet(String url, boolean withBody) {
        HttpResult r = new HttpResult();
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(CONNECT_SEC))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(READ_SEC))
                    .header("User-Agent", UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                    .GET().build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            r.status = resp.statusCode();
            r.finalUrl = resp.uri() == null ? url : resp.uri().toString();
            r.wwwAuthenticate = firstHeader(resp, "WWW-Authenticate");
            String body = resp.body() == null ? "" : resp.body();
            r.ok = r.status / 100 == 2 || r.status / 100 == 3 || r.status == 401 || r.status == 403;
            if (withBody || r.ok) {
                r.body = body.length() > 800000 ? body.substring(0, 800000) : body;
            }
            try {
                r.title = Jsoup.parse(body).title();
            } catch (Exception ignore) {
            }
            if (r.status == 401 && blank(r.wwwAuthenticate)) {
                r.error = "HTTP 401（无 WWW-Authenticate 挑战头）";
            }
        } catch (Exception e) {
            r.ok = false;
            r.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        return r;
    }

    private static String firstHeader(HttpResponse<String> resp, String name) {
        try {
            List<String> v = resp.headers().allValues(name);
            return v == null || v.isEmpty() ? "" : v.get(0);
        } catch (Exception e) {
            return "";
        }
    }

    // ===== 小工具 =====

    private void step(List<Map<String, Object>> steps, String name, String status,
                      String source, int confidence, String detail, String value) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("name", name);
        m.put("status", status);
        m.put("source", source);
        m.put("confidence", confidence);
        m.put("detail", detail);
        m.put("value", value);
        steps.add(m);
    }

    private Map<String, Object> finding(String value, String source, int confidence, String evidence) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("value", value);
        m.put("source", source);
        m.put("confidence", confidence);
        m.put("evidence", evidence);
        return m;
    }

    private static int confidence(Map<String, Object> findings) {
        // 对关键字段（首页/登录接口/授权方式）做加权平均；来源 config 记满分但仅表示"已确定"，不代表已验证
        int sum = 0;
        int n = 0;
        String[] keys = {"homeUrl", "loginUrl", "authStrategy"};
        for (String k : keys) {
            Object o = findings.get(k);
            if (o instanceof Map) {
                Object c = ((Map<?, ?>) o).get("confidence");
                if (c instanceof Number) { sum += ((Number) c).intValue(); n++; }
            }
        }
        return n == 0 ? 0 : Math.round(sum / (float) n);
    }

    private static String sourceLabel(String source) {
        if (SRC_CONFIG.equals(source)) return "配置/填写";
        if (SRC_PROBE.equals(source)) return "探测";
        if (SRC_CATALOG.equals(source)) return "目录默认";
        if (SRC_DERIVED.equals(source)) return "推断";
        if (SRC_CROSS.equals(source)) return "填写×探测互证";
        return "未知";
    }

    /**
     * 判断弹窗填写的登录地址与页面探测的登录地址是否指向同一接口。
     * 比较归一化后的 path（去 query/hash、去末尾斜杠、忽略大小写），
     * 相对路径（/login）与绝对 URL（http://host/login）视为一致。
     */
    private static boolean sameLogin(String a, String b) {
        String pa = loginPath(a);
        String pb = loginPath(b);
        if (pa.isEmpty() || pb.isEmpty()) return false;
        if (pa.equalsIgnoreCase(pb)) return true;
        // 相对路径匹配绝对 URL 的结尾（/login 对 http://host/app/login）
        return pb.toLowerCase(Locale.ROOT).endsWith("/" + pa.toLowerCase(Locale.ROOT).replaceFirst("^/", ""));
    }

    private static String loginPath(String raw) {
        if (blank(raw)) return "";
        String s = raw.trim();
        try {
            if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://placeholder/" + s.replaceFirst("^/", "");
            URI u = URI.create(s);
            String path = u.getPath();
            if (blank(path)) return "";
            while (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
            return path;
        } catch (Exception e) {
            String p = s.split("[?#]")[0];
            while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
            return p;
        }
    }

    /** 取 URL 的 context 根：scheme://host:port/首段路径/。用于构造「未登录跳登录页」的验证地址。 */
    private static String contextRoot(String url) {
        if (blank(url)) return "";
        String s = url.trim();
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://" + s;
        try {
            URI u = URI.create(s);
            String scheme = u.getScheme();
            String host = u.getHost();
            if (blank(host)) return "";
            int port = u.getPort() > 0 ? u.getPort() : ("https".equalsIgnoreCase(scheme) ? 443 : 80);
            String path = u.getPath() == null ? "" : u.getPath();
            String[] segs = path.split("/");
            String ctx = "";
            for (String seg : segs) {
                if (!seg.trim().isEmpty()) { ctx = seg; break; }
            }
            // 首段若是明显的文件/登录页，则退到站点根
            if (!blank(ctx) && (ctx.toLowerCase().contains(".") || looksLikeLogin(ctx))) ctx = "";
            return scheme + "://" + host + ":" + port + "/" + (blank(ctx) ? "" : ctx + "/");
        } catch (Exception e) {
            return "";
        }
    }

    private static String baseUrl(WebConnector c) {
        String b = firstNonBlank(c.homeUrl, c.address, c.baseUrl());
        if (blank(b)) return "";
        String s = b.trim();
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://" + s;
        try {
            URI u = URI.create(s);
            String host = blank(c.ip) ? u.getHost() : c.ip;
            int port = c.port > 0 ? c.port : (u.getPort() > 0 ? u.getPort() : ("https".equalsIgnoreCase(u.getScheme()) ? 443 : 80));
            if (blank(host)) return s;
            return u.getScheme() + "://" + host + ":" + port + "/";
        } catch (Exception e) {
            return s;
        }
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }

    private static String abbrev(String s, int max) {
        if (blank(s)) return "";
        String v = s.replaceAll("\\s+", " ").trim();
        return v.length() <= max ? v : v.substring(0, max) + "…";
    }

    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }
    private static String nullToEmpty(String s) { return s == null ? "" : s; }
    private static String str(Object v) { return v == null ? "" : String.valueOf(v); }

    /** 首页 GET 结果。 */
    private static final class HttpResult {
        int status;
        boolean ok;
        String finalUrl = "";
        String title = "";
        String wwwAuthenticate = "";
        String body = "";
        String error = "";
    }

    /** 页面分析提取到的事实。 */
    private static final class PageFacts {
        boolean formFound;
        boolean noAction;
        /** 登录接口是否来自页面 JS 里的 fetch/apiUrl 调用（真实交互登录地址） */
        boolean loginFromJs;
        /** 登录接口的提取证据，如 JS 片段或表单 action */
        String loginEvidence = "";
        String formMethod = "post";
        String loginUrl = "";
        String usernameField = "";
        String passwordField = "";
    }
}
