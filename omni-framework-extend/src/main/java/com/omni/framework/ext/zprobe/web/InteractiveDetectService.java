package com.omni.framework.ext.zprobe.web;

import com.omni.framework.ext.zprobe.conn.HttpResponse;
import com.omni.framework.ext.zprobe.conn.ProbeConnection;
import com.omni.framework.ext.zprobe.fingerprint.ProbeConnectionFactory;
import com.omni.framework.ext.zprobe.model.*;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * L4 交互式探测服务：探测认证类型、登录接口、首页等详细信息。
 *
 * <p>参考 omni-dev 的 MucpInteractiveDetectService，但用纯 Java 正则手写 HTML/JS 解析，
 * 保持 zprobe 零重依赖。核心流程（能停即停，全部 bestEffort）：</p>
 * <ol>
 *   <li>首页探测：GET / → 状态码、最终地址、标题、挑战头、Server、跳转链；</li>
 *   <li>页面分析：含 password 的 form（action/method/用户名&密码字段）、登录链接、
 *       同源 JS 的 fetch/apiUrl 真实交互接口（JS 优先覆盖 form action）；</li>
 *   <li>登录接口交叉验证：填写值 × 探测值，一致则 CROSS(96)，冲突以探测为准；</li>
 *   <li>授权方式探测：挑战头 > 显式 API Key > 目录基线 > 匿名200 > 表单推断；</li>
 *   <li>登录尝试：无凭证则跳过（合规边界，不做爆破）。</li>
 * </ol>
 * <p>每条发现带来源与可信度；综合可信度由首页/登录接口/授权方式三项加权平均。</p>
 */
