package com.omni.business.assistance.mucp.service;

import com.omni.framework.mucp.MucpConfig;
import com.omni.framework.mucp.builder.MucpSessionBuilder;
import com.omni.framework.mucp.connector.Connector;
import com.omni.framework.mucp.connector.MucpConnection;
import com.omni.framework.mucp.error.MucpException;
import com.omni.framework.mucp.message.CapabilityInvocation;
import com.omni.framework.mucp.message.MucpSession;
import com.omni.framework.mucp.probe.ProbeRequest;
import com.omni.framework.mucp.probe.ProbeVerdict;
import com.omni.framework.mucp.resolver.EndpointFacts;
import com.omni.framework.mucp.spec.EndpointSpec;
import com.omni.framework.mucp.util.JsonUtil;
import com.omni.framework.mucp.util.YamlConfigLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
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
        for (com.omni.framework.mucp.catalog.MucpCatalog.AuthStrategy strategy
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
        return com.omni.framework.mucp.resolver.EndpointResolver.resolve(spec, cfg.getCatalog());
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
            item.put("systems", com.omni.framework.mucp.resolver.EndpointResolver.systemsOf(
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
        result.put("type", "com.omni.framework.mucp.error");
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
