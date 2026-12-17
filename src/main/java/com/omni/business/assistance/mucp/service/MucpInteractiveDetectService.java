package com.omni.business.assistance.mucp.service;

import com.omni.business.assistance.pageanalysis.model.NameValue;
import com.omni.business.assistance.pageanalysis.model.PageAnalysisRequest;
import com.omni.business.assistance.pageanalysis.model.PageAnalysisResult;
import com.omni.business.assistance.pageanalysis.model.PageApi;
import com.omni.business.assistance.pageanalysis.model.ParamDetail;
import com.omni.business.assistance.pageanalysis.service.BrowserInteractionAnalyzer;
import com.omni.business.assistance.transfer.model.WebConnector;
import com.omni.common.util.PlaywrightStealthUtil;
import com.omni.framework.crawler.CrawlOptions;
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
     * 从「唯一一次 zprobe 探测」综合出交互式诊断，供 /detect 使用。
     *
     * <p>zprobe 的五层管线在 L4 已经做过首页探测、页面分析、登录接口与授权方式提取，
     * 结果在 zprobe.interactive。这里直接消费该结果，不再重新访问首页/分析页面（避免重复探测），
     * 仅在用户填写了账号密码且探测到登录接口时，补做一次真实登录验证（一次 POST，非再次探测）。
     * 同时把来源枚举归一成前端小写字面量，并产出与 {@link #detect} 一致的 diagnosis 结论。</p>
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> fromZprobe(Map<String, Object> zprobe, WebConnector c, String catalogAuth,
                                          boolean enabled) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("enabled", enabled);
        if (!enabled) {
            out.put("summary", "未开启交互探测，结果仅来自 zprobe 只读指纹探测。");
            out.put("steps", new ArrayList<Map<String, Object>>());
            out.put("findings", new LinkedHashMap<String, Object>());
            out.put("loginAttempt", new LinkedHashMap<String, Object>());
            out.put("confidence", null);
            out.put("missing", new ArrayList<String>());
            return out;
        }

        // 取 zprobe 的 L4 交互式结果
        Map<String, Object> zr = new LinkedHashMap<String, Object>();
        if (zprobe != null && zprobe.get("interactive") instanceof Map) {
            zr = (Map<String, Object>) zprobe.get("interactive");
        }
        Map<String, Object> findings = lowerFindings(zr.get("findings"));
        List<Map<String, Object>> steps = lowerSteps(zr.get("steps"));
        List<String> missing = strList(zr.get("missing"));

        Map<String, Object> home = zr.get("home") instanceof Map
                ? (Map<String, Object>) zr.get("home") : new LinkedHashMap<String, Object>();
        Map<String, Object> le = zr.get("loginEndpoint") instanceof Map
                ? (Map<String, Object>) zr.get("loginEndpoint") : new LinkedHashMap<String, Object>();
        Map<String, Object> as = zr.get("authScheme") instanceof Map
                ? (Map<String, Object>) zr.get("authScheme") : new LinkedHashMap<String, Object>();

        String login = str(le.get("url"), "");
        String authValue = str(as.get("value"), "");
        String authSource = lower(str(as.get("source"), ""));
        int conf = zr.get("confidence") instanceof Number ? ((Number) zr.get("confidence")).intValue() : 0;

        // 首页源（zprobe 的 HomePageInfo 用 requestedUrl；兼容其它键）
        String homeUrl = str(home.get("requestedUrl"), str(home.get("url"), ""));
        if (blank(homeUrl)) homeUrl = firstNonBlank(c.homeUrl, baseUrl(c));
        String finalHome = str(home.get("finalUrl"), homeUrl);
        int homeStatus = home.get("status") instanceof Number ? ((Number) home.get("status")).intValue() : 0;
        boolean homeAccessible = Boolean.TRUE.equals(home.get("accessible"))
                || (homeStatus >= 200 && homeStatus < 400);
        @SuppressWarnings("unchecked")
        List<String> chain = home.get("redirectChain") instanceof List
                ? new ArrayList<String>((List<String>) home.get("redirectChain")) : new ArrayList<String>();

        // 用户填写的首页/登录地址：zprobe 没找到时用填写值兜底，并标注来源 config
        if (blank(login) && !blank(c.loginUrl)) {
            login = c.loginUrl;
            findings.put("loginUrl", finding(login, SRC_CONFIG, 60, "来自弹窗填写，zprobe 未发现登录接口"));
        }

        // ---------- 一次真实登录验证（复用已发现的接口，不重新探测页面）----------
        Map<String, Object> la = new LinkedHashMap<String, Object>();
        boolean hasCred = !blank(c.loginUsername) && !blank(c.plainLoginPassword());
        if (hasCred && !blank(login)) {
            la = verifyLoginOnce(c, login, str(le.get("usernameField"), c.usernameField),
                    str(le.get("passwordField"), c.passwordField),
                    blank(finalHome) ? homeUrl : finalHome, steps, findings, missing);
        } else {
            la.put("attempted", false);
            la.put("result", "skip");
            la.put("detail", !hasCred ? "未提供用户名或密码" : "缺少登录接口");
        }
        out.put("loginAttempt", la);

        // ---------- 综合诊断结论 ----------
        String level, headline, action;
        String loginResult = str(la.get("result"));
        boolean loginSuccess = "success".equals(loginResult);
        boolean loginTried = Boolean.TRUE.equals(la.get("attempted"));
        if (homeStatus == 404 || (!homeAccessible && homeStatus > 0)) {
            level = "error";
            headline = "首页返回 HTTP " + homeStatus + "（" + homeUrl + "），根路径不是站点首页。";
            action = "在配置里填写真实首页地址（如 http://" + firstNonBlank(c.ip, "host") + ":"
                    + (c.port > 0 ? c.port : 80) + "/业务路径），再重新探测。";
        } else if (!homeAccessible && homeStatus == 0) {
            level = "error";
            headline = "首页无法访问（" + homeUrl + "）：" + abbrev(str(home.get("error")), 80) + "。";
            action = "检查主机、端口与协议(http/https)，确认服务已启动后再探测。";
        } else if (loginTried && !loginSuccess) {
            level = "warn";
            headline = "服务可访问，但用提供的账号密码认证未通过（" + abbrev(str(la.get("detail")), 70) + "）。";
            action = "核对账号密码；必要时手动指定登录接口、字段名与授权方式后重试。";
        } else if (!blank(login)) {
            level = loginSuccess ? "ok" : "warn";
            StringBuilder h = new StringBuilder("服务可访问，登录认证服务为 ").append(login)
                    .append("（授权 ").append(blank(authValue) ? "未识别" : authValue).append("）。");
            if (loginSuccess) h.append("账号密码认证已通过");
            else h.append("认证 ").append(blank(authSource) ? "推断" : authSource).append(" 未做登录验证");
            headline = h.toString();
            action = loginSuccess ? "" : "填写用户名与密码后重新探测，可实测认证是否成功；或直接用当前配置做「连接测试」。";
        } else {
            level = "warn";
            headline = "服务可访问，但未发现登录接口，可能无需认证或首页不是登录入口。";
            action = blank(c.homeUrl) ? "首页由 ip:port 自动推导，可能不是业务入口；请配置真实首页地址后再探测。"
                    : "确认首页是否含登录表单，或手动填写登录地址。";
        }

        Map<String, Object> diagnosis = new LinkedHashMap<String, Object>();
        diagnosis.put("level", level);
        diagnosis.put("headline", headline);
        diagnosis.put("action", action);
        Map<String, Object> homeInfo = new LinkedHashMap<String, Object>();
        homeInfo.put("url", homeUrl);
        homeInfo.put("auto", blank(c.homeUrl));
        homeInfo.put("status", homeStatus);
        homeInfo.put("finalUrl", finalHome);
        homeInfo.put("redirected", chain.size() > 0 && !homeUrl.equalsIgnoreCase(finalHome));
        homeInfo.put("note", blank(homeUrl) ? "" : ("HTTP " + homeStatus + "，" + (homeAccessible ? "可访问" : "不可访问")));
        diagnosis.put("home", homeInfo);
        diagnosis.put("redirectChain", chain);
        Map<String, Object> loginInfo = new LinkedHashMap<String, Object>();
        loginInfo.put("url", login);
        loginInfo.put("source", blank(login) ? "" : (blank(authSource) ? "zprobe 探测" : authSource));
        loginInfo.put("confidence", conf);
        loginInfo.put("strategy", authValue);
        loginInfo.put("strategySource", authSource);
        loginInfo.put("result", loginTried ? loginResult : "skip");
        loginInfo.put("detail", loginTried ? abbrev(str(la.get("detail")), 100)
                : (hasCred ? "未提交账号密码" : "未提供账号密码，跳过登录验证"));
        diagnosis.put("login", loginInfo);
        diagnosis.put("todos", missing);
        out.put("diagnosis", diagnosis);

        out.put("summary", headline);
        out.put("steps", steps);
        out.put("findings", findings);
        out.put("missing", missing);
        out.put("confidence", conf);
        return out;
    }

    /**
     * 浏览器渲染交互探测（参考「网页分析·页面分析」）：用 Playwright 打开首页、执行 JS、模拟点击
     * （交互上限 40、下钻 2 层、含 iframe、每次等待 500ms、超时 25s），把交互阶段捕获的接口作为
     * 一手证据，推断真实首页、登录接口与授权方式并回填；有账号密码时用发现的接口再做一次真实登录验证。
     *
     * <p>与 {@link #fromZprobe} 的区别：本方法用浏览器真实渲染并交互，能发现静态解析拿不到的
     * JS 动态登录接口；结果结构与 fromZprobe/detect 同构，前端无需改动。浏览器不可用时由调用方
     * 降级回 fromZprobe。</p>
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> fromBrowserAnalysis(WebConnector c) {
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        Map<String, Object> findings = new LinkedHashMap<String, Object>();
        List<String> missing = new ArrayList<String>();

        String derivedHome = baseUrl(c);
        String home = firstNonBlank(c.homeUrl, derivedHome);
        boolean homeAuto = blank(c.homeUrl) && !blank(derivedHome);
        String loginFilled = firstNonBlank(c.loginUrl, "");

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("enabled", true);
        out.put("engine", "browser");

        if (blank(home)) {
            step(steps, "页面分析", "skip", SRC_CONFIG, 0, "未配置首页且无法从 ip:port 推导", "");
            missing.add("缺少首页地址：请填写首页地址（homeUrl），或填写可解析的主机与端口。");
            finishBrowserDiagnosis(out, steps, findings, missing, "", "", "", "", "", 0,
                    home, homeAuto, "", new ArrayList<String>(), false);
            return out;
        }

        // ---------- 1) 构造页面分析请求：按指定参数 ----------
        PageAnalysisRequest req = new PageAnalysisRequest();
        req.startUrl = home;
        req.useBrowser = true;
        req.interactions = true;
        req.includeIframes = true;
        req.showJs = false;          // 只需接口证据，不回传大段 JS 源码，避免结果过大
        req.maxInteractions = 40;
        req.interactionDepth = 2;
        req.iframeDepth = 1;
        req.interactionWaitMs = 500;
        req.timeoutSeconds = 25;
        req.allowSafeGet = true;

        // ---------- 2) 准备会话：有账号密码先登录一次，让浏览器带上认证态访问 ----------
        boolean hasCred = !blank(c.loginUsername) && !blank(c.plainLoginPassword());
        SessionState session = null;
        if (hasCred && !blank(loginFilled)) {
            session = tryPreLogin(c, loginFilled, steps);
        }

        // ---------- 3) 运行浏览器交互分析（同步） ----------
        PageAnalysisResult pr = new PageAnalysisResult();
        final List<String> runLogs = new ArrayList<String>();
        BrowserInteractionAnalyzer analyzer = new BrowserInteractionAnalyzer(
                req, session == null ? new SessionState() : session, pr,
                () -> false, msg -> { if (!blank(msg)) runLogs.add(msg); });
        long t0 = System.currentTimeMillis();
        try {
            analyzer.analyze();
        } catch (Exception e) {
            step(steps, "页面分析", "fail", SRC_PROBE, 0,
                    "浏览器分析异常：" + abbrev(msgOf(e), 100), "");
            missing.add("浏览器分析异常：" + abbrev(msgOf(e), 120));
        } finally {
            analyzer.close();
        }
        long elapsed = System.currentTimeMillis() - t0;
        boolean usedBrowser = pr.usedBrowser;

        if (!blank(pr.error)) {
            step(steps, "页面分析", "warn", SRC_PROBE, 40, abbrev(pr.error, 100), home);
        }
        step(steps, "页面分析", usedBrowser ? "ok" : "warn", SRC_PROBE, usedBrowser ? 90 : 45,
                (usedBrowser ? "浏览器渲染+交互完成" : "浏览器不可用，已降级静态解析")
                        + "：捕获接口 " + pr.items.size() + "，交互 " + pr.interactionCount
                        + "，iframe " + pr.frameCount + "，耗时 " + elapsed + "ms",
                blank(pr.finalUrl) ? home : pr.finalUrl);

        // ---------- 4) 从收集的接口/页面地址推断首页、登录接口、认证方式、字段名 ----------
        String finalUrl = blank(pr.finalUrl) ? home : pr.finalUrl;
        boolean redirected = !home.equalsIgnoreCase(finalUrl);
        List<String> chain = new ArrayList<String>();
        if (redirected) { chain.add(home); chain.add(finalUrl); }
        boolean finalIsLogin = looksLikeLogin(finalUrl);

        findings.put("homeUrl", finding(home, homeAuto ? SRC_DERIVED : SRC_CONFIG, homeAuto ? 60 : 100,
                homeAuto ? "未配置首页，由 ip:port 自动推导" : "来自弹窗填写"));

        // 登录接口：优先交互期捕获的真实请求（canceled 的 POST/fetch），其次静态发现
        LoginGuess guess = guessLoginFromApis(pr.items, loginFilled);
        String login = guess.url;
        String authValue = guess.auth;
        String authEvidence = guess.authEvidence;
        int loginConf = guess.loginConf;
        String userField = guess.userField;
        String passField = guess.passField;

        if (!blank(login)) {
            findings.put("loginUrl", finding(login, SRC_PROBE, loginConf, guess.loginEvidence));
            step(steps, "登录接口推断", "ok", SRC_PROBE, loginConf, guess.loginEvidence, login);
        } else if (!blank(loginFilled)) {
            login = loginFilled;
            findings.put("loginUrl", finding(login, SRC_CONFIG, 60, "浏览器分析未捕获到登录请求，沿用填写值"));
        } else {
            missing.add("页面分析未捕获到登录接口：若需认证，请手动填写登录地址；该站点也可能无需登录。");
        }
        if (!blank(userField)) findings.put("usernameField", finding(userField, SRC_PROBE, 82, "登录请求参数名"));
        if (!blank(passField)) findings.put("passwordField", finding(passField, SRC_PROBE, 82, "登录请求参数名"));
        if (!blank(authValue)) {
            findings.put("authStrategy", finding(authValue, SRC_PROBE, guess.authConf, authEvidence));
        }

        // ---------- 5) 有凭证 + 有登录接口：真实登录进一步探测 ----------
        Map<String, Object> la = new LinkedHashMap<String, Object>();
        boolean loginTried = false;
        boolean loginSuccess = false;
        if (hasCred && !blank(login)) {
            la = verifyLoginOnce(c, login, blank(userField) ? c.usernameField : userField,
                    blank(passField) ? c.passwordField : passField, finalUrl, steps, findings, missing,
                    guess.jsonBody);
            loginTried = Boolean.TRUE.equals(la.get("attempted"));
            loginSuccess = "success".equals(str(la.get("result")));
            if (loginSuccess) {
                // 登录成功反推认证方式（token-header / form-cookie），纠正静态推断
                String verified = str(la.get("authMode"));
                if (blank(verified)) verified = Boolean.TRUE.equals(la.get("hasToken")) ? "token-header" : "form-cookie";
                findings.put("authStrategy", finding(verified, SRC_PROBE, 96, "真实登录验证成功，凭据已确认"));
                authValue = verified;
            }
        } else {
            la.put("attempted", false);
            la.put("result", "skip");
            la.put("detail", !hasCred ? "未提供用户名或密码" : "未发现登录接口");
        }
        out.put("loginAttempt", la);

        finishBrowserDiagnosis(out, steps, findings, missing, login, authValue, authEvidence,
                str(la.get("detail")), guess.loginEvidence, loginConf, home, homeAuto, finalUrl, chain,
                finalIsLogin, loginTried, loginSuccess, hasCred);
        out.put("pageAnalysis", pageAnalysisView(pr, elapsed, runLogs));
        return out;
    }

    /** 把浏览器分析结果收敛成前端诊断结论（level/headline/action + home/login/todos）。 */
    private void finishBrowserDiagnosis(Map<String, Object> out, List<Map<String, Object>> steps,
                                        Map<String, Object> findings, List<String> missing,
                                        String login, String authValue, String authEvidence,
                                        String loginDetail, String loginEvidence, int loginConf,
                                        String home, boolean homeAuto, String finalUrl, List<String> chain,
                                        boolean finalIsLogin, boolean loginTried, boolean loginSuccess,
                                        boolean hasCred) {
        // 兼容重载：无详细参数的简版入口
        finishBrowserDiagnosis(out, steps, findings, missing, login, authValue, authEvidence,
                loginDetail, loginEvidence, loginConf, home, homeAuto, finalUrl, chain,
                finalIsLogin, loginTried, loginSuccess);
    }

    private void finishBrowserDiagnosis(Map<String, Object> out, List<Map<String, Object>> steps,
                                        Map<String, Object> findings, List<String> missing,
                                        String login, String authValue, String authEvidence,
                                        String loginDetail, String loginEvidence, int loginConf,
                                        String home, boolean homeAuto, String finalUrl, List<String> chain,
                                        boolean finalIsLogin, boolean loginTried, boolean loginSuccess) {
        String level, headline, action;
        if (loginTried && !loginSuccess) {
            level = "warn";
            headline = "浏览器已捕获登录接口，但用提供的账号密码认证未通过（" + abbrev(loginDetail, 70) + "）。";
            action = "核对账号密码、登录接口与字段名；该接口可能需验证码或浏览器环境的额外参数。";
        } else if (!blank(login) && loginSuccess) {
            level = "ok";
            headline = "浏览器分析完成：登录认证服务 " + login + "（授权 " + (blank(authValue) ? "未识别" : authValue)
                    + "），账号密码认证已通过。";
            action = "";
        } else if (!blank(login)) {
            level = "warn";
            headline = "浏览器分析完成：登录认证服务 " + login + "（授权 "
                    + (blank(authValue) ? "未识别" : authValue) + "，来源 " + abbrev(loginEvidence, 50) + "）。";
            action = hasCred ? "可用当前配置做「连接测试」验证；认证失败时核对字段名与凭证。"
                    : "填写用户名与密码后重新探测，可实测认证是否成功。";
        } else {
            level = "warn";
            headline = "浏览器分析完成，但未捕获登录接口，该站点可能无需认证或登录需在页面中手动触发。";
            action = blank(c_homeUrl(findings)) ? "首页由 ip:port 自动推导，请确认是业务入口；必要时配置真实首页。"
                    : "确认页面是否含登录表单，或手动填写登录地址。";
        }

        Map<String, Object> diagnosis = new LinkedHashMap<String, Object>();
        diagnosis.put("level", level);
        diagnosis.put("headline", headline);
        diagnosis.put("action", action);
        Map<String, Object> homeInfo = new LinkedHashMap<String, Object>();
        homeInfo.put("url", home);
        homeInfo.put("auto", homeAuto);
        homeInfo.put("status", 0);
        homeInfo.put("finalUrl", blank(finalUrl) ? home : finalUrl);
        homeInfo.put("redirected", chain != null && !chain.isEmpty());
        homeInfo.put("note", finalIsLogin ? "首页重定向到登录页：" + finalUrl : "浏览器渲染分析");
        diagnosis.put("home", homeInfo);
        diagnosis.put("redirectChain", chain == null ? java.util.Collections.emptyList() : chain);
        Map<String, Object> loginInfo = new LinkedHashMap<String, Object>();
        loginInfo.put("url", blank(login) ? "" : login);
        loginInfo.put("source", blank(login) ? "" : "浏览器分析");
        loginInfo.put("confidence", loginConf);
        loginInfo.put("strategy", blank(authValue) ? "" : authValue);
        loginInfo.put("strategySource", blank(authValue) ? "" : "浏览器分析");
        loginInfo.put("result", loginTried ? (loginSuccess ? "success" : "fail") : "skip");
        loginInfo.put("detail", blank(loginDetail) ? "" : abbrev(loginDetail, 100));
        diagnosis.put("login", loginInfo);
        diagnosis.put("todos", missing == null ? java.util.Collections.emptyList() : missing);
        out.put("diagnosis", diagnosis);
        out.put("summary", headline);
        out.put("steps", steps);
        out.put("findings", findings);
        out.put("missing", missing);
        out.put("confidence", confidence(findings));
    }

    private static String c_homeUrl(Map<String, Object> findings) {
        Object n = findings.get("homeUrl");
        return n instanceof Map ? str(((Map<?, ?>) n).get("value")) : "";
    }

    /** 页面分析运行概况（前端可选展示，不影响诊断卡）。 */
    private Map<String, Object> pageAnalysisView(PageAnalysisResult pr, long elapsedMs, List<String> logs) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("usedBrowser", pr.usedBrowser);
        m.put("finalUrl", pr.finalUrl);
        m.put("apiCount", pr.items.size());
        m.put("interactionCount", pr.interactionCount);
        m.put("frameCount", pr.frameCount);
        m.put("canceledRequests", pr.canceledRequests);
        m.put("elapsedMs", elapsedMs);
        m.put("error", pr.error == null ? "" : pr.error);
        m.put("logs", logs.size() > 30 ? logs.subList(logs.size() - 30, logs.size()) : logs);
        return m;
    }

    /** 有凭证时先登录一次，把会话（Cookie/Token）注入浏览器；失败不阻断后续匿名分析。 */
    private SessionState tryPreLogin(WebConnector c, String login, List<Map<String, Object>> steps) {
        LoginSpec spec = new LoginSpec();
        spec.url = login;
        spec.username = c.loginUsername;
        spec.password = c.plainLoginPassword();
        spec.tokenField = firstNonBlank(c.tokenField, "token");
        spec.tokenName = firstNonBlank(c.keyName, "Authorization");
        spec.tokenPlacement = firstNonBlank(c.keyPlacement, "header");
        spec.tokenPrefix = c.keyPrefix;
        spec.presetToken = c.key;
        spec.headers = mergeConnectorHeaders(c);
        spec.timeoutSeconds = READ_SEC;
        spec.businessSuccessField = "success";
        spec.type = "json";
        try {
            SessionState st = LoginHelper.login(spec);
            step(steps, "预登录", st.loggedIn ? "ok" : "warn", SRC_CONFIG, st.loggedIn ? 80 : 30,
                    (st.loggedIn ? "预登录成功，浏览器将带认证态分析" : "预登录未通过，浏览器按匿名分析：")
                            + abbrev(st.message, 80), login);
            return st;
        } catch (Exception e) {
            step(steps, "预登录", "warn", SRC_CONFIG, 20, "预登录异常，浏览器按匿名分析：" + abbrev(msgOf(e), 80), login);
            return null;
        }
    }

    /** 登录接口推断结果。 */
    private static final class LoginGuess {
        String url = "";
        String userField = "";
        String passField = "";
        String auth = "";
        String authEvidence = "";
        String loginEvidence = "";
        int authConf = 0;
        int loginConf = 0;
        boolean jsonBody = true;
    }

    /**
     * 从页面分析收集的接口里推断登录接口、字段名与授权方式。
     * 证据优先级：交互期真实请求（source 含 INTERACTION）> 捕获的 form > 静态链接；
     * 取消的请求同样是"浏览器真实会提交"的一手证据。
     */
    private LoginGuess guessLoginFromApis(List<PageApi> items, String filledLogin) {
        LoginGuess g = new LoginGuess();
        if (items == null || items.isEmpty()) return g;
        PageApi best = null;
        int bestScore = -1;
        for (PageApi a : items) {
            if (a == null || blank(a.url)) continue;
            if (!wanted(a.url, a.source, a.kind)) continue;
            int score = loginScore(a);
            if (score > bestScore) { bestScore = score; best = a; }
        }
        if (best != null) {
            g.url = best.url;
            g.loginEvidence = "页面分析捕获 " + best.method + " " + abbrev(best.url, 90)
                    + "（" + (blank(best.sourceLabel) ? best.source : best.sourceLabel) + "）";
            g.loginConf = bestScore >= 80 ? 92 : (bestScore >= 55 ? 78 : 62);
            g.userField = fieldOf(best.params, true);
            g.passField = fieldOf(best.params, false);
            g.jsonBody = jsonBody(best);
            g.auth = authOf(best, filledLogin, g);
        }
        // 兜底：没有任何登录样接口时，若填了登录地址则保留（但只给低可信、来源 config）
        if (blank(g.url)) {
            g.auth = anonymousOrCatalog(filledLogin);
            g.authEvidence = g.auth.equals("none") ? "页面未发现登录请求，且首页匿名可访问" : "页面分析未捕获登录请求";
        }
        return g;
    }

    private static boolean wanted(String url, String source, String kind) {
        String u = url.toLowerCase(Locale.ROOT);
        boolean loginish = u.contains("login") || u.contains("signin") || u.contains("sign-in")
                || u.contains("logon") || u.contains("/auth") || u.contains("token") || u.contains("session");
        return loginish || "FORM".equals(kind);
    }

    private static int loginScore(PageApi a) {
        int s = 0;
        String src = a.source == null ? "" : a.source.toUpperCase(Locale.ROOT);
        if (src.contains("INTERACTION")) s += 40;      // 交互触发的请求最可信
        if (src.contains("BROWSER")) s += 10;
        if ("POST".equalsIgnoreCase(a.method)) s += 20;
        if (!a.params.isEmpty()) s += 15;
        String u = a.url.toLowerCase(Locale.ROOT);
        if (u.contains("login") || u.contains("signin") || u.contains("logon")) s += 15;
        if (u.contains("/auth") || u.contains("token") || u.contains("session")) s += 8;
        return s;
    }

    private static String fieldOf(List<ParamDetail> params, boolean user) {
        if (params == null) return "";
        for (ParamDetail p : params) {
            String n = p.name == null ? "" : p.name.toLowerCase(Locale.ROOT);
            if (user && (n.contains("user") || n.contains("account") || n.contains("uname")
                    || n.contains("email") || n.equals("name"))) return p.name;
            if (!user && (n.contains("pass") || n.equals("pwd") || n.contains("password"))) return p.name;
        }
        return "";
    }

    private static boolean jsonBody(PageApi a) {
        String ct = a.contentType == null ? "" : a.contentType.toLowerCase(Locale.ROOT);
        if (!blank(ct)) return ct.contains("json");
        String raw = a.postDataRaw == null ? "" : a.postDataRaw.trim();
        return raw.startsWith("{") || raw.startsWith("[");
    }

    /** 从登录接口的请求头/参数推断授权方式。 */
    private static String authOf(PageApi a, String filledLogin, LoginGuess g) {
        String tokenHeader = "";
        if (a.headers != null) {
            for (NameValue h : a.headers) {
                String n = h.name == null ? "" : h.name.toLowerCase(Locale.ROOT);
                if ("authorization".equals(n) || n.contains("token") || n.contains("api-key") || n.contains("apikey")) {
                    tokenHeader = h.name;
                    break;
                }
            }
        }
        if (!blank(tokenHeader)) {
            g.authEvidence = "登录请求携带鉴权头 " + tokenHeader;
            g.authConf = 88;
            return tokenHeader.toLowerCase().contains("api") ? "api-key" : "token-header";
        }
        for (ParamDetail p : a.params) {
            String n = p.name == null ? "" : p.name.toLowerCase(Locale.ROOT);
            if (n.contains("token") || n.contains("apikey") || n.contains("api_key")) {
                g.authEvidence = "登录请求携带参数 " + p.name;
                g.authConf = 80;
                return n.contains("api") ? "api-key" : "token-header";
            }
        }
        // 有登录请求但没显式鉴权头/参数：按提交体形态给 form-cookie / json
        g.authEvidence = g.jsonBody ? "登录接口以 JSON 提交，响应通常含 Token" : "登录接口以表单提交，通常建立 Cookie 会话";
        g.authConf = 70;
        return g.jsonBody ? "token-header" : "form-cookie";
    }

    private static String anonymousOrCatalog(String filledLogin) {
        return "none";
    }

    private static List<CrawlOptions.Header> mergeConnectorHeaders(WebConnector c) {
        List<CrawlOptions.Header> list = new ArrayList<CrawlOptions.Header>();
        if (c.headers == null) return list;
        for (com.omni.business.assistance.transfer.model.TransferConfig.Param p : c.headers) {
            if (p == null || !p.enabled || blank(p.name)) continue;
            list.add(new CrawlOptions.Header(p.name.trim(), p.value == null ? "" : p.value));
        }
        return list;
    }

    private static String msgOf(Throwable e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    /** 把 zprobe findings 的枚举来源归一成前端小写字面量（config/probe/cross/catalog/derived）。 */
    private static Map<String, Object> lowerFindings(Object raw) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (!(raw instanceof Map)) return out;
        for (Map.Entry<?, ?> e : ((Map<?, ?>) raw).entrySet()) {
            Object v = e.getValue();
            if (!(v instanceof Map)) continue;
            Map<String, Object> f = new LinkedHashMap<String, Object>((Map<String, Object>) v);
            Object src = f.get("source");
            if (src != null) f.put("source", lower(String.valueOf(src)));
            out.put(String.valueOf(e.getKey()), f);
        }
        return out;
    }

    /** 把 zprobe steps 归一成前端结构（source 转小写）。 */
    private static List<Map<String, Object>> lowerSteps(Object raw) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        if (!(raw instanceof List)) return out;
        for (Object o : (List<?>) raw) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> s = new LinkedHashMap<String, Object>((Map<String, Object>) o);
            Object src = s.get("source");
            if (src != null) s.put("source", lower(String.valueOf(src)));
            out.add(s);
        }
        return out;
    }

    private static List<String> strList(Object raw) {
        List<String> out = new ArrayList<String>();
        if (!(raw instanceof List)) return out;
        for (Object o : (List<?>) raw) if (o != null) out.add(String.valueOf(o));
        return out;
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** 用 zprobe 已发现的登录接口做一次真实登录验证（不重新探测页面）。 */
    private Map<String, Object> verifyLoginOnce(WebConnector c, String login, String userField,
                                                String passField, String verifyHome,
                                                List<Map<String, Object>> steps,
                                                Map<String, Object> findings, List<String> missing) {
        return verifyLoginOnce(c, login, userField, passField, verifyHome, steps, findings, missing,
                "zprobe 探测", "zprobe", true);
    }

    /** 用已发现的登录接口做一次真实登录验证；jsonBody=false 时按表单提交。 */
    private Map<String, Object> verifyLoginOnce(WebConnector c, String login, String userField,
                                                String passField, String verifyHome,
                                                List<Map<String, Object>> steps,
                                                Map<String, Object> findings, List<String> missing,
                                                boolean jsonBody) {
        return verifyLoginOnce(c, login, userField, passField, verifyHome, steps, findings, missing,
                "浏览器分析", "browser", jsonBody);
    }

    private Map<String, Object> verifyLoginOnce(WebConnector c, String login, String userField,
                                                String passField, String verifyHome,
                                                List<Map<String, Object>> steps,
                                                Map<String, Object> findings, List<String> missing,
                                                String sourceLabel, String extractFrom, boolean jsonBody) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("attempted", true);
        out.put("url", login);
        out.put("urlSource", sourceLabel);
        out.put("extractFrom", extractFrom);
        LoginSpec spec = new LoginSpec();
        spec.url = login;
        spec.username = c.loginUsername;
        spec.password = c.plainLoginPassword();
        spec.tokenField = firstNonBlank(c.tokenField, "token");
        spec.tokenName = firstNonBlank(c.keyName, "Authorization");
        spec.timeoutSeconds = READ_SEC;
        spec.businessSuccessField = "success";
        spec.type = jsonBody ? "json" : "form";
        String verifyTarget = contextRoot(verifyHome);
        if (!blank(verifyTarget)) {
            spec.verifyUrl = verifyTarget;
            spec.verifyMethod = "GET";
            spec.verifyExpectAuthenticated = false;
        }
        try {
            SessionState st = LoginHelper.login(spec);
            out.put("result", st.loggedIn ? "success" : "fail");
            out.put("detail", st.message);
            out.put("authMode", nullToEmpty(st.authMode));
            out.put("cookies", st.cookies.size());
            out.put("hasToken", st.hasToken());
            out.put("businessChecked", true);
            out.put("verifyAttempted", st.verifyAttempted);
            out.put("verifyStatus", st.verifyStatus);
            out.put("verifyPassed", st.verifyPassed);
            if (st.loggedIn) {
                step(steps, "登录验证", "ok", SRC_PROBE, 96,
                        "用 zprobe 发现的登录接口真实登录成功（Cookie " + st.cookies.size()
                                + "，Token " + (st.hasToken() ? "有" : "无") + "）", login);
                String verified = st.hasToken() ? "token-header" : (st.cookies.isEmpty() ? "" : "form-cookie");
                if (!blank(verified)) findings.put("authStrategy", finding(verified, SRC_PROBE, 96, "真实登录验证"));
            } else {
                step(steps, "登录验证", "fail", SRC_PROBE, 0,
                        "真实登录失败：" + abbrev(st.message, 100), login);
                missing.add("真实登录失败：" + abbrev(st.message, 120)
                        + "。核对账号密码、字段名与授权方式；必要时把登录类型改为表单提交。");
            }
        } catch (Exception e) {
            out.put("result", "fail");
            out.put("detail", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            step(steps, "登录验证", "fail", SRC_PROBE, 0,
                    "登录异常：" + abbrev(str(out.get("detail")), 100), login);
        }
        return out;
    }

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

        String derivedHome = baseUrl(c);
        String home = firstNonBlank(c.homeUrl, derivedHome);
        boolean homeAuto = blank(c.homeUrl) && !blank(derivedHome); // 未配置首页，自动用 ip:port
        String login = firstNonBlank(c.loginUrl, "");
        String host = firstNonBlank(c.ip, c.address, "127.0.0.1");
        int port = c.port > 0 ? c.port : 80;

        // 智能诊断上下文：首页来源/是否重定向/最终地址，供结论层直接引用
        Map<String, Object> homeInfo = new LinkedHashMap<String, Object>();
        homeInfo.put("url", home);
        homeInfo.put("auto", homeAuto);
        homeInfo.put("status", 0);
        homeInfo.put("finalUrl", home);
        homeInfo.put("redirected", false);
        homeInfo.put("note", "");

        // ---------- 步骤 1：首页探测 ----------
        HttpResult homeResp = null;
        String finalHome = home;
        String httpAuth = null;
        if (blank(home)) {
            step(steps, "首页探测", "skip", SRC_CONFIG, 0,
                    "未配置首页，且无法从主机/端口拼出可用地址", "");
            missing.add("缺少首页地址：请填写首页地址（homeUrl），或填写可解析的主机与端口。");
            homeInfo.put("note", "未配置首页且无法从 ip:port 推导");
        } else {
            homeResp = httpGet(home, false);
            homeInfo.put("status", homeResp.status);
            if (homeResp.ok) {
                finalHome = blank(homeResp.finalUrl) ? home : homeResp.finalUrl;
                boolean redirected = !home.equalsIgnoreCase(finalHome);
                httpAuth = homeResp.wwwAuthenticate;
                step(steps, "首页探测", "ok", SRC_PROBE, 92,
                        "HTTP " + homeResp.status
                                + (homeAuto ? "；未配置首页，自动使用 ip:port " + home : "")
                                + (redirected ? "；重定向到最终首页 " + finalHome : "")
                                + (blank(homeResp.title) ? "" : "，标题“" + abbrev(homeResp.title, 40) + "”"),
                        finalHome);
                // 首页地址来源：用户填了就是 config（未改），被重定向改写则标注 probe
                findings.put("homeUrl", finding(home, homeAuto ? SRC_DERIVED : SRC_CONFIG,
                        homeAuto ? 60 : 100,
                        homeAuto ? "未配置首页，由主机:端口自动推导并验证" : "来自弹窗填写"));
                if (redirected) {
                    findings.put("homeUrlFinal", finding(finalHome, SRC_PROBE, 92,
                            "跟随重定向后的真实首页" + (looksLikeLogin(finalHome) ? "（登录认证入口）" : "")));
                    homeInfo.put("note", "请求被重定向，真实首页为 " + finalHome
                            + (looksLikeLogin(finalHome) ? "，该地址即登录认证服务入口" : ""));
                } else {
                    homeInfo.put("note", homeAuto ? "未配置首页，已自动使用 ip:port 访问成功" : "首页可访问");
                }
                homeInfo.put("finalUrl", finalHome);
                homeInfo.put("redirected", redirected);
            } else if (homeResp.status == 404) {
                // 404 是最常见的「首页没配」信号：根路径不是应用首页，给出可操作的填写示例
                step(steps, "首页探测", "fail", SRC_PROBE, 0,
                        "HTTP 404：根路径不是应用首页（" + home + "）", "");
                findings.put("homeUrl", finding(home, homeAuto ? SRC_DERIVED : SRC_CONFIG,
                        homeAuto ? 60 : 100, "HTTP 404，根路径不可用"));
                missing.add("首页返回 HTTP 404：根路径没有页面，请在配置中填写首页地址（如 http://"
                        + host + ":" + port + "/业务路径），再重新探测。");
                homeInfo.put("note", "HTTP 404：根路径不是应用首页，请配置首页地址");
            } else {
                step(steps, "首页探测", "fail", SRC_PROBE, 0, homeResp.error, "");
                findings.put("homeUrl", finding(home, homeAuto ? SRC_DERIVED : SRC_CONFIG,
                        homeAuto ? 60 : 100, "来自填写/推导，但探测未能访问"));
                missing.add("首页地址不可访问（" + abbrev(homeResp.error, 90)
                        + "）：请检查地址、协议(http/https)、主机与端口。");
                homeInfo.put("note", abbrev(homeResp.error, 90));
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

        // 步骤 2b：首页只给出登录链接（没有表单/JS 提交）时，"点击"这个链接，
        // 访问登录落地页再分析一次，拿到真正的登录接口与字段名，而不是停在入口链接上。
        if (page.fromLink && !blank(page.loginUrl)) {
            HttpResult landing = httpGet(page.loginUrl, true);
            if (landing.ok && !blank(landing.body)) {
                PageFacts deeper = analyzePage(landing.body, blank(landing.finalUrl) ? page.loginUrl : landing.finalUrl);
                if (!blank(deeper.loginUrl) && (deeper.formFound || deeper.loginFromJs)) {
                    step(steps, "点击登录入口", "ok", SRC_PROBE, 88,
                            "跟随登录链接 " + page.loginUrl + " 到达登录页，从落地页提取到真实提交接口 " + deeper.loginUrl,
                            deeper.loginUrl);
                    deeper.loginEvidence = "点击登录入口后分析落地页：" + deeper.loginEvidence;
                    page = deeper;
                } else {
                    step(steps, "点击登录入口", "warn", SRC_PROBE, 55,
                            "已访问登录链接 " + page.loginUrl + "，但落地页未提取到更精确的接口，暂用链接地址",
                            page.loginUrl);
                }
            }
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

        // ---------- 智能诊断结论：只给「现在是什么状态 + 下一步做什么」 ----------
        // 判定为阻塞状态时，action 是明确的单步操作；其余只给必要信息，不堆砌探测流水账。
        String level;      // ok / warn / error
        String headline;   // 一句话现状
        String action;     // 下一步（可为空）
        String loginResult = str(loginAttempt.get("result"));
        boolean loginSuccess = "success".equals(loginResult);
        boolean loginTried = Boolean.TRUE.equals(loginAttempt.get("attempted"));
        boolean homeOk = homeResp != null && homeResp.ok;

        if (homeResp != null && homeResp.status == 404) {
            level = "error";
            headline = "首页返回 404（" + home + "），根路径不是站点首页。";
            action = "在配置里填写真实首页地址（如 http://" + host + ":" + port
                    + "/业务路径），再重新探测；若站点会跳登录页，也可直接填登录地址。";
        } else if (homeResp == null || !homeOk) {
            level = "error";
            headline = "首页无法访问（" + home + "）：" + abbrev(homeResp == null ? "" : homeResp.error, 80) + "。";
            action = "检查主机、端口与协议（http/https）；确认服务已启动后再探测。";
        } else if (loginTried && !loginSuccess) {
            level = "warn";
            headline = "服务可访问，但用提供的账号密码认证未通过（"
                    + abbrev(str(loginAttempt.get("detail")), 70) + "）。";
            action = loginMissingHint(loginAttempt, page);
        } else if (!blank(login)) {
            level = loginSuccess ? "ok" : "warn";
            StringBuilder h = new StringBuilder("服务可访问，登录认证服务为 ").append(login)
                    .append("（").append(sourceLabel(loginSource)).append("，授权 ")
                    .append(blank(authValue) ? "未识别" : authValue).append("）。");
            if (loginSuccess) h.append("账号密码认证已通过");
            else h.append("认证 ").append(sourceLabel(authSource)).append(" 推断，未做登录验证");
            headline = h.toString();
            action = loginSuccess ? "" : "填写用户名与密码后重新探测，可实测认证是否成功；"
                    + "或直接用当前配置做「连接测试」。";
        } else {
            level = "warn";
            headline = "服务可访问，但未发现登录接口，可能无需认证或首页不是登录入口。";
            action = blank(c.homeUrl) ? "首页由 ip:port 自动推导，可能不是业务入口；请配置真实首页地址后再探测。"
                    : "确认首页是否含登录表单，或手动填写登录地址。";
        }

        Map<String, Object> diagnosis = new LinkedHashMap<String, Object>();
        diagnosis.put("level", level);
        diagnosis.put("headline", headline);
        diagnosis.put("action", action);
        diagnosis.put("home", homeInfo);
        // 重定向链：让「首页被跳到哪个登录认证服务」可见
        diagnosis.put("redirectChain", homeResp == null ? java.util.Collections.emptyList() : homeResp.redirects);
        Map<String, Object> loginInfo = new LinkedHashMap<String, Object>();
        loginInfo.put("url", blank(login) ? "" : login);
        loginInfo.put("source", blank(login) ? "" : sourceLabel(loginSource));
        loginInfo.put("confidence", blank(login) ? 0 : loginConfidence);
        loginInfo.put("strategy", blank(authValue) ? "" : authValue);
        loginInfo.put("strategySource", blank(authValue) ? "" : sourceLabel(authSource));
        loginInfo.put("result", loginTried ? loginResult : "skip");
        loginInfo.put("detail", loginTried ? abbrev(str(loginAttempt.get("detail")), 100) : "未提交账号密码，跳过登录验证");
        diagnosis.put("login", loginInfo);
        // 真正的待办只保留无法自动完成的项，去掉"通用检查"类噪声
        List<String> todos = new ArrayList<String>();
        for (String m : missing) {
            if (!blank(m)) todos.add(m);
        }
        diagnosis.put("todos", todos);
        out.put("diagnosis", diagnosis);

        // 兼容旧字段：summary 用一句话结论，不再输出流水账
        out.put("summary", headline);
        out.put("steps", steps);
        out.put("findings", findings);
        out.put("missing", missing);
        return out;
    }

    /** 认证失败时，按登录尝试的返回提炼「具体缺什么」，避免输出一大段原始报文。 */
    private static String loginMissingHint(Map<String, Object> loginAttempt, PageFacts page) {
        String detail = str(loginAttempt.get("detail")).toLowerCase(Locale.ROOT);
        if (detail.contains("验证码") || detail.contains("captcha")) {
            return "登录需要验证码：请在配置里补充验证码字段或改用 API Key / Token 授权方式。";
        }
        if (detail.contains("401") || detail.contains("403") || detail.contains("密码")
                || detail.contains("password") || detail.contains("失败") || detail.contains("fail")) {
            return "核对账号密码是否正确；若用户名/密码字段名探测不准，请在配置里手动指定字段名（当前 "
                    + (blank(page.usernameField) ? "未识别" : page.usernameField) + " / "
                    + (blank(page.passwordField) ? "未识别" : page.passwordField) + "）。";
        }
        if (detail.contains("重定向") || detail.contains("登录页") || detail.contains("跳")) {
            return "登录接口可能不是真实提交地址：确认配置里的登录地址是接口（API）而非登录页面 URL。";
        }
        return "核对账号密码；必要时手动指定登录接口、字段名与授权方式后重试。";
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
                        p.fromLink = true; // 来自登录链接，需进一步"点击"跟进拿真实提交接口
                        p.loginEvidence = "页面登录链接 <a href>";
                        break;
                    }
                }
            }
            // 2b) 登录按钮：从 <button> 的 onclick / data-url / 文本里找跳转或提交线索
            if (blank(p.loginUrl)) {
                String btn = loginFromButtons(doc, baseUrl);
                if (!blank(btn)) {
                    p.loginUrl = btn;
                    p.formFound = false;
                    p.fromLink = true;
                    p.loginEvidence = "页面登录按钮（onclick/data 属性或文本）";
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
                p.fromLink = false;
                p.noAction = false;
                p.formFound = true; // JS fetch 登录通常发 JSON，登录尝试仍按需要先探测
                p.loginEvidence = "页面 JS fetch/apiUrl 调用（真实交互登录接口）";
            }
        }
        if (blank(p.loginUrl) && p.noAction) {
            // JS 也没找到真实接口，才回退当前页地址，并明确标注不可靠
            p.loginUrl = blank(baseUrl) ? "" : baseUrl;
            p.fromLink = false;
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
        // 先扫内联 <script>（很多站点把登录fetch写在页面里）
        Elements inline = doc.select("script:not([src])");
        for (Element s : inline) {
            String found = extractLoginPathFromJs(s.data());
            if (!blank(found)) return absolute(found, baseUrl);
        }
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

    /** 从登录<button>的 onclick / data-* / 文本里提取可能的登录跳转地址或接口路径。 */
    private static String loginFromButtons(Document doc, String baseUrl) {
        Elements btns = doc.select("button,input[type=button],input[type=submit],[role=button]");
        for (Element b : btns) {
            String text = firstNonBlank(b.text(), b.attr("value"), b.attr("aria-label"));
            boolean isLogin = looksLikeLogin(text) || looksLikeLogin(b.attr("id"))
                    || looksLikeLogin(b.className());
            if (!isLogin) continue;
            // 优先 onclick / data-url / data-href / formaction 中的 URL
            String[] attrs = {"onclick", "data-url", "data-href", "data-target", "formaction", "href"};
            for (String a : attrs) {
                String raw = b.attr(a);
                if (blank(raw)) continue;
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("(['\"])(/[^'\"]+|https?://[^'\"]+)\\1")
                        .matcher(raw);
                if (m.find()) return absolute(m.group(2), baseUrl);
                if (looksLikeLogin(raw)) return absolute(raw, baseUrl);
            }
        }
        return "";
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

    /** 轻量 GET：手动跟随重定向并记录跳转链，记录状态码/最终 URL/标题/挑战头/正文（截断）。 */
    private HttpResult httpGet(String url, boolean withBody) {
        HttpResult r = new HttpResult();
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(CONNECT_SEC))
                    .followRedirects(HttpClient.Redirect.NEVER) // 手动跟随，记录重定向链
                    .build();
            String current = url;
            HttpResponse<String> resp = null;
            for (int hop = 0; hop < 6; hop++) {
                HttpRequest req = HttpRequest.newBuilder(URI.create(current))
                        .timeout(Duration.ofSeconds(READ_SEC))
                        .header("User-Agent", UA)
                        .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                        .GET().build();
                resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int st = resp.statusCode();
                if ((st == 301 || st == 302 || st == 303 || st == 307 || st == 308)) {
                    String loc = firstHeader(resp, "Location");
                    if (blank(loc)) break;
                    String next = absolute(loc, current);
                    if (blank(next) || next.equalsIgnoreCase(current)) break;
                    r.redirects.add(next);
                    r.redirected = true;
                    current = next;
                    continue; // 跟随到最终地址
                }
                break; // 非重定向：拿到真实响应
            }
            if (resp == null) { r.ok = false; r.error = "无响应"; return r; }
            r.status = resp.statusCode();
            r.finalUrl = resp.uri() == null ? current : resp.uri().toString();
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
    /** 取字符串，null 或空白时返回默认值。 */
    private static String str(Object v, String def) {
        String s = str(v);
        return blank(s) ? (def == null ? "" : def) : s;
    }

    /** 首页 GET 结果。 */
    private static final class HttpResult {
        int status;
        boolean ok;
        String finalUrl = "";
        String title = "";
        String wwwAuthenticate = "";
        String body = "";
        String error = "";
        /** 是否发生过重定向（最终 URL 与请求 URL 不同） */
        boolean redirected = false;
        /** 重定向链，如 ["/", "/login", "/login/index.html"] */
        List<String> redirects = new ArrayList<String>();
    }

    /** 页面分析提取到的事实。 */
    private static final class PageFacts {
        boolean formFound;
        boolean noAction;
        /** 登录地址来自登录链接（而非表单/JS），需进一步点击跟进 */
        boolean fromLink;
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