public final class InteractiveDetectService {

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    private static final Pattern TITLE = Pattern.compile("<title[^>]*>(.*?)</title>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern FORM = Pattern.compile("(<form\\b[^>]*>)(.*?)</form>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern SCRIPT_SRC = Pattern.compile("<script\\b[^>]*\\bsrc\\s*=\\s*['\"]([^'\"]+)['\"]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile("\\b%s\\s*=\\s*['\"]([^'\"]*)['\"]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern INPUT = Pattern.compile("<input\\b[^>]*>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SUPPLIED_LOGIN = Pattern.compile(
            "<!--\\s*zprobe:supplied-login=([^\\s>]+)\\s*-->", Pattern.CASE_INSENSITIVE);

    /**
     * 执行交互式探测。
     *
     * @param baseUrl      首页 URL（http://host:port/）
     * @param host         目标主机
     * @param port         目标端口
     * @param factory      连接工厂（live 或 replay）
     * @param suppliedLogin 用户填写的登录地址，可空；回放样本可用注释模拟
     * @param catalogAuth  目录/指纹给出的认证基线，可空
     */
    public InteractiveDetectResult detect(String baseUrl, String host, int port,
                                          ProbeConnectionFactory factory,
                                          String suppliedLogin, String catalogAuth) {
        List<DetectStep> steps = new ArrayList<>();
        Map<String, Finding> findings = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();

        HttpResponse homeResp = null;
        HomePageInfo home = null;
        PageFacts page = new PageFacts();
        String homeBody = "";
        CasDetail cas = null;

        // ---------- 步骤 1：首页探测 + 页面分析（同一连接顺序推进，便于回放 JS 抓取）----------
        try (ProbeConnection conn = factory.open(host, port)) {
            homeResp = conn.httpGet("/", Map.of("User-Agent", UA,
                    "Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8"));
            int status = homeResp.status();
            String loc = homeResp.header("Location");
            String finalUrl = blank(loc) ? baseUrl : absolute(loc, baseUrl);
            String title = extractTitle(homeResp.body());
            String wwwAuth = homeResp.header("WWW-Authenticate");
            String server = homeResp.header("Server");
            boolean accessible = status / 100 == 2 || status / 100 == 3
                    || status == 401 || status == 403;
            List<String> chain = new ArrayList<>();
            chain.add(baseUrl);
            String error = "";
            if (!blank(loc)) {
                chain.add(finalUrl);
            }
            if (!accessible) {
                error = "HTTP " + status + (status == 401 && blank(wwwAuth)
                        ? "（无 WWW-Authenticate 挑战头）" : "");
            }
            home = new HomePageInfo(baseUrl, finalUrl, status, title,
                    nullToEmpty(wwwAuth), nullToEmpty(server), accessible, error,
                    List.copyOf(chain));

            if (accessible) {
                steps.add(DetectStep.of("首页探测", "ok", FindingSource.PROBE, 92,
                        "HTTP " + status + "，最终地址 " + finalUrl
                                + (blank(title) ? "" : "，标题“" + abbrev(title, 40) + "”")
                                + (blank(server) ? "" : "，Server=" + server),
                        finalUrl));
                findings.put("homeUrl", Finding.of(baseUrl, FindingSource.DERIVED, 60,
                        "由主机:端口推导，探测可访问"));
                if (!baseUrl.equalsIgnoreCase(finalUrl)) {
                    findings.put("homeUrlFinal", Finding.of(finalUrl, FindingSource.PROBE, 92,
                            "跟随重定向后的最终首页"));
                }
                homeBody = homeResp.body();
                if (!blank(homeBody)) {
                    if (blank(suppliedLogin)) {
                        suppliedLogin = extractSuppliedLogin(homeBody);
                    }
                    page = analyzePage(homeBody, finalUrl, conn);
                }
                // CAS：从 302 重定向链抽取 loginUrl/serviceUrl/validateUrl，并跟一次登录页
                if (!blank(loc) && CasLoginProbe.looksLikeCas(loc)) {
                    cas = CasLoginProbe.enrich(CasLoginProbe.parse(loc, baseUrl, chain), conn);
                    steps.add(DetectStep.of("CAS 登录链路探测", "ok", FindingSource.PROBE,
                            cas.confidence(),
                            "命中 CAS 重定向 → 登录地址 " + cas.loginUrl()
                                    + "，service=" + abbrev(cas.serviceUrl(), 60)
                                    + "，动态字段 " + (cas.hiddenFields().isEmpty() ? "无" : cas.hiddenFields().keySet())
                                    + "，票据参数 " + cas.ticketParam(),
                            cas.loginUrl()));
                    findings.put("casLoginUrl", Finding.of(cas.loginUrl(), FindingSource.PROBE,
                            cas.confidence(), "302 → CAS 登录页"));
                    if (!blank(cas.serviceUrl())) {
                        findings.put("casServiceUrl", Finding.of(cas.serviceUrl(), FindingSource.PROBE,
                                cas.confidence(), "login?service 参数解码"));
                    }
                }
            } else {
                steps.add(DetectStep.of("首页探测", "fail", FindingSource.PROBE, 0, error, ""));
                findings.put("homeUrl", Finding.of(baseUrl, FindingSource.CONFIG, 100,
                        "来自填写，但探测未能访问"));
                missing.add("首页地址不可访问（" + abbrev(error, 90)
                        + "）：请检查地址、协议(http/https)、主机与端口。");
            }
        } catch (IOException e) {
            home = HomePageInfo.failed(baseUrl, e.getMessage());
            steps.add(DetectStep.of("首页探测", "fail", FindingSource.PROBE, 0,
                    "首页探测失败：" + e.getMessage(), ""));
            missing.add("首页探测失败：" + e.getMessage());
        }

        // ---------- 步骤 2：登录接口探测（填写值 × 页面探测 交叉验证）----------
        String probedLogin = blank(page.loginUrl) ? "" : page.loginUrl;
        String login = "";
        FindingSource loginSource = FindingSource.NONE;
        int loginConfidence = 0;
        String loginEvidence = "";

        if (!blank(suppliedLogin) && !blank(probedLogin)) {
            if (sameLogin(suppliedLogin, probedLogin)) {
                login = suppliedLogin;
                loginSource = FindingSource.CROSS;
                loginConfidence = 96;
                loginEvidence = "填写地址与页面探测一致（" + login + "），互相印证；探测来源：" + page.loginEvidence;
                steps.add(DetectStep.of("登录接口探测", "ok", FindingSource.CROSS, loginConfidence,
                        loginEvidence + fieldNote(page), login));
            } else if (page.loginFromJs || !page.noAction) {
                int probeConf = page.loginFromJs ? 90 : (page.formFound ? 88 : 70);
                login = probedLogin;
                loginSource = FindingSource.PROBE;
                loginConfidence = probeConf;
                loginEvidence = "填写地址 " + suppliedLogin + " 与探测 " + probedLogin
                        + " 不一致，以探测为准（" + page.loginEvidence + "）";
                steps.add(DetectStep.of("登录接口探测", "warn", FindingSource.PROBE, loginConfidence,
                        loginEvidence + fieldNote(page), login));
                findings.put("loginUrlFilled", Finding.of(suppliedLogin, FindingSource.CONFIG, 100,
                        "填写值与探测不一致，未被采用"));
                missing.add("登录接口填写值 " + suppliedLogin + " 与探测值 " + probedLogin
                        + " 不一致，已按「以探测为准」采用探测地址，请核对。");
            } else {
                login = suppliedLogin;
                loginSource = FindingSource.CONFIG;
                loginConfidence = 55;
                loginEvidence = "填写地址与页面探测不一致，且探测来源为表单无 action 回退（不可靠），暂用填写值";
                steps.add(DetectStep.of("登录接口探测", "warn", FindingSource.CONFIG, loginConfidence,
                        loginEvidence, login));
                findings.put("loginUrlProbed", Finding.of(probedLogin, FindingSource.FALLBACK, 60,
                        "表单无 action 回退当前页，不可靠，未采用"));
                missing.add("登录接口填写值与探测不一致：" + suppliedLogin + " vs " + probedLogin
                        + "，探测来源不可靠，已用填写值，请核对。");
            }
        } else if (!blank(suppliedLogin)) {
            login = suppliedLogin;
            loginSource = FindingSource.CONFIG;
            loginConfidence = 60;
            loginEvidence = "仅来自填写，页面分析未发现登录表单/链接，未能交叉验证";
            steps.add(DetectStep.of("登录接口探测", "warn", FindingSource.CONFIG, loginConfidence,
                    loginEvidence + "：" + login, login));
            missing.add("登录接口仅来自填写（" + login + "），页面未能验证；请确认首页含登录表单。");
        } else if (!blank(probedLogin)) {
            login = probedLogin;
            loginSource = page.loginFromJs ? FindingSource.JS
                    : (page.noAction ? FindingSource.FALLBACK
                    : (page.formFound ? FindingSource.FORM : FindingSource.LINK));
            if (page.loginFromJs) {
                loginConfidence = 90;
                loginEvidence = "从页面 JS fetch/apiUrl 真实交互调用提取：" + login;
            } else if (page.noAction) {
                loginConfidence = 60;
                loginEvidence = "表单无 action 且 JS 未找到真实接口，回退当前页（不可靠）：" + login;
            } else if (page.formFound) {
                loginConfidence = 88;
                loginEvidence = "HTML 登录表单 action：" + login;
            } else {
                loginConfidence = 70;
                loginEvidence = "页面疑似登录链接：" + login;
            }
            steps.add(DetectStep.of("登录接口探测", "ok", loginSource, loginConfidence,
                    loginEvidence + fieldNote(page), login));
        } else {
            String detail = (home == null || !home.accessible())
                    ? "首页不可访问，无法做页面分析提取登录接口"
                    : "已分析首页 HTML，未发现登录表单或登录链接（form=0，登录链接=0）";
            steps.add(DetectStep.of("登录接口探测", "fail", FindingSource.PROBE, 0, detail, ""));
            missing.add("未发现登录接口：请在首页放置登录表单，或手动填写登录地址。");
        }

        if (!blank(login)) {
            findings.put("loginUrl", Finding.of(login, loginSource, loginConfidence, loginEvidence));
        }
        if (!blank(page.usernameField)) {
            findings.put("usernameField", Finding.of(page.usernameField, FindingSource.PROBE, 85,
                    "页面表单 input name"));
        }
        if (!blank(page.passwordField)) {
            findings.put("passwordField", Finding.of(page.passwordField, FindingSource.PROBE, 85,
                    "页面表单 input[type=password] name"));
        }

        // ---------- 步骤 3：授权方式探测 ----------
        AuthScheme auth = detectAuth(home, page, catalogAuth, steps, cas);
        findings.put("authStrategy", Finding.of(auth.value(), auth.source(), auth.confidence(), auth.evidence()));

        // ---------- 步骤 3.5：认证交接（探测结论 → MUCP 可直接消费的关键参数）----------
        AuthHandoff handoff = buildHandoff(auth, login, page, cas, steps, missing);
        findings.put("authHandoff", Finding.of(auth.value(), auth.source(), handoff.confidence(),
                handoff.ready() ? "认证交接就绪：" + handoff.evidence()
                        : "认证交接未就绪：" + String.join("；", handoff.missing())));
        steps.add(DetectStep.of("认证交接生成", handoff.ready() ? "ok" : "warn",
                handoff.source() == null || handoff.source().isEmpty()
                        ? FindingSource.NONE : FindingSource.valueOf(handoff.source()),
                handoff.confidence(),
                handoff.ready()
                        ? "已输出 scheme=" + handoff.scheme() + " / flow=" + handoff.flow()
                        + " / challenge=" + handoff.challenge()
                        + "，可供 MUCP AuthEngine 直接消费；" + handoff.evidence()
                        : "可消费信息不完整，需联机补探：" + String.join("；", handoff.missing()),
                handoff.flow()));

        // ---------- 步骤 4：登录尝试（无凭证 → skip，合规边界）----------
        Map<String, Object> loginAttempt = new LinkedHashMap<>();
        loginAttempt.put("attempted", false);
        loginAttempt.put("result", "skip");
        loginAttempt.put("detail", "未提供用户名/密码（且不做无效凭证爆破），跳过登录验证");
        steps.add(DetectStep.of("登录尝试", "skip", FindingSource.NONE, 0,
                "未提供用户名/密码，跳过登录验证；如需交互验证请提供凭证", ""));
        missing.add("无法进行登录尝试：未提供用户名/密码。提供后可交互验证 form-cookie 类授权方式。");

        // ---------- 综合可信度 + 摘要 ----------
        int confidence = overallConfidence(findings);
        String summary = "交互探测完成：首页 "
                + (home != null && home.accessible() ? "可访问" : (home == null ? "未提供" : "不可访问"))
                + "；登录接口 " + (blank(login) ? "未发现" : login)
                + "（" + loginSource.label() + " " + loginConfidence + "%）"
                + "；授权方式 " + (blank(auth.value()) ? "未识别" : auth.value())
                + "（" + auth.source().label() + "）"
                + "。综合可信度 " + confidence + "%"
                + (missing.isEmpty() ? "" : "，仍有 " + missing.size() + " 项缺失。");

        LoginEndpoint endpoint = blank(login) ? null
                : new LoginEndpoint(login, page.formMethod, loginSource, loginConfidence,
                page.usernameField, page.passwordField, loginEvidence,
                page.loginFromJs, page.formFound, page.noAction);

        return new InteractiveDetectResult(true, summary, List.copyOf(steps),
                Map.copyOf(findings), home, endpoint, auth,
                Map.copyOf(loginAttempt), List.copyOf(missing), confidence,
                cas, handoff);
    }

    /**
     * 认证交接：把探测到的授权方式映射成 MUCP auth 三元组 + 关键参数。
     * scheme 对齐 MUCP AuthScheme.code()；flow 对齐 AuthFlow.id()；
     * challenge 对齐 ChallengeType；参数可直接喂给 FlowOptions / attempt.data。
     */
    private AuthHandoff buildHandoff(AuthScheme auth, String login, PageFacts page,
                                     CasDetail cas, List<DetectStep> steps, List<String> missing) {
        String value = blank(auth.value()) ? "" : auth.value().toLowerCase(Locale.ROOT);

        // CAS：六步流交接，直接复用 CasLoginProbe 的映射
        if (cas != null && cas.detected()) {
            AuthHandoff h = CasLoginProbe.handoff(cas);
            if (h.ready() && blank(login)) {
                missing.add("CAS 已识别但登录地址需确认：" + cas.loginUrl());
            }
            return h;
        }

        // 与 MUCP authStrategies.id 对齐：form-cookie / token-header / basic / api-key / password / imap-password / none
        String scheme;
        String flow;
        String challenge = "NONE";
        switch (value) {
            case "basic" -> { scheme = "basic"; flow = "basic"; }
            case "ntlm" -> { scheme = "custom"; flow = "basic"; }
            case "token-header", "bearer", "oauth2" -> { scheme = "token-header"; flow = value.equals("oauth2") ? "oauth2" : "token-header"; }
            case "api-key" -> { scheme = "api-key"; flow = "api-key"; }
            case "password", "imap-password" -> { scheme = value; flow = value; }
            case "form-cookie", "saml", "mfa_required" -> { scheme = "form-cookie"; flow = "form-cookie"; }
            case "none" -> { scheme = "none"; flow = "none"; }
            default -> { scheme = ""; flow = ""; }
        }

        Map<String, String> flowOptions = new LinkedHashMap<>();
        Map<String, String> attemptData = new LinkedHashMap<>();
        List<String> miss = new ArrayList<>();
        if (!blank(login) && !"none".equals(scheme)) {
            flowOptions.put("loginUrl", login);
            attemptData.put("loginUrl", login);
        }
        if (!blank(page.usernameField)) {
            attemptData.put("usernameField", page.usernameField);
        }
        if (!blank(page.passwordField)) {
            attemptData.put("passwordField", page.passwordField);
        }
        if (value.equals("oauth2") || value.equals("saml")) {
            challenge = "REDIRECT";
        }
        if (value.equals("mfa_required")) {
            challenge = "MFA";
        }
        boolean ready = !blank(scheme)
                && ("none".equals(scheme) || !blank(login));
        if (blank(scheme)) {
            miss.add("授权方式未识别，无法生成认证交接");
        } else if (!"none".equals(scheme) && blank(login)) {
            miss.add("缺少登录地址，无法驱动 " + scheme + " 认证");
        }
        String evidence = "scheme=" + scheme + " / flow=" + flow
                + (blank(login) ? "" : " / login=" + abbrev(login, 60));
        return new AuthHandoff(scheme, flow, challenge,
                Map.copyOf(flowOptions), Map.copyOf(attemptData),
                blank(page.usernameField) ? "" : page.usernameField,
                blank(page.passwordField) ? "" : page.passwordField,
                ready, auth.source().name(), auth.confidence(), evidence, List.copyOf(miss));
    }

    /** 授权方式：CAS 重定向 > 挑战头 > 目录基线 > 匿名200 > 表单推断。 */
    private AuthScheme detectAuth(HomePageInfo home, PageFacts page, String catalogAuth,
                                  List<DetectStep> steps, CasDetail cas) {
        if (cas != null && cas.detected()) {
            steps.add(DetectStep.of("授权方式探测", "ok", FindingSource.PROBE, cas.confidence(),
                    "CAS 登录重定向（login?service + ticket）→ MUCP AuthFlow.id=cas，最终 scheme=form-cookie",
                    "cas"));
            return AuthScheme.of("cas", FindingSource.PROBE, cas.confidence(),
                    "302 → CAS 登录页，含 service 回跳与 ticket 票据");
        }
        String wwwAuth = home == null ? "" : nullToEmpty(home.wwwAuthenticate());
        if (!blank(wwwAuth)) {
            String low = wwwAuth.toLowerCase(Locale.ROOT);
            if (low.startsWith("basic")) {
                steps.add(DetectStep.of("授权方式探测", "ok", FindingSource.PROBE, 95,
                        "服务端返回 WWW-Authenticate: " + abbrev(wwwAuth, 50) + " → basic", "basic"));
                return AuthScheme.of("basic", FindingSource.PROBE, 95, "HTTP 401 挑战头 Basic");
            }
            if (low.contains("ntlm") || low.contains("negotiate")) {
                steps.add(DetectStep.of("授权方式探测", "ok", FindingSource.PROBE, 95,
                        "WWW-Authenticate: " + abbrev(wwwAuth, 50) + " → ntlm", "ntlm"));
                return AuthScheme.of("ntlm", FindingSource.PROBE, 95, "HTTP 挑战头 NTLM/Negotiate");
            }
            if (low.contains("bearer")) {
                steps.add(DetectStep.of("授权方式探测", "ok", FindingSource.PROBE, 90,
                        "WWW-Authenticate: Bearer → token-header", "token-header"));
                return AuthScheme.of("token-header", FindingSource.PROBE, 90, "HTTP 挑战头 Bearer");
            }
        }
        if (!blank(catalogAuth) && !"none".equalsIgnoreCase(catalogAuth)) {
            steps.add(DetectStep.of("授权方式探测", "ok", FindingSource.CATALOG, 55,
                    "未取得更强证据，沿用指纹/目录推断：" + catalogAuth, catalogAuth));
            return AuthScheme.of(catalogAuth, FindingSource.CATALOG, 55, "来自指纹/目录基线");
        }
        if (home != null && home.accessible() && home.status() == 200 && !page.formFound) {
            steps.add(DetectStep.of("授权方式探测", "ok", FindingSource.PROBE, 80,
                    "首页 HTTP 200 且无登录表单 → none（匿名可访问）", "none"));
            return AuthScheme.of("none", FindingSource.PROBE, 80, "匿名访问成功，无认证挑战");
        }
        if (page.formFound) {
            steps.add(DetectStep.of("授权方式探测", "warn", FindingSource.DERIVED, 60,
                    "发现登录表单但未完成登录验证，暂按 form-cookie 推断", "form-cookie"));
            return AuthScheme.of("form-cookie", FindingSource.DERIVED, 60, "页面表单推断，未经登录验证");
        }
        steps.add(DetectStep.of("授权方式探测", "fail", FindingSource.NONE, 0,
                "无挑战头、无目录基线、无登录表单，无法识别授权方式", ""));
        return AuthScheme.of("", FindingSource.NONE, 0, "无可用证据");
    }

    /**
     * 页面分析：含 password 的 form → 登录链接 → 同源 JS 的 fetch/apiUrl 真实接口。
     * JS 抓取在同一连接上按序推进，回放样本可精确复现。
     */
    private PageFacts analyzePage(String html, String baseUrl, ProbeConnection conn) {
        PageFacts p = new PageFacts();

        // 1) 含 password 输入框的表单
        Matcher forms = FORM.matcher(html);
        while (forms.find()) {
            String openTag = forms.group(1);
            String form = forms.group(2);
            if (!Pattern.compile("type\\s*=\\s*['\"]?password", Pattern.CASE_INSENSITIVE)
                    .matcher(form).find()) {
                continue;
            }
            String action = attr(openTag, "action");
            String method = attr(openTag, "method");
            p.formFound = true;
            p.formMethod = blank(method) ? "post" : method.toLowerCase(Locale.ROOT);
            p.usernameField = firstInputName(form);
            p.passwordField = passwordInputName(form);
            p.loginUrl = blank(action) ? "" : absolute(action, baseUrl);
            if (blank(p.loginUrl)) {
                p.noAction = true;
            }
            break;
        }

        // 2) 没有密码表单 → 找疑似登录链接
        if (blank(p.loginUrl)) {
            Matcher links = Pattern.compile("<a\\b[^>]*href\\s*=\\s*['\"]([^'\"]+)['\"][^>]*>(.*?)</a>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(html);
            while (links.find()) {
                String href = links.group(1);
                String text = stripTags(links.group(2));
                if (looksLikeLogin(href) || looksLikeLogin(text)) {
                    p.loginUrl = absolute(href, baseUrl);
                    p.loginEvidence = "页面登录链接 <a href>";
                    break;
                }
            }
        }

        // 3) 关键：抓同源 JS，从 fetch/apiUrl 提取浏览器真实交互登录接口（覆盖 form action）
        String jsLogin = discoverLoginFromScripts(html, baseUrl, conn);
        if (!blank(jsLogin)) {
            p.loginUrl = jsLogin;
            p.loginFromJs = true;
            p.noAction = false;
            p.formFound = true;
            p.loginEvidence = "页面 JS fetch/apiUrl 调用（真实交互登录接口）";
        }

        if (blank(p.loginUrl) && p.noAction) {
            p.loginUrl = blank(baseUrl) ? "" : baseUrl;
        }
        if (blank(p.loginEvidence)) {
            p.loginEvidence = p.loginFromJs ? "页面 JS"
                    : (p.formFound ? "HTML <form action>" : (blank(p.loginUrl) ? "链接/回退" : "登录链接"));
        }
        return p;
    }

    /** 抓页面引用的同源 JS（最多 8 个），提取含 login/signin/auth 的请求路径。 */
    private String discoverLoginFromScripts(String html, String baseUrl, ProbeConnection conn) {
        Matcher scripts = SCRIPT_SRC.matcher(html);
        List<String> srcs = new ArrayList<>();
        while (scripts.find() && srcs.size() < 8) {
            srcs.add(scripts.group(1));
        }
        if (srcs.isEmpty()) {
            return "";
        }
        String origin = originOf(baseUrl);
        String contextPath = contextPathOf(baseUrl);
        for (String src : srcs) {
            String scriptUrl = absolute(src, baseUrl);
            if (blank(origin) || !scriptUrl.startsWith(origin)) {
                continue; // 只抓同源
            }
            try {
                HttpResponse js = conn.httpGet(pathOf(scriptUrl), Map.of("User-Agent", UA));
                String found = extractLoginPathFromJs(js.body());
                if (blank(found)) {
                    continue;
                }
                String path = found.trim();
                if (path.startsWith("http://") || path.startsWith("https://")) {
                    return path;
                }
                if (!path.startsWith("/")) {
                    path = "/" + path;
                }
                if (!blank(contextPath) && path.startsWith(contextPath + "/")) {
                    return origin + path;
                }
                return origin + contextPath + path;
            } catch (IOException ignore) {
                // 单个脚本抓取失败不影响整体探测
            }
        }
        return "";
    }

    /** 从 JS 源码提取登录请求路径：apiUrl(...) / fetch(...) / url: / post(...)。 */
    static String extractLoginPathFromJs(String js) {
        if (blank(js)) {
            return "";
        }
        String[] patterns = {
                "apiUrl\\s*\\(\\s*['\"]([^'\"]+)['\"]\\s*\\)",
                "fetch\\s*\\(\\s*['\"]([^'\"]+)['\"]",
                "(?:url|action|path|endpoint)\\s*[:=]\\s*['\"]([^'\"]+)['\"]",
                "(?:post|get|request)\\s*\\(\\s*['\"]([^'\"]+)['\"]"
        };
        for (String regex : patterns) {
            Matcher m = Pattern.compile(regex).matcher(js);
            while (m.find()) {
                String candidate = m.group(1).trim();
                if (blank(candidate)) {
                    continue;
                }
                String low = candidate.toLowerCase(Locale.ROOT);
                if ((low.contains("login") || low.contains("signin") || low.contains("sign-in")
                        || low.contains("logon"))
                        && !low.endsWith(".js") && !low.endsWith(".html")) {
                    return candidate;
                }
            }
        }
        return "";
    }

    // ---------- 小工具 ----------

    private static String firstInputName(String form) {
        Matcher inputs = INPUT.matcher(form);
        String textFallback = "";
        while (inputs.find()) {
            String tag = inputs.group();
            String name = attr(tag, "name");
            String type = attr(tag, "type");
            if (blank(name) || "password".equalsIgnoreCase(type)) {
                continue;
            }
            if (name.matches("(?i).*(user|account|email|login|username|uname).*")) {
                return name;
            }
            if (textFallback.isEmpty() && !"hidden".equalsIgnoreCase(type)
                    && !"submit".equalsIgnoreCase(type)) {
                textFallback = name;
            }
        }
        return textFallback.isEmpty() ? "username" : textFallback;
    }

    private static String passwordInputName(String form) {
        Matcher inputs = INPUT.matcher(form);
        while (inputs.find()) {
            String tag = inputs.group();
            if ("password".equalsIgnoreCase(attr(tag, "type"))) {
                String name = attr(tag, "name");
                return blank(name) ? attr(tag, "id") : name;
            }
        }
        return "password";
    }

    private static String attr(String tag, String name) {
        Matcher m = Pattern.compile("\\b" + Pattern.quote(name) + "\\s*=\\s*['\"]([^'\"]*)['\"]",
                Pattern.CASE_INSENSITIVE).matcher(tag);
        return m.find() ? m.group(1) : "";
    }

    private static String extractTitle(String html) {
        if (blank(html)) {
            return "";
        }
        Matcher m = TITLE.matcher(html);
        return m.find() ? stripTags(m.group(1)).trim() : "";
    }

    private static String extractSuppliedLogin(String html) {
        Matcher m = SUPPLIED_LOGIN.matcher(html);
        return m.find() ? m.group(1).trim() : "";
    }

    private static boolean looksLikeLogin(String s) {
        if (blank(s)) {
            return false;
        }
        String v = s.toLowerCase(Locale.ROOT);
        return v.contains("login") || v.contains("signin") || v.contains("sign-in")
                || v.contains("logon") || v.contains("/auth") || v.contains("登录")
                || v.contains("登錄");
    }

    private static boolean sameLogin(String a, String b) {
        return pathOf(a).replaceAll("/+$", "").equalsIgnoreCase(pathOf(b).replaceAll("/+$", ""));
    }

    private static String fieldNote(PageFacts page) {
        if (blank(page.usernameField) && blank(page.passwordField)) {
            return "";
        }
        return "；用户名字段 " + page.usernameField + "，密码字段 " + page.passwordField;
    }

    private static int overallConfidence(Map<String, Finding> findings) {
        int sum = 0;
        int n = 0;
        for (String key : new String[]{"homeUrl", "loginUrl", "authStrategy"}) {
            Finding f = findings.get(key);
            if (f != null && f.present()) {
                sum += f.confidence();
                n++;
            }
        }
        return n == 0 ? 0 : Math.round(sum * 1.0f / n);
    }

    private static String absolute(String url, String base) {
        if (blank(url)) {
            return "";
        }
        String u = url.trim();
        if (u.startsWith("http://") || u.startsWith("https://")) {
            return u;
        }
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

    private static String originOf(String url) {
        try {
            URI u = URI.create(url);
            return u.getScheme() + "://" + u.getAuthority();
        } catch (Exception e) {
            return "";
        }
    }

    private static String contextPathOf(String url) {
        try {
            String path = URI.create(url).getPath();
            if (path == null) {
                return "";
            }
            String[] segs = path.split("/");
            return segs.length > 1 && !segs[1].isEmpty() ? "/" + segs[1] : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static String pathOf(String url) {
        try {
            URI u = URI.create(url);
            String p = u.getPath();
            return (p == null || p.isEmpty() ? "/" : p) + (u.getQuery() == null ? "" : "?" + u.getQuery());
        } catch (Exception e) {
            return url;
        }
    }

    private static String stripTags(String s) {
        return s == null ? "" : s.replaceAll("<[^>]+>", "").trim();
    }

    private static String abbrev(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    /** 页面分析结果（纯内部数据载体）。 */
    private static final class PageFacts {
        boolean formFound;
        boolean noAction;
        boolean loginFromJs;
        String loginEvidence = "";
        String formMethod = "post";
        String loginUrl = "";
        String usernameField = "";
        String passwordField = "";
    }
}
