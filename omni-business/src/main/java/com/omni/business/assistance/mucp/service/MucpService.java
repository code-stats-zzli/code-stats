package com.omni.business.assistance.mucp.service;

import com.omni.framework.ext.mucp.MucpConfig;
import com.omni.framework.ext.mucp.builder.MucpSessionBuilder;
import com.omni.framework.ext.mucp.catalog.MucpCatalog;
import com.omni.framework.ext.mucp.connector.Connector;
import com.omni.framework.ext.mucp.connector.MucpConnection;
import com.omni.framework.ext.mucp.error.MucpErrorCode;
import com.omni.framework.ext.mucp.error.MucpException;
import com.omni.framework.ext.mucp.connector.web.WebSession;
import com.omni.framework.ext.mucp.message.CapabilityInvocation;
import com.omni.framework.ext.mucp.message.MucpSession;
import com.omni.framework.ext.mucp.probe.ProbeRequest;
import com.omni.framework.ext.mucp.probe.ProbeVerdict;
import com.omni.framework.ext.mucp.resolver.EndpointFacts;
import com.omni.framework.ext.mucp.spec.EndpointSpec;
import com.omni.framework.ext.mucp.util.JsonUtil;
import com.omni.framework.ext.mucp.util.YamlConfigLoader;
import com.omni.framework.spring.annotation.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.HttpCookie;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * MUCP 应用服务：业务层唯一入口，把框架的探测/连接/会话能力暴露给 Web 层。
 *
 * <p>框架本身只提供零件（目录、探测引擎、建连编排、会话管理器），本类负责把这些零件
 * 组装成一条可被上层调用的链路，并收口三件事：
 * <ol>
 *   <li><b>配置一次加载</b>：内置目录 + 可选用户覆盖，进程内复用一份只读配置；</li>
 *   <li><b>探测与连接分离</b>：{@link #probe} 只读、不建连；{@link #connect} 才走六阶段建连；</li>
 *   <li><b>会话托管</b>：连接成功后立即交给会话管理器，上层只拿 sessionId 执行能力。</li>
 * </ol>
 *
 * <p>凭证只接受引用（credentialRef），明文不进 URL、不进日志、不进错误信封。</p>
 */
@Service
public class MucpService {

    private static final Logger LOG = LoggerFactory.getLogger(MucpService.class);

    /** 自研 IoC 不支持 @PostConstruct，用双重检查懒加载；配置进程内只有一份。 */
    private static volatile MucpConfig shared;
    private static volatile MucpSessionBuilder builder;

    private MucpConfig config() {
        MucpConfig result = shared;
        if (result == null) {
            synchronized (MucpService.class) {
                result = shared;
                if (result == null) {
                    String path = System.getProperty("mucp.config");
                    result = (path == null || path.trim().isEmpty())
                            ? YamlConfigLoader.loadFromClasspath(YamlConfigLoader.BUILTIN_CATALOG)
                            : YamlConfigLoader.load(path);
                    // 系统属性覆盖：配置文件默认 LIVE，无网/演示环境可用 -Dmucp.mock=true 切 MOCK
                    String mock = System.getProperty("mucp.mock");
                    if (mock != null && !mock.trim().isEmpty()) {
                        result.setMock(Boolean.parseBoolean(mock.trim()));
                        result.probeEngine();
                    }
                    shared = result;
                    LOG.info("MUCP 配置就绪: path={} connectors={} drivers={}",
                            result.getConfigPath(), result.getCatalog().connectors().size(),
                            result.getCatalog().drivers().size());
                }
            }
        }
        return result;
    }

    private MucpSessionBuilder builder() {
        MucpSessionBuilder result = builder;
        if (result == null) {
            synchronized (MucpService.class) {
                result = builder;
                if (result == null) {
                    result = new MucpSessionBuilder(config());
                    builder = result;
                }
            }
        }
        return result;
    }

    /**
     * 只读探测：回答"这个端点背后是什么系统"，不建连、不认证、不创建会话。
     *
     * <p>与建连共用同一条 RESOLVE 规则，因此探测结论和真正建连看到的事实一致；
     * 上层可以在探测后把结果展示给用户确认，再决定是否 connect。</p>
     */
    public Map<String, Object> probe(String url, Properties props) throws MucpException {
        MucpConfig cfg = config();
        EndpointSpec spec = EndpointSpec.of("probe", url, props);
        EndpointFacts facts = resolve(spec, cfg);
        ProbeVerdict verdict = cfg.probeEngine().probe(ProbeRequest.of(facts, cfg.runtime()));

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("endpoint", facts.getHost() + ":" + facts.getPort());
        result.put("connector", facts.getConnectorId());
        result.put("system", facts.getSystemKey());
        result.put("protocol", facts.getProtocol());
        result.put("recognized", verdict.isRecognized());
        result.put("verdictSystem", verdict.getSystemKey());
        result.put("confidence", verdict.getConfidence());
        result.put("probeId", verdict.getProbeId());
        result.put("evidence", verdict.getEvidence());
        result.put("sources", facts.getSources());
        return result;
    }

    /**
     * 系统型号在 MUCP 目录里的静态画像：协议 / 授权类型 / 默认主机 / 默认端口。
     *
     * <p>智能探测把「指纹看到的（probe）」与「目录登记的（profile）」合并展示，
     * 让界面能列出登录接口 / 授权类型 / 系统类型，且全部取自 MUCP 目录而非前端臆造。
     * 只读，不改动配置。</p>
     */
    public Map<String, Object> systemProfile(String connectorId, String systemKey) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (connectorId == null || systemKey == null) return out;
        MucpCatalog.System sys = config().getCatalog().system(connectorId, systemKey);
        if (sys == null) return out;
        out.put("system", sys.getKey());
        out.put("connector", sys.getConnectorId());
        out.put("protocol", sys.getProtocol() == null ? "" : sys.getProtocol());
        out.put("auth", sys.getAuth() == null ? "" : sys.getAuth());
        out.put("host", sys.getHost() == null ? "" : sys.getHost());
        out.put("ports", sys.getPorts() == null ? Collections.<Integer>emptyList() : sys.getPorts());
        return out;
    }

    private static String nullToEmpty(String s) { return s == null ? "" : s; }

    /**
     * 建立会话：框架六阶段 PARSE→RESOLVE→PROBE→VERIFY→LOAD→CONNECT 一条线走完，
     * 返回的 sessionId 即为上层操作凭证，能力入口随会话一起移交。
     */
    public Map<String, Object> connect(String url, Properties props) throws MucpException {
        MucpSession session = builder().build(EndpointSpec.of("connect", url, props));
        return sessionView(session);
    }

    /** 按已解析的端点事实建会话（配置端点走这条，跳过 PARSE/RESOLVE）。 */
    public Map<String, Object> connect(EndpointFacts facts) throws MucpException {
        return sessionView(builder().build(facts));
    }

    /**
     * 按结构化意图建会话：业务层四类连接器统一走这条，不再拼 URL 字符串。
     */
    public Map<String, Object> connect(EndpointSpec spec) throws MucpException {
        return sessionView(builder().build(spec));
    }

    /**
     * 结构化只读探测：返回统一探测视图，供业务层在真正建连前展示/判定。
     */
    public Map<String, Object> probe(EndpointSpec spec) throws MucpException {
        MucpConfig cfg = config();
        EndpointFacts facts = resolve(spec, cfg);
        com.omni.framework.ext.mucp.probe.ProbeVerdict verdict =
                cfg.probeEngine().probe(ProbeRequest.of(facts, cfg.runtime()));
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("endpoint", facts.getHost() + ":" + facts.getPort());
        result.put("connector", facts.getConnectorId());
        result.put("system", facts.getSystemKey());
        result.put("protocol", facts.getProtocol());
        result.put("recognized", verdict.isRecognized());
        result.put("verdictSystem", verdict.getSystemKey());
        result.put("confidence", verdict.getConfidence());
        result.put("evidence", verdict.getEvidence());
        result.put("sources", facts.getSources());
        return result;
    }

    /**
     * 建连并立即用一条只读能力验证"真的能用"，任一步失败则回收会话。
     *
     * <p>连接测试的核心：MUCP 建连成功只代表控制面握手完成，能力调用成功才证明数据面可用。
     * 失败时不留半开会话，避免连接测试反复调用后会话泄漏。</p>
     *
     * @param verifyCapability 验证能力名（database=query / ssh=exec / web=fetchPage / mail=listMessages）
     * @param verifyParams     验证能力参数（如 SELECT 1 / echo）
     */
    public Map<String, Object> connectAndVerify(EndpointSpec spec, String verifyCapability,
                                                Map<String, String> verifyParams) throws MucpException {
        MucpSession session = builder().build(spec);
        try {
            Map<String, Object> view = sessionView(session);
            if (verifyCapability == null || verifyCapability.trim().isEmpty()) {
                view.put("verified", false);
                return view;
            }
            CapabilityInvocation invocation = session.invoke(verifyCapability,
                    verifyParams == null ? Collections.<String, String>emptyMap() : verifyParams);
            Map<String, Object> verify = new LinkedHashMap<String, Object>();
            verify.put("capability", verifyCapability);
            verify.put("success", invocation.isSuccess());
            verify.put("data", invocation.getData());
            verify.put("error", invocation.getError());
            verify.put("elapsedMs", invocation.getElapsedMs());
            view.put("verify", verify);
            if (!invocation.isSuccess()) {
                throw new MucpException(MucpErrorCode.MUCP_CAPABILITY_HANDOFF_FAILED,
                        "MUCP 能力验证失败: " + invocation.getError());
            }
            view.put("verified", true);
            return view;
        } catch (MucpException e) {
            builder().sessionManager().close(session.getSessionId());
            throw e;
        } catch (RuntimeException e) {
            builder().sessionManager().close(session.getSessionId());
            throw new MucpException(MucpErrorCode.MUCP_CAPABILITY_HANDOFF_FAILED,
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
    }

    /** 取会话对象：网站分析要把 MUCP Web 会话的 Cookie/授权态交给爬虫复用。 */
    public MucpSession session(String sessionId) throws MucpException {
        return builder().session(sessionId);
    }

    /**
     * 把 MUCP Web 会话导成爬虫可复用的会话资料（Cookie + token + 授权方案）。
     *
     * <p>只读取授权态与原生句柄，不解析任何凭证库；token 原文只在进程内传给爬虫，
     * 不写日志、不回传浏览器。</p>
     */
    public Map<String, Object> webSessionView(String sessionId) throws MucpException {
        MucpSession session = session(sessionId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("sessionId", sessionId);
        result.put("connector", session.getConnector());
        result.put("systemType", session.getSystemType());
        result.put("authScheme", session.getAuthScheme());
        result.put("authenticated", false);
        if (session.connection() == null || !(session.connection().nativeHandle() instanceof WebSession)) {
            return result;
        }
        WebSession web = (WebSession) session.connection().nativeHandle();
        com.omni.framework.ext.mucp.auth.AuthState state = web.authState();
        if (state == null || !state.present()) {
            return result;
        }
        result.put("authenticated", true);
        result.put("scheme", state.scheme().code());
        result.put("value", state.value());
        result.put("header", state.header());
        result.put("tokenRef", state.tokenRef());
        Map<String, String> cookies = new LinkedHashMap<String, String>();
        for (HttpCookie cookie : web.cookieStore().getCookies()) {
            if (!cookie.hasExpired() && cookie.getName() != null) {
                cookies.put(cookie.getName(), cookie.getValue() == null ? "" : cookie.getValue());
            }
        }
        if (cookies.isEmpty() && state.scheme() == com.omni.framework.ext.mucp.auth.AuthScheme.COOKIE) {
            for (String pair : state.value().split(";")) {
                int eq = pair.indexOf('=');
                if (eq > 0) cookies.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        result.put("cookies", cookies);
        return result;
    }

    /**
     * 把业务侧已经解密的凭证注册进 MUCP 保险库，返回引用。
     *
     * <p>明文只留在进程内配置的 credentials 表里，URL / 日志 / 错误信封只出现引用；
     * 同一个 key 重复注册会覆盖，避免长跑进程里凭证条目无限增长。</p>
     *
     * @param key      稳定键（由连接器类型 + 端点组成，仅做定位，不含密钥）
     * @param username 账号
     * @param secret   明文密钥（进程内瞬时持有）
     * @return vault 引用，例如 {@code vault://biz/mysql-localhost-3306}
     */
    public String registerCredential(String key, String username, String secret) {
        if (key == null || key.trim().isEmpty()) {
            throw new MucpException(MucpErrorCode.MUCP_AUTH_REQUIRED, "凭证 key 不能为空");
        }
        String safe = key.replaceAll("[^A-Za-z0-9_.-]", "-");
        MucpConfig.CredentialConfig entry = new MucpConfig.CredentialConfig();
        entry.setType("PASSWORD");
        entry.setUsername(username);
        entry.setSecret(secret);
        config().credentialsForWrite().put(safe, entry);
        // 凭证表变了，重建保险库（ConfigCredentialVault 读的是配置快照里的 map）
        config().credentialVault();
        return "vault://biz/" + safe;
    }

    /**
     * 运行时注册一个带参数的认证策略实例（最高优先级，覆盖同名配置/内置）。
     * 用于 WEB 连接器把界面填写的策略参数（字段名 / 头名 / token 字段等）注入策略。
     */
    public void registerAuthStrategy(String id, com.omni.framework.ext.mucp.auth.AuthStrategy strategy) {
        if (id == null || id.trim().isEmpty() || strategy == null) return;
        // v2 认证状态机：AuthEngine 是唯一认证权威，单步策略包装成 AuthFlow 注册。
        config().authEngine().register(strategy);
    }

    /** 连接器下可用的型号列表（前端渲染用）。 */
    public List<String> systems(String connectorId) {
        return com.omni.framework.ext.mucp.resolver.EndpointResolver.systemsOf(
                config().getCatalog(), connectorId);
    }

    /** 执行一次数据面能力：凭证与令牌只在连接内部使用，不回传。 */
    public Map<String, Object> invoke(String sessionId, String capability, Map<String, String> params)
            throws MucpException {
        MucpSession session = builder().session(sessionId);
        CapabilityInvocation invocation = session.invoke(capability, params);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("sessionId", sessionId);
        result.put("capability", capability);
        result.put("success", invocation.isSuccess());
        result.put("data", invocation.getData());
        result.put("error", invocation.getError());
        result.put("elapsedMs", invocation.getElapsedMs());
        return result;
    }

    /** 关闭单个会话；幂等。 */
    public boolean close(String sessionId) {
        builder().sessionManager().close(sessionId);
        return true;
    }

    /** 列出活动会话（只含引用与元数据，不含凭证）。 */
    public List<Map<String, Object>> sessions() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (String id : builder().sessionManager().sessionIds()) {
            try {
                result.add(sessionView(builder().session(id)));
            } catch (MucpException e) {
                LOG.debug("session vanished during listing: {}", id);
            }
        }
        return result;
    }

    /** 目录视图：让 Web 层可以动态渲染连接器/型号/能力，不写死在前端。 */
    public Map<String, Object> catalog() {
        MucpConfig cfg = config();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("configPath", cfg.getConfigPath());
        result.put("runtime", runtimeView(cfg));
        result.put("connectors", connectorViews(cfg));
        List<String> strategies = new ArrayList<String>();
        for (com.omni.framework.ext.mucp.catalog.MucpCatalog.AuthStrategy strategy
                : cfg.getCatalog().authStrategies()) {
            strategies.add(strategy.getId());
        }
        result.put("authStrategies", strategies);
        return result;
    }

    /** 当前已注册的连接器与能力清单。 */
    public List<Map<String, Object>> connectors() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Connector connector : config().connectorRegistry().all()) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("id", connector.id());
            item.put("protocols", connector.protocols());
            item.put("systemTypes", connector.systemTypes());
            item.put("capabilities", connector.capabilities());
            result.add(item);
        }
        return result;
    }

    /** 关停：仅供应用退出时调用。 */
    public void shutdown() {
        MucpSessionBuilder current = builder;
        if (current != null) {
            current.sessionManager().closeAll();
        }
        MucpConfig cfg = shared;
        if (cfg != null) {
            cfg.close();
        }
        builder = null;
        shared = null;
    }

    // ===== 内部视图转换 =====

    private static EndpointFacts resolve(EndpointSpec spec, MucpConfig cfg) throws MucpException {
        return com.omni.framework.ext.mucp.resolver.EndpointResolver.resolve(spec, cfg.getCatalog());
    }

    private static Map<String, Object> sessionView(MucpSession session) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("sessionId", session.getSessionId());
        result.put("state", session.getState().name());
        result.put("connector", session.getConnector());
        result.put("systemType", session.getSystemType());
        result.put("endpoint", session.getEndpoint());
        result.put("authScheme", session.getAuthScheme());
        result.put("capabilitiesEndpoint", session.getCapabilitiesEndpoint());
        result.put("capabilities", session.capabilities());
        result.put("createdAt", session.getCreatedAt());
        result.put("expiresAt", session.getExpiresAt());
        return result;
    }

    private static Map<String, Object> runtimeView(MucpConfig cfg) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("mock", cfg.runtime().isMock());
        result.put("requestTimeoutMs", cfg.runtime().getRequestTimeoutMs());
        result.put("sessionTtlMinutes", cfg.runtime().getSessionTtlMinutes());
        result.put("mcpServer", cfg.runtime().getMcpServer());
        return result;
    }

    private static List<Map<String, Object>> connectorViews(MucpConfig cfg) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Connector connector : cfg.connectorRegistry().all()) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("id", connector.id());
            item.put("name", connector.manifest() == null ? null : connector.manifest().getName());
            item.put("systems", com.omni.framework.ext.mucp.resolver.EndpointResolver.systemsOf(
                    cfg.getCatalog(), connector.id()));
            item.put("capabilities", connector.capabilities());
            result.add(item);
        }
        return result;
    }

    /** 诊断：把任意异常收敛成框架统一的错误信封，不泄露堆栈。 */
    public static Map<String, Object> errorEnvelope(Exception e) {
        if (e instanceof MucpException) {
            return ((MucpException) e).toErrorEnvelope();
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("type", "com.omni.framework.ext.mucp.error");
        result.put("code", "MUCP_INTERNAL_ERROR");
        result.put("message", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        result.put("retryable", false);
        return result;
    }

    /** 诊断：JSON 序列化（视图对象均为 LinkedHashMap，顺序稳定）。 */
    public static String json(Object value) {
        return JsonUtil.write(value);
    }
}
