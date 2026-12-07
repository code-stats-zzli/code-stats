# MUCP 认证模型：v1 统一流程、全系统兼容性拆解与 v2 完整设计方案

> 基准版本：Gitee `zhouzuoli/mucp` commit `5e7a2e219eeb1a4ca549e393435ff5ce74d338c6`（2026-12-05，v1.0.0）。
> 本文所有判断均以该提交的源码与 `mucp-default.yml` 为准，不用概念推演代替代码事实。
> 目标：①固化 v1 的统一认证流程模型；②逐系统拆解适配与不适配；③给出能兼容全部认证流程的 v2 设计与完整评估。

---

## 目录

- [第一部分 v1 统一认证流程模型](#第一部分-v1-统一认证流程模型)
- [第二部分 判定标准与全系统逐项拆解](#第二部分-判定标准与全系统逐项拆解)
- [第三部分 v1 不匹配根因归纳](#第三部分-v1-不匹配根因归纳)
- [第四部分 v2 统一认证模型设计](#第四部分-v2-统一认证模型设计)
- [第五部分 完整评估：收益、成本、风险、路线、验收](#第五部分-完整评估收益成本风险路线验收)
- [附录 A 代码证据索引](#附录-a-代码证据索引)

---

# 第一部分 v1 统一认证流程模型

## 1.1 一句话模型

v1 把认证定义为：

```
Credential(username, secret)
   → AuthStrategy.login(url, credential)
   → AuthState(scheme, value, expiry)
   → AuthContext（携带方式 + 续期输入）
   → 一条 MucpConnection（原生句柄 + 授权上下文）
```

**核心等式**：`一次认证 = 一个凭证对 → 一个授权态字符串 → 一条原生连接`。
凡是能被压成这个等式的系统，v1 处理得很干净；压不成的，全部落在"薄"的那一侧。

## 1.2 核心数据结构（代码事实）

### 1.2.1 AuthScheme —— 授权态"放哪里"

`auth/AuthScheme.java:15-36`，7 个值：

| 枚举 | code | 携带位置 |
|---|---|---|
| COOKIE | `form-cookie` | 由会话容器生成 Cookie 头 |
| BEARER | `token-header` | `Authorization: Bearer <v>` |
| BASIC | `basic` | `Authorization: Basic <base64>` |
| API_KEY | `api-key` | `X-Api-Key: <v>` |
| PASSWORD | `password` | **原生协议内传递，无可填充头** |
| CUSTOM | `custom` | 由策略自带 `AuthCarrier` 决定 |
| NONE | `none` | 建连即认证 / 不认证 |

解析是精确匹配，未知值启动期报错（`AuthScheme.of`，`AuthScheme.java:55-66`）。

### 1.2.2 AuthMode —— 认证"怎么跑"

`auth/AuthMode.java:9-26`，3 个值：

| 模式 | 语义 | 使用者 |
|---|---|---|
| LOGIN（默认） | 解析策略链 → 执行 `login` → 得到可填充授权态 | Web |
| EMBEDDED | 认证已在原生建连内完成，只登记"用过凭据" | 数据库 / SSH / 邮件 |
| NONE | 完全不认证 | mock / 内网 / 网关已认证 |

**这是 v1 最关键的分水岭**：EMBEDDED 不是"一种认证实现"，而是"MUCP 不实现认证，只登记结果"。

### 1.2.3 AuthState —— 授权态的单一值

`auth/AuthState.java:18-141`，字段只有 6 个：

```
scheme / value / header / tokenRef / issuedAtMillis / expiresAtMillis
```

- `value` 是**单个字符串**：Cookie 串、token、base64 或 API Key 原文。
- `expired()` 用提前续期窗口 `RENEW_AHEAD_MS = 30_000`（`AuthState.java:20-21,111-113`）。
- 没有 scope、没有 refresh_token、没有 Cookie 属性载体、没有多份凭证。

### 1.2.4 AuthContext —— 授权上下文

`auth/AuthContext.java:28-161`，七个字段：

```
state / carrier / mode / strategy / url / credential / stateSource / stateSink
```

- `state()` 每次读 `stateSource`（实时读句柄），续期后立刻可见（`AuthContext.java:96-99`）。
- `renewable() = strategy != null && url != null`（`AuthContext.java:119-122`）。**EMBEDDED 的 strategy 为 null，因此恒不可续期**。
- `renew()` 调 `strategy.renew(url, credential, now)` 并写回 sink（`AuthContext.java:130-145`）。

### 1.2.5 Credential —— 凭证

v1 的 `Credential` 只有 `username` 和 `secret` 两个可用值（`AbstractDriver.java:68-73`、`BuiltinSshDriver.java:46-55`、`BuiltinMailDriver.java:65-67` 均只取这两个）。
没有 token 类型、证书、私钥、MFA、scope、临时凭证字段。

### 1.2.6 AuthCarrier / SchemeCarrier —— 携带

`auth/SchemeCarrier.java:24-54`：

```java
switch (state.scheme()) {
  case COOKIE:   if (!request.hasHeader(name)) request.header(name, state.value()); break;
  case BEARER:   request.header(AUTHORIZATION, "Bearer " + state.value()); break;
  case BASIC:    request.header(AUTHORIZATION, "Basic " + state.value()); break;
  case API_KEY:  request.header(DEFAULT_API_KEY, state.value()); break;
  case CUSTOM:   throw new MucpException(MUCP_AUTH_FAILED, ...); break;
  case PASSWORD:
  case NONE:
  default:       break;   // 无操作
}
```

两个必须记录的事实：

1. **`PASSWORD` 分支是空操作**——框架对数据库/SSH/邮箱什么头都不填，认证完全靠原生客户端。
2. **`API_KEY` 分支写死 `DEFAULT_API_KEY = "X-Api-Key"`**，没有调用 `headerOf(state, ...)`；`ApiKeyStrategy` 配置的 `headerName`（`ApiKeyStrategy.java:44`）在这里被忽略。**这是 v1 的真实缺陷**：非标准头名的 API Key 配了也不生效。

## 1.3 建连主流程（驱动骨架）

`driver/support/AbstractDriver.java:115-131`，`getConnection()` 是 `final`：

```
getConnection(url, credential)
  ├─ load()                                      LOAD：底层驱动类只加载一次
  ├─ openNative(driverClass, url, credential)    CONNECT：子类唯一钩子
  ├─ authenticate(url, credential, handle)       AUTH：final，骨架无条件执行
  │    ├─ NONE     → AuthContext.none()
  │    ├─ EMBEDDED → AuthContext.embedded(embeddedState(url, credential))
  │    └─ LOGIN    → strategyFor(url).login(...) → AuthContext.login(...)
  │                   → adopt(handle, auth, credential)
  └─ newConnection(url, handle, auth)            构造连接（final，子类不可绕过授权）
```

`authenticate()` 的 EMBEDDED 分支（`AbstractDriver.java:155-157,171-173`）：

```java
return AuthContext.embedded(embeddedState(url, credential));
// embeddedState → AuthState.of(AuthScheme.PASSWORD, null, credentialRef(url), 0L)
```

注意 `value = null`、`expiresAt = 0`：**这条连接没有可填充的授权态，也没有过期时间**。它只是一张"我用过某套凭据"的审计凭据引用（`passwordref://system/host:port`，邮件为 `mailref://...`，`AbstractDriver.java:207-217`）。

## 1.4 策略解析链

`AbstractDriver.strategyFor()`（`AbstractDriver.java:191-200`）：

```
runtime.isMock() → MockAuthStrategy
strategies == null → NoAuth
strategies.resolve(url) == null → NoAuth
否则 → 解析出的策略
```

`AuthStrategyRegistry` 的解析顺序（`design-v3.md:620-636`）：

```
URL 显式 auth → 域默认（catalog.defaultAuth(connectorId)）→ NoAuth
```

注册优先级：内置模板 < SPI 文件 < 配置 < 代码 `register()`（`design-v3.md:622-627`）。

内置策略（5 种，`design-v1.md:121`）：`form-cookie`、`token-header`、`basic`、`password`、`imap-password`。
实现上还有 `api-key`（`ApiKeyStrategy.java`），目录通过 `template: form-login / token-exchange / basic / api-key / password` 参数化（`design-v3.md:592-618`）。

## 1.5 登录模板：三步一次性

`auth/support/AbstractAuthStrategy.java:52-65`：

```java
public final AuthState login(MucpUrl url, Credential credential) {
    LoginForm form = preLogin(url, credential);      // 前置：组装请求
    if (form == null) return AuthState.none();
    LoginResponse response = submit(form);            // 执行：一次 HttpURLConnection 往返
    if (!response.isSuccess()) throw MUCP_AUTH_FAILED;
    return postLogin(form, response);                 // 后置：解析授权态
}
```

- `preLogin` 默认发 `username=<u>&password=<p>` 到首页或 `loginUrl` 参数（`AbstractAuthStrategy.java:85-94,219-226`）。
- `formBody` 支持 `extraFields`（`FormLoginStrategy.java:82-93`），但**这些字段是静态配置**，不能来自登录页。
- `postLogin` 优先级：先 `Set-Cookie` → COOKIE；再响应体 token 正则 → BEARER；否则 `none()`（`AbstractAuthStrategy.java:152-165`）。
- `joinCookies()` 只保留 `name=value`，分号后属性全丢（`AbstractAuthStrategy.java:237-258`）。
- `baseUrl()` 在缺 `homeUrl` 时用 `port == 443 ? "https" : "http"` 猜协议（`AbstractAuthStrategy.java:228-235`）。
- `TokenExchangeStrategy` 只覆写 `postLogin`，从响应体取 token 转 BEARER（`TokenExchangeStrategy.java:20-31`）。

**范式结论**：`login()` 是一次函数调用 = 一次 HTTP 往返。它不是状态机，没有"先 GET 登录页取 token，再 POST"的能力。

## 1.6 续期闭环

`AuthStrategy.renew()` 默认实现就是 `return login(url, credential)`（`AuthStrategy.java:42-44`）。

`AbstractConnector.invoke()` 的七步模板（`design-v3.md:764-797`）：

```
1 连接校验 → 2 能力名校验 → 3 参数校验
→ 4 过期预续期(authExpiring && renew)
→ 5 子类 request() → 6 骨架 carryAuth() → 子类 execute()
→ 7a 403 直接失败 / 7b 401 续期后重试一次
→ record 回填 + 审计
```

401 续期重试一次已经落地（`design-v3.md:838-843` 验证记录），但"续期"的语义仍等同于**重新登录一次**。对 refresh_token、证书轮换、临时凭证刷新没有专门表达。

## 1.7 Web 会话的 Cookie 链路

`WebSession.java:121-148`：

```java
private void absorb(AuthState state) {
    // state.value() 是 "a=1; b=2" 这种拍平字符串
    for (String pair : state.value().split(";")) {
        String name = ...; String value = ...;
        cookieStore().add(origin, new HttpCookie(name, value));   // 只带 name/value
    }
}
private URI origin() {
    String protocol = url.getPort() != null && url.getPort() == 443 ? "https" : "http";
    ...
}
```

- `joinCookies()` 丢属性（Secure/HttpOnly/Path/Domain/SameSite/Max-Age 除过期计算外）。
- `absorb()` 用 `new HttpCookie(name, value)` 重建，属性再次丢失，域与路径由 `origin` 按当前 URL 归属。
- `origin()` 同样用 `443` 猜协议，8443 HTTPS 会被归到 http origin。

## 1.8 能力层：声明 18 个，实现 4 个

manifest `capabilityHint` 与实际 `execute` 对照：

| 连接器 | manifest 声明 | 实际实现 | 缺口 |
|---|---|---|---|
| web-connector | fetchPage, listApi, inspectParams, upload, download（5） | fetchPage | 4 |
| database-connector | query, listTables, describeTable, explain（4） | query | 3 |
| ssh-connector | exec, upload, download, readFile（4） | exec | 3 |
| mail-connector | listFolders, listMessages, readMessage, search, sendMessage（5） | listMessages | 4 |

`AbstractConnector` 的能力名校验按 manifest 通过，但落到具体连接器没有对应 `if` 分支时，返回"不支持"。

## 1.9 v1 的四条设计不变量（不要动的部分）

来自 `design-v3.md:8-17,438-446` 与 `architecture-review-v2.md:309-316`：

1. URL 是唯一入口载体，层间不反解 URL。
2. 连接对象即完整授权态，不存在"已连接未授权"的中间对象。
3. 驱动 `getConnection` 一步建连；AUTH 是骨架里的 `final` 步骤。
4. `AuthStrategy` 三方法（取值/携带/续期）方向正确；扩展时必须有默认实现且默认行为等于当前行为。

## 1.10 v1 模型的隐含前提（后面所有不兼容都源于此）

把等式拆开，v1 实际假设了四件事：

| 编号 | 隐含前提 | 对应结构 |
|---|---|---|
| **P1** | 凭证是静态的 `(username, secret)` 二元组 | `Credential` |
| **P2** | 认证能在"一次 login 调用 + 一次原生握手"内完成 | `login()` 单次往返 / `EMBEDDED` |
| **P3** | 授权态是**单个字符串** + 一个过期时间 | `AuthState.value` |
| **P4** | 一条连接 = 一个句柄 = 一组能力 | `getConnection()` 返回单个 `Object` |

**判定法则**：任何系统，只要违反 P1–P4 中任意一条，就无法被 v1 完整表达。违反得越多，"薄"得越厉害。

---

# 第二部分 判定标准与全系统逐项拆解

## 2.1 判定标准

对每个系统按四条判据逐项核对 P1–P4：

- **D1 凭证形态**：真实凭证能否用 `(username, secret)` 完整表达？
- **D2 协商步数**：真实认证能否在一次 `login()` 或一次原生握手内完成？
- **D3 授权态载体**：真实授权态能否用单个 `AuthState(scheme, value, expiry)` 表达并被 `SchemeCarrier` 正确填充？
- **D4 通道拓扑**：真实系统能否用一条连接（一个 handle）承载全部所需能力？

判定等级：

| 等级 | 含义 |
|---|---|
| ✅ **适配** | D1–D4 全满足；连接与能力均可用 |
| ⚠️ **部分适配** | 能连上且有基本能力，但 D3 或 D4 有损（Cookie 属性丢失、能力空头、安全降级） |
| ❌ **不适配** | 至少一条不满足且导致连接失败、认证失败或核心能力缺失 |

## 2.2 WEB 类（17 个型号）

WEB 类全部走 `LOGIN` 模式，驱动 `BuiltinWebDriver` 建 `WebSession`，`FormLoginStrategy` / `TokenExchangeStrategy` 负责取授权态。
**共性差异（对所有 17 个型号成立）**：

- D3 失效：Cookie 属性在 `joinCookies()` 和 `absorb()` 两次丢失（见 1.7）。
- D2 脆弱：`preLogin` 只发一次固定 POST，不抓登录页，无法处理 CSRF/hidden token/验证码/多步跳转。
- 传输层：TLS 用 JDK `HttpURLConnection` 默认配置，无证书固定、mTLS、TLS 版本、代理配置项。
- scheme 猜测：`homeUrl()`（`WebConnector.java:159-165`）与 `origin()` 都用 `port==443` 判断，8443 HTTPS 会被拼成 http。
- SSRF：`fetchPage` 的 `url` 参数可指向任意地址（`WebConnector.java:150-157`），框架内无目标白名单。

### 逐个型号判定

| # | system | 目录声明 | 真实认证 | v1 执行路径 | D1 | D2 | D3 | D4 | 判定 |
|---|---|---|---|---|---|---|---|---|---|
| 1 | generic-http | http:80, form-cookie | 表单/无认证 | FormLoginStrategy 一次 POST | ✓ | △ | ✗ | ✓ | ⚠️ |
| 2 | generic-https | https:443, form-cookie | 表单 + TLS | 同上 + JDK 默认 TLS | ✓ | △ | ✗ | ✓ | ⚠️ |
| 3 | github | https:443, github.com, token-header | OAuth App / PAT Bearer | TokenExchangeStrategy 需先有 token | ✗ | ✓ | ✓ | ✓ | ⚠️ |
| 4 | gitlab | https:443, gitlab.com, token-header | PAT / OAuth2 | 同 github | ✗ | ✓ | ✓ | ✓ | ⚠️ |
| 5 | gitee | https:443, gitee.com, token-header | 私人令牌 | 同 github | ✗ | ✓ | ✓ | ✓ | ⚠️ |
| 6 | jenkins | http, form-cookie | 表单登录 + CSRF crumb | 一次 POST，无 crumb 抓取 | ✓ | ✗ | ✗ | ✓ | ❌ |
| 7 | jira | https, form-cookie | Atlassian 登录 + CSRF | 一次 POST | ✓ | ✗ | ✗ | ✓ | ❌ |
| 8 | confluence | https, form-cookie | 同 Jira | 同 Jira | ✓ | ✗ | ✗ | ✓ | ❌ |
| 9 | nexus | http, form-cookie | 表单 + CSRF | 一次 POST | ✓ | ✗ | ✗ | ✓ | ❌ |
| 10 | grafana | http, form-cookie | 表单 / API Key / OAuth | 一次 POST 或 api-key | ✓ | △ | ✗ | ✓ | ⚠️ |
| 11 | kibana | http, form-cookie | 需 Security 插件登录 | 一次 POST | ✓ | ✗ | ✗ | ✓ | ❌ |
| 12 | zabbix | http, form-cookie | 表单 + 会话 Cookie | 一次 POST | ✓ | △ | ✗ | ✓ | ⚠️ |
| 13 | sonarqube | http, form-cookie | 表单 + CSRF | 一次 POST | ✓ | ✗ | ✗ | ✓ | ❌ |
| 14 | nacos | http, form-cookie | 登录接口返回 accessToken | TokenExchangeStrategy 可覆盖 | ✓ | ✓ | ✓ | ✓ | ✅ |
| 15 | apollo | http, form-cookie | 登录 + Cookie | 一次 POST | ✓ | △ | ✗ | ✓ | ⚠️ |
| 16 | prometheus | http, form-cookie | 通常无认证 / 网关 Basic | FormLogin 会错误地发登录请求 | ✗ | △ | △ | ✓ | ⚠️ |
| 17 | nextcloud | https, form-cookie | 表单 + CSRF + 应用密码 | 一次 POST | ✓ | ✗ | ✗ | ✓ | ❌ |

**流程差异拆解（以最典型的 jenkins 为例）**：

```
真实流程：
  GET  /login            → 响应 HTML 含 crumb(<input name="Jenkins-Crumb">) + Set-Cookie(JSESSIONID)
  POST /j_security_check → username + password + Jenkins-Crumb + Cookie(JSESSIONID)
  ← Set-Cookie(JSESSIONID=新值; HttpOnly; Secure)
  后续请求带 JSESSIONID

v1 流程：
  preLogin() → 直接 POST /login，body 只有 username/password
  submit()   → 一次 HttpURLConnection，没有前置 GET，没有 crumb
  postLogin()→ joinCookies() 拍平成 "name=value"，属性全丢
  absorb()   → new HttpCookie(name, value)，Secure/HttpOnly 再丢

差在哪：
  D2：缺前置 GET 与 crumb 提取 → 登录被拒（403/500）
  D3：Cookie 属性丢失 → 跨路径/跨子域失效，Secure 语义丢失
```

**github 类（token-header）差异拆解**：

```
真实流程：
  用户在 GitHub 生成 PAT → 配置端点 → 每请求带 Authorization: Bearer <PAT>
  没有"登录请求"这一步

v1 流程：
  TokenExchangeStrategy.postLogin 从响应体正则取 token → BEARER
  但 Credential 只有 username/secret，PAT 只能塞进 secret
  login() 仍会先发一次表单 POST（preLogin 未覆写），对 GitHub 是多余且可能失败的请求

差在哪：
  D1：凭证形态不匹配（PAT 是 token，不是 password）
  D2：多了一次无意义登录请求
  缓解：URL 显式 ?auth=token-header + 直接把 PAT 配进 vault 可绕过，但属配置技巧而非模型支持
```

## 2.3 DATABASE 类（13 个型号）

DATABASE 全部 `EMBEDDED`，`BuiltinDatabaseDriver.connectJdbc()` 用 `Properties(user/password)` 调 `driver.connect()`（`BuiltinDatabaseDriver.java:64-94`）。

**共性差异**：

- D1 部分成立：用户名密码对大多数数据库成立，但云数据库的 IAM 令牌、Kerberos、证书认证表达不了。
- D3 无害失效：`AuthState.value = null`，靠连接本身承载授权态——对单连接场景没问题。
- D4 部分成立：连接池内多个物理连接共用一个 handle，`explain` / `listTables` 等 manifest 能力未实现。
- TLS 靠 URL 参数：`defaultJdbcUrl()` 对 MySQL 写死 `useSSL=false`（`BuiltinDatabaseDriver.java:115-116`），安全默认错误。
- 版本段驱动类名映射有第三份硬编码（`AbstractDriver.databaseDriverClass`，`AbstractDriver.java:242-272`），新版本数据库类型要改 Java。

### 逐个型号判定

| # | system | 目录协议/端口 | 底层驱动 | 真实认证差异 | 判定 |
|---|---|---|---|---|---|
| 1 | mysql | mysql:3306 | com.mysql.cj.jdbc.Driver | 密码可；8.x caching_sha2 需 TLS，v1 默认 useSSL=false | ⚠️ |
| 2 | oracle | oracle:1521 | oracle.jdbc.OracleDriver | 密码可；Kerberos/TCPS 不建模 | ⚠️ |
| 3 | postgresql | postgresql:5432 | org.postgresql.Driver | 密码可；SCRAM 由驱动处理；IAM 不建模 | ⚠️ |
| 4 | sqlserver | sqlserver:1433 | com.microsoft...SQLServerDriver | 密码可；Windows 集成认证不建模 | ⚠️ |
| 5 | mariadb | mysql:3306 | MariaDB Driver | 同 mysql | ⚠️ |
| 6 | tidb | mysql:4000 | MySQL Driver | 同 mysql | ⚠️ |
| 7 | oceanbase | mysql:2881 | MySQL Driver | 同 mysql | ⚠️ |
| 8 | starrocks | mysql:9030 | MySQL Driver | 同 mysql | ⚠️ |
| 9 | dameng | dm:5236 | dm.jdbc.driver.DmDriver | 密码基本可用 | ✅ |
| 10 | kingbase | kingbase:54321 | KingbaseDriver | 密码基本可用 | ✅ |
| 11 | gaussdb | gaussdb:8000 | GaussDB Driver | 密码基本可用；部分实例走 IAM | ⚠️ |
| 12 | db2 | db2:50000 | com.ibm.db2.jcc.DB2Driver | 密码可；Kerberos 不建模 | ⚠️ |
| 13 | clickhouse | clickhouse:8123 | com.clickhouse.jdbc.ClickHouseDriver | HTTP 接口密码可 | ✅ |

**流程差异拆解（mysql 8.x caching_sha2）**：

```
真实流程：
  MySQL 8 默认 caching_sha2_password → 首次认证需 RSA 交换或 TLS 通道
  Driver.connect(url, {user, password}) → 驱动内部完成握手

v1 流程：
  defaultJdbcUrl() → jdbc:mysql://host:3306/db?connectTimeout=...&useSSL=false
  info.setProperty("user"/"password") → driver.connect()

差在哪：
  D1：密码对本身够用（驱动处理交换），但 v1 默认关闭 SSL，弱口令场景不安全
  D3：AuthState.value=null，无法表达"这次连接用的是 TLS 客户端证书"
  D4：manifest 声明 explain/listTables/describeTable，实现只有 query
  判定 ⚠️：能连能用，但安全默认与能力覆盖不足
```

## 2.4 SSH 类（5 个型号）

SSH 全部 `EMBEDDED`，`BuiltinSshDriver.openNative()`（`BuiltinSshDriver.java:41-62`）：

```java
JSch jsch = new JSch();
Session session = jsch.getSession(user, host, port);
session.setConfig("StrictHostKeyChecking", "no");
session.setPassword(credential.getSecret());
session.connect(timeout);
```

**共性差异**：

- D1 失效：只支持密码。`linux-key` 型号目录里 `auth: password` + `subsystem: sftp`，**名字叫 key 却没有私钥字段**，也没有 `jsch.addIdentity()` 调用。
- D3 无害失效：连接即授权态。
- D4 部分成立：只有 `exec`，manifest 声明的 `upload/download/readFile` 未实现，尽管 `linux-key` 声明了 `subsystem: sftp`。
- 安全：`StrictHostKeyChecking=no` 写死，无 known_hosts 校验，MITM 风险。

### 逐个型号判定

| # | system | 目录声明 | 真实认证 | v1 实际 | 判定 |
|---|---|---|---|---|---|
| 1 | linux | ssh:22, password | 密码或公钥 | 仅密码；无 host key 校验 | ⚠️ |
| 2 | windows | ssh:22, password | 密码或公钥 | 同 linux | ⚠️ |
| 3 | network-device | ssh:22, password | 密码 + enable 二次提权 | 只第一次认证，无 enable | ⚠️ |
| 4 | jump-host | ssh:2222, password | 跳板机 → 目标机两级认证 | 只连一层，无法穿透 | ❌ |
| 5 | linux-key | ssh:22, password, subsystem sftp | **私钥认证** | 仍用 setPassword，私钥无处配置 | ❌ |

**流程差异拆解（linux-key）**：

```
真实流程：
  jsch.addIdentity(privateKeyPath, passphrase) → getSession(user, host, 22)
  → session.connect() → openChannel("sftp")

v1 流程：
  Credential 无 privateKey 字段
  session.setPassword(credential.getSecret())  ← 私钥被当作密码发出去
  → session.connect() 失败
  即便连上，SshConnector 只有 exec，无 sftp 能力

差在哪：
  D1：凭证形态错误（keypair 被当成 password）
  D4：subsystem sftp 声明了但没有对应能力
  判定 ❌：型号存在但不可用
```

## 2.5 MAIL 类（10 个型号）

MAIL 全部 `EMBEDDED`，`BuiltinMailDriver.openNative()`（`BuiltinMailDriver.java:47-73`）：

```java
mailProps.put("mail.imaps.ssl.enable", prop(url, "mail.ssl", "true"));
String trust = prop(url, "mail.ssl.trust", null);
if (trust != null) { mailProps.put("mail.imaps.ssl.trust", trust); ... }
Store store = mailSession.getStore("imaps");        // ← 写死 imaps
store.connect(host, port, username, password);
```

**共性差异**：

- D1 部分成立：163/126/QQ 的"授权码"能塞进 secret，但 Gmail/Outlook 现代认证必须 XOAUTH2，v1 无对应策略。
- D2 失效：协议是族（imap/imaps/pop3 + starttls + smtp/smtps），驱动写死 `imaps`，目录里的 `generic-imap:143` 必然失败。
- D4 失效：收（IMAP Store）与发（SMTP Transport）是两条独立连接、两次认证；`getConnection` 只返回一个 handle，manifest 的 `sendMessage` 没有实现。
- 安全：`mail.ssl.trust=*` 明文关校验，且是 URL 参数，可能进日志/审计。
- 探测伪造：`MailConnector.probe()` 只要 TCP 通就报 `IMAP4rev1 (tcp probe)`（`MailConnector.java:45-48`），没有读服务器 greeting。
- 性能：`listMessages()` 先 `folder.getMessages()` 全量取回再截尾（`MailConnector.java:97-105`），没有 FetchProfile 和服务端分页。

### 逐个型号判定

| # | system | 目录收/发 | 真实认证 | v1 实际 | 判定 |
|---|---|---|---|---|---|
| 1 | generic-imaps | imaps:993, send smtp | IMAPS + SMTP | imaps 可用，send 无实现 | ⚠️ |
| 2 | generic-imap | imap:143, send smtp:25 | **明文 IMAP + STARTTLS** | 写死 imaps → 协议错配失败 | ❌ |
| 3 | mail-163 | imaps:993, smtps:465 | 授权码 | 授权码可作密码；send 无实现 | ⚠️ |
| 4 | mail-126 | imaps:993, smtps:465 | 授权码 | 同 163 | ⚠️ |
| 5 | mail-qq | imaps:993, smtps:465 | 授权码 | 同 163 | ⚠️ |
| 6 | mail-gmail | imaps:993, smtps:465 | **XOAUTH2 / 应用专用密码** | 只有密码，现代账号失败 | ❌ |
| 7 | mail-outlook | imaps:993, smtps:465 | **OAuth2 (Modern Auth)** | 只有密码，基本账号也被禁 | ❌ |
| 8 | mail-aliyun | imaps:993, smtps:465 | 授权码/密码 | 密码可；send 无实现 | ⚠️ |
| 9 | mail-sina | imaps:993, smtps:465 | 授权码/密码 | 同 aliyun | ⚠️ |
| 10 | mail-exchange | imaps:993, smtps:465 | NTLM / OAuth2 / EWS | 仅基本密码，NTLM/EWS 不支持 | ❌ |

**流程差异拆解（generic-imap）**：

```
真实流程：
  TCP 143 连接 → 服务器 greeting * OK IMAP4rev1
  (可选) STARTTLS 升级到 TLS → 重新 greeting
  LOGIN user pass 或 AUTHENTICATE PLAIN
  → SELECT INBOX → FETCH

v1 流程：
  mailSession.getStore("imaps")  ← 协议写死
  store.connect(host, 143, user, pass)  ← 用 imaps 连 143
  → SSL 握手打在明文端口上，失败

差在哪：
  D2：协议选择不在模型中（目录写了 protocol: imap，驱动不读）
  D4：send(H SMTP) 没有 Transport
  判定 ❌：型号在目录里但必然连不上
```

## 2.6 未建模系统（unsupported，8 个）

`mucp-default.yml:518-527` 明确列出，命中即报错不猜：

| # | 系统 | 端口 | v1 状态 | 为什么模型装不下 |
|---|---|---|---|---|
| 1 | Redis | 6379 | 未建模 | AUTH 密码可塞 secret，但 ACL 用户名 + Cluster 多节点 + RESP3 HELLO 协商超出 P4；需要新连接器域 |
| 2 | MongoDB | 27017 | 未建模 | SCRAM-SHA / X.509 / Kerberos 多种机制；副本集多节点；P1/P2/P4 均不满足 |
| 3 | RabbitMQ AMQP | 5672 | 未建模 | PLAIN/EXTERNAL 机制 + vhost 作用域 + TLS；P1/P4 不满足 |
| 4 | Kafka | 9092 | 未建模 | SASL 机制族(PLAIN/SCRAM/OAUTHBEARER/GSSAPI) + 每 broker 独立认证 + TLS；P1/P2/P4 全不满足 |
| 5 | ZooKeeper | 2181 | 未建模 | SASL + digest + 集群 quorum；P1/P4 不满足 |
| 6 | Elasticsearch | 9200 | 未建模 | Basic/API Key/PKCS#12 证书 + 多节点；P1/P3/P4 不满足 |
| 7 | Memcached | 11211 | 未建模 | SASL 可选 + 无认证默认 + 多节点；P4 不满足 |
| 8 | RDP | 3389 | 明确不做 | NLA/CredSSP 协议栈完全在 SSH 模型之外 |

**共性**：这些不是"改个 auth 参数"能接进来的，需要新的连接器域（驱动 + 能力层 + 目录型号），但**认证模型本身也应先能表达它们的凭证形态与多节点拓扑**，否则每接一个都要在认证层打补丁。

---

# 第三部分 v1 不匹配根因归纳

## 3.1 三处压缩

| 压缩 | v1 表达 | 丢失的东西 | 受害系统 |
|---|---|---|---|
| 凭证 → 二元组 | `username + secret` | token 类型、私钥、证书、MFA、scope、临时凭证 | Web OAuth、linux-key、Gmail、Kafka、MongoDB |
| 会话 → 单字符串 | `AuthState.value` | Cookie 属性、多 token、refresh_token、多因子状态 | 全部 Web 表单、Jenkins/Jira/Nextcloud |
| 会话 → 单连接 | 一个 `Object handle` | 收发双通道、集群多节点、两级跳板 | 邮件、Kafka、Redis Cluster、jump-host |

## 3.2 六个结构性缺口

| # | 缺口 | 代码位置 | 后果 |
|---|---|---|---|
| G1 | 凭证无类型 | `Credential`（仅 username/secret） | 私钥/OAuth/证书无法表达 |
| G2 | 登录是一次调用不是状态机 | `AbstractAuthStrategy.login()` | CSRF/验证码/多步/Code+PKCE 不支持 |
| G3 | 授权态是单值 | `AuthState.value` | Cookie 属性丢失、多 token 无法共存 |
| G4 | 续期等于重登录 | `AuthStrategy.renew()` 默认 | 无 refresh_token / 证书轮换 / STS 刷新 |
| G5 | 一条连接一个 handle | `AbstractDriver.getConnection()` | 双通道/集群/跳板机无法建模 |
| G6 | 携带层能力不足 | `SchemeCarrier`（PASSWORD 空操作、API_KEY 写死头名） | 原生协议认证不可观测；自定义头名失效 |

## 3.3 完整判定汇总

| 类别 | 总数 | ✅ 适配 | ⚠️ 部分适配 | ❌ 不适配 |
|---|---|---|---|---|
| WEB | 17 | 1（nacos） | 9 | 7 |
| DATABASE | 13 | 3（dameng/kingbase/clickhouse） | 10 | 0 |
| SSH | 5 | 0 | 3 | 2 |
| MAIL | 10 | 0 | 6 | 4 |
| unsupported | 8 | 0 | 0 | 8（未建模） |
| **合计** | **53** | **4** | **28** | **21** |

**结论**：v1 的"统一"是**统一成一条连接**，不是统一成一套认证。它天然覆盖"握手里完成认证、一条连接干完所有事"的场景，其余都是补丁或空头声明。

---

# 第四部分 v2 统一认证模型设计

## 4.1 设计目标与约束

**目标**：新增一种连接器（Redis/Kafka/文件系统/新数据库）时，**不需要修改认证层代码**。

**约束**（继承 v1 不变量，见 1.9）：

1. 保留 URL 唯一入口与三条骨架的 `final` 流程。
2. 所有新扩展点必须有默认实现，且默认行为 = v1 当前行为（老配置升级零语义漂移）。
3. `EMBEDDED` 继续存在，作为"零步协商器"的特例——v1 的 JDBC/SSH 不改语义。
4. 凭证与令牌原文不进任何可观测字段。
5. 能靠配置参数解决的，不开新 SPI；能靠一个策略方法解决的，不开新接口。

**定位**：v2 不是推翻 `design-v3.md`，而是把它"取值 / 携带 / 续期"三维度**展开**——取值从二元组扩为结构化凭证，携带从单值扩为多份工件，续期从重登录扩为精确续期，并补上"多步协商"与"多通道会话"两个缺失维度。

## 4.2 四层 + 两个横切

```
L1 凭证层  StructuredCredential    kind + factors + scope + vaultRef + expiresAt
              ↓
L2 协商层  AuthNegotiator          0..N 步状态机（form/sasl/oauth/mtls/embedded）
              ↓
L3 工件层  AuthGrant（1..N 份）     CookieSet / BearerMap / CertContext / NativeCredential
              ↓
L4 通道层  ChannelSession（1..N）   每通道独立 apply / expired / renew
              ↓
能力层     Capability              与认证解耦，仍走 v1 的七步模板
横切       生命周期 + TLS 配置 + 脱敏审计
```

## 4.3 完整接口定义

### 4.3.1 L1 结构化凭证

```java
public final class StructuredCredential {
    CredentialKind kind;             // PASSWORD / TOKEN / KEYPAIR / CERTIFICATE / MFA / API_KEY
    String principal;                // username / clientId / subject
    String secret;                   // 密码 / token / 授权码，仅内存
    Map<String, String> factors;     // privateKey, passphrase, otp, domain, tenant
    Set<String> scopes;              // OAuth scope / ACL 权限
    String vaultRef;                 // vault://... 引用，可进日志
    Instant expiresAt;               // 临时凭证（STS / OAuth token）过期时间
}
```

**兼容映射**：v1 的 `Credential(username, secret)` → `kind=PASSWORD, principal=username, secret=secret`，其余字段为空。**一行转换，老驱动零改动**。

### 4.3.2 L2 多步协商器

```java
public interface AuthNegotiator {
    String id();
    boolean supports(EndpointFacts facts, StructuredCredential cred);
    GrantSet negotiate(NegotiationContext ctx, StructuredCredential cred) throws MucpException;
    default GrantSet renew(NegotiationContext ctx, GrantSet expired) {
        return negotiate(ctx, ctx.credential());       // 兼容 v1：默认重来一次
    }
    default AuthMode mode() { return AuthMode.LOGIN; }
}
```

`NegotiationContext` 提供：**可控 HTTP 客户端（带 TLS 配置）、Cookie 暂存区、质询响应槽、端点事实、超时**。

协商器是可插拔的：`form-login`、`oauth2-code-pkce`、`sasl-scram`、`sasl-oauthbearer`、`kerberos`、`mtls`、`xoaUTH2`、`embedded`、`none`。**`embedded` 是零步实现**，直接产出 `NativeCredential` grant。

### 4.3.3 L3 授权工件

```java
public interface AuthGrant {
    GrantKind kind();                // COOKIE_SET / BEARER / BASIC / API_KEY / CERT_CONTEXT / NATIVE
    void apply(ChannelTarget target);
    boolean expired(Instant now);
    AuthGrant renew(NegotiationContext ctx);
    String ref();                    // 脱敏引用，唯一可观测字段
}

public final class GrantSet {
    List<AuthGrant> grants;
    AuthGrant byKind(GrantKind k);
    String defaultChannelId();
}
```

关键改变：`AuthState` 的一个字符串被拆成**一组可独立续期、可分配给不同通道的工件**。CookieSet 保留每个 Cookie 的 Domain/Path/Secure/HttpOnly/SameSite；OAuth 的 access/refresh 是两份 grant，续期只换 access。

### 4.3.4 L4 通道会话

```java
public interface ChannelSession {
    String id();                     // imap / smtp / broker-1 / node-2
    void apply(AuthGrant g);         // 头 / Cookie 容器 / 原生 Properties / SASL 回调
    boolean expired();
    void close();
}

public interface MultiChannelConnection extends MucpConnection {
    ChannelSession channel(String id);
    Collection<String> channelIds();
}
```

**兼容映射**：v1 的单 handle 连接 = 只有一个 `primary` 通道的 `MultiChannelConnection`；老接口 `nativeHandle()` 保留为 `channel("primary").nativeHandle()` 的糖。

## 4.4 每个不兼容系统在 v2 中的完整适配

| 系统 / 类别 | v1 差异 | v2 适配方式 | 需要新增的代码 |
|---|---|---|---|
| 全部 Web 表单（jenkins/jira/nexus/kibana/sonarqube/nextcloud） | D2 无 CSRF、D3 Cookie 属性丢 | `form-login` 协商器跑 2 步：GET 登录页提取 hidden/crumb → POST；`CookieSet` grant 保留属性并交给 `ChannelTarget` | 配置 + 1 个可复用协商器 |
| github/gitlab/gitee | D1 token 被当密码 | `TOKEN` kind + `BEARER` grant，协商器为零步（直接取 token） | 配置 |
| generic-https 8443 / 自签 | scheme 猜测 + TLS 无配置 | `TlsProfile` 进入 `NegotiationContext`：`protocol` 由 Facts 决定不再猜；支持 trustStore / pinning / mTLS | 配置（无需新 SPI） |
| mysql 8 caching_sha2 | 默认 useSSL=false | `TlsProfile` + `PASSWORD` grant 写入原生 Properties；驱动不再硬编码 ssl | 配置 |
| 云数据库 IAM / Kerberos | D1 凭证无类型 | `TOKEN`/`CERTIFICATE` kind + `embedded` 协商器把 grant 写进驱动 Properties | 各库 1 个协商器 |
| linux-key | 私钥被当密码 | `KEYPAIR` kind + `embedded` 协商器调 `jsch.addIdentity()`；`sftp` 作为第二通道 | 1 个协商器 + sftp 能力 |
| jump-host | 两级认证 | 两个 `ChannelSession`：hop1 → hop2，各自 apply 一份 grant | 1 个跳板协商器 |
| network-device enable | 二次提权 | 第二份 `PASSWORD` grant + `enable` 通道 | 配置 + 1 个协商器 |
| generic-imap 143 | 协议写死 imaps | `protocol` 由 Facts 驱动；协商器支持 `imap / imaps / starttls` 三态 | 改驱动协议选择（1 处） |
| mail-gmail / outlook | 需 XOAUTH2 | `XOAUTH2` 协商器产出 `BEARER` grant，SMTP 通道复用 | 1 个协商器 |
| mail-exchange | NTLM / EWS | `NTLM` 协商器 + EWS 作为第二通道能力 | 1 个协商器 + 能力 |
| 邮件 sendMessage | 单 handle 装不下 SMTP | `ChannelSession` 双通道：IMAP Store + SMTP Transport，各申请一份 grant | 改连接器通道层（1 处） |
| Redis | ACL + Cluster 多节点 | `PASSWORD` kind ACL principal + `embedded` 协商器 + 每节点一通道 | 新连接器域（认证层零改动） |
| Kafka | SASL 机制族 + 每 broker 认证 | `SASL_PLAIN/SCRAM/OAUTHBEARER/GSSAPI` 协商器 + 每 broker 一通道 | 新连接器域 + 机制协商器 |
| 文件系统 | 本地 / SMB NTLM / S3 AK-SK | `PASSWORD`/`TOKEN` kind + `embedded`/`ntlm` 协商器 + 每 mount 一通道 | 新连接器域（认证层零改动） |
| MongoDB / RabbitMQ / ZK / ES / Memcached | 多机制 + 多节点 | 同上模式：kind + 协商器 + 多通道 | 新连接器域，复用认证层 |

## 4.5 与 v1 兼容的具体做法

| v1 类型 | v2 对应 | 迁移方式 |
|---|---|---|
| `Credential(u,p)` | `StructuredCredential(PASSWORD,u,p)` | 静态工厂，自动转换 |
| `AuthStrategy` | `AuthNegotiator` 的子接口 | 保留旧接口，适配为单步协商器；`AuthStrategy` 标 `@Deprecated` 但不删 |
| `AuthState` | 单 grant 的 `GrantSet` | `GrantSet.of(AuthState)` 适配；`AuthContext.state()` 返回首个 grant 的兼容视图 |
| `AuthContext` | 保留，内部 stateSource 改读 `ChannelSession` | 方法签名不变 |
| `AuthMode.EMBEDDED` | `embedded` 协商器 | 枚举值保留，`authenticate()` 仍走原分支 |
| `MucpConnection.nativeHandle()` | `channel("primary").nativeHandle()` | 保留方法作为糖 |
| manifest capabilityHint | 不变 | v1 的能力空头问题独立修复，不在认证层处理 |

**升级路径**：先加新接口 + 适配器（不改任何现有实现）→ 新连接器用新接口 → 老连接器逐步迁移 → 最后才 deprecate 旧接口。全程老配置语义不变。

---

# 第五部分 完整评估：收益、成本、风险、路线、验收

## 5.1 收益评估

| 维度 | v1 现状 | v2 目标 | 可衡量指标 |
|---|---|---|---|
| 适配率 | 53 个系统中 4 个完全适配（7.5%） | 新增系统认证层零改动 | 新连接器改认证层文件数 = 0 |
| 凭证表达 | 2 字段 | 6 类 kind + factors + scope | 支持私钥/OAuth/证书/MFA |
| 协商能力 | 1 次往返 | 0..N 步状态机 | CSRF/Code+PKCE/SASL 可配置化 |
| 续期 | 重登录 | 按 grant 精确续期 | refresh_token / 证书轮换可用 |
| 通道 | 1 | N | 邮件收发、Kafka 多 broker、跳板机可用 |
| 安全 | TLS 无配置、Cookie 属性丢、host key 不校验 | TLS 一等配置、属性保全、可配校验 | 安全配置项数量 ≥ 5 |

## 5.2 成本评估

| 阶段 | 工作内容 | 改动量估计 | 风险 |
|---|---|---|---|
| P0 修补 | Cookie 属性保留、API_KEY 头名 bug、协议按 Facts 不猜、TLS 参数进配置 | 4 处，约 150 行 | 低（不改接口） |
| P1 接口落地 | L1–L4 新接口 + v1 适配器 | 新增 8 个类型，约 500 行 | 中（需保持老语义） |
| P2 协商器 | form-login 两步、oauth2-code-pkce、sasl、xoaUTH2、ntlm、embedded | 每类 60–120 行 | 中高（协议细节多） |
| P3 通道改造 | 邮件双通道、SSH 跳板、Kafka/Redis 连接器域 | 每域 200–400 行 | 高（能力层同步改造） |
| P4 能力补齐 | manifest 18 个能力 → 实现对齐 | 14 个能力 | 中（与认证无关，但需同批交付） |

## 5.3 风险评估

| 风险 | 说明 | 缓解 |
|---|---|---|
| 过渡期双模型并存 | 新旧接口同时存在可能分叉 | 适配器单向（旧→新），禁止新→旧回写；新连接器只准用新接口 |
| 默认行为漂移 | 新默认实现若与 v1 不同，老配置静默变化 | 每个新扩展点必须有契约测试锁定"默认 = v1 行为" |
| 多步协商引入状态 | Cookie/CSRF 暂存区在并发下串号 | 暂存区挂在每个 `NegotiationContext` 实例上，禁止 JVM 全局（`CookieHandler.setDefault` 的教训） |
| 凭证泄漏面扩大 | factors 多了，日志/审计更容易漏 | `ref()` 是唯一可观测字段；`StructuredCredential` 不实现 `toString` 原文输出 |
| 能力层不同步 | 认证改造完但 manifest 能力仍空头 | 把 P4 与 P3 绑定发布，每个连接器交付时能力声明=实现 |
| 过度设计 | 为"未来可能的需求"开太多 SPI | 遵守 1.9 约束 5：先实现需要的，不为假想场景开接口 |

## 5.4 演进路线

| 阶段 | 交付物 | 验证 |
|---|---|---|
| **v1.1 修补** | Cookie 属性、API_KEY 头名、协议不猜、TLS 参数、能力清单对齐 | 全量测试 + 四类连接器冒烟 + 新增 6 个回归断言 |
| **v2.0 模型** | L1–L4 接口 + 适配器 + embedded/form-login/oauth2 三个协商器 | 老配置全量回归；新接口契约测试 |
| **v2.1 认证补齐** | sasl/ntlm/xoaUTH2/kerberos/mtls + 多通道 | 邮件双通道、linux-key、Gmail 三项真实连接验证 |
| **v2.2 新连接器** | Redis / Kafka / 文件系统 / 数据库扩展 | 每域按映射表接入，认证层改动数 = 0 |
| **v3.0 企业能力** | PKCE、STS 临时凭证、证书轮换、统一可观测 | 安全审计与合规检查 |

每阶段的 DoD：编译零新增警告、测试数不减、契约测试锁定默认行为、文档同步更新。

## 5.5 验收标准

| 项 | 标准 |
|---|---|
| 向后兼容 | v1 全部配置与测试不改一行通过 |
| 认证层零改动 | 新增连接器时 `auth/` 目录 diff 为空 |
| 凭证安全 | 全仓 grep：secret/privateKey/token 原文不出现在日志与 `ref()` 之外的可观测字段 |
| Cookie 完整性 | CookieSet 保留 Secure/HttpOnly/Domain/Path/SameSite 五个属性 |
| 协商可控 | CSRF/hidden token 场景有契约测试，且暂存区不跨连接共享 |
| 多通道 | 邮件 `sendMessage` 与 `listMessages` 可在同一会话各自认证 |
| 续期精确 | refresh_token 续期不触发完整登录 |
| 能力对齐 | manifest 声明的能力数 = 实际实现数（或明确标注 unsupported） |

## 5.6 明确不做清单

| 建议 | 不做理由 |
|---|---|
| 推翻 v1 的 URL 唯一入口 | 与 v3 硬约束冲突，收益不足以抵消全链路改造风险 |
| 把认证层做成独立进程 | 凭证跨进程传递扩大攻击面，且当前无多租户需求 |
| 为每种协议造一个 Credential 类 | 违反统一抽象目标，用 `kind + factors` 表达即可 |
| 在 v2.0 一次性实现全部 14 个缺失能力 | 能力与认证解耦，分批交付，避免一次大爆炸合并 |
| 删除 `AuthStrategy` / `AuthState` | 第三方连接器依赖，deprecate 而非删除 |

---

# 附录 A 代码证据索引

| 结论 | 文件:行 |
|---|---|
| AuthScheme 7 值 | `auth/AuthScheme.java:15-36` |
| AuthMode 三值 | `auth/AuthMode.java:9-26` |
| PASSWORD 携带空操作、API_KEY 写死头名 | `auth/SchemeCarrier.java:28-53` |
| AuthState 单 value + 30s 提前续期 | `auth/AuthState.java:18-21,111-113` |
| EMBEDDED 只登记、value=null | `driver/support/AbstractDriver.java:155-157,171-173` |
| Credential 只取 username/secret | `BuiltinDatabaseDriver.java:68-73`、`BuiltinSshDriver.java:46-55`、`BuiltinMailDriver.java:65-67` |
| 登录一次往返 | `auth/support/AbstractAuthStrategy.java:52-65` |
| Cookie 属性丢失 | `auth/support/AbstractAuthStrategy.java:237-258`、`connector/web/WebSession.java:121-148` |
| 8443 猜成 http | `AbstractAuthStrategy.java:228-235`、`WebConnector.java:159-165`、`WebSession.java:144-148` |
| 续期 = 重登录 | `auth/AuthStrategy.java:42-44` |
| 邮件写死 imaps + trust 放行 | `driver/builtin/BuiltinMailDriver.java:52-67` |
| SSH 只密码 + 不校验 host key | `driver/builtin/BuiltinSshDriver.java:46-56` |
| MySQL 默认 useSSL=false | `driver/builtin/BuiltinDatabaseDriver.java:115-116` |
| 邮件探测假证据 | `connector/mail/MailConnector.java:45-48` |
| 邮件全量取回再截尾 | `connector/mail/MailConnector.java:97-105` |
| manifest 能力声明 | `mucp/src/main/resources/manifests/*.json` |
| 目录 45 个型号 + 8 个 unsupported | `mucp/src/main/resources/mucp-default.yml:518-527` |
| v1 授权三维度 + 四层接入 | `docs/docs/design-v3.md:549-660` |
| v1 不采纳 ConnectSpec / 保留 URL 唯一 | `docs/docs/architecture-review-v2.md:346-355` |
