# MUCP 业务服务：Web 层接入说明

> 本文说明 omni-dev 如何把 MUCP 框架接入业务 Web 层：业务 Service 做门面，Web Controller 暴露 HTTP 接口，底层由框架完成探测与连接。

## 1. 为什么要有业务服务层

MUCP 框架（`com.omni.framework.mucp`）提供的是零件：

- `EndpointResolver`：意图 → 事实（纯函数，无 IO）
- `ProbeEngine`：事实 → 系统结论
- `AbstractConnectionBuilder`：六阶段建连骨架
- `MucpSessionManager`：会话托管与回收

这些零件不关心"谁调用、配置从哪来、HTTP 怎么传"。业务服务层就是这层胶水：

```text
浏览器 / Agent
     │  HTTP
     ▼
MucpController  (/mucp/api)          ← Web 层：参数绑定、错误信封
     │
     ▼
MucpService                          ← 业务层：配置单例、流程编排、视图转换
     │
     ▼
MUCP Framework                       ← 框架层：探测 / 连接 / 会话
     │
     ▼
Web / DB / SSH / Mail 连接器
```

## 2. 两个核心概念

### 2.1 探测 ≠ 连接

**探测（probe）** 只回答"这个端点背后是什么系统"，不建连、不认证、不创建会话：

```text
url → EndpointSpec → EndpointFacts → ProbeEngine → ProbeVerdict
```

它的产物是结论（system / protocol / confidence / evidence），上层可以据此让用户确认，再决定是否连接。

**连接（connect）** 才走完整六阶段，产出已认证的活连接和会话：

```text
PARSE → RESOLVE → PROBE → VERIFY → LOAD → CONNECT → SESSION
```

关键点：**探测与连接共用同一条 RESOLVE 规则**，所以探测看到的事实与真正建连看到的一致，不会出现"探测说是 A，连接却按 B 处理"。

### 2.2 控制面与数据面分离

- `connect` 属控制面：只建立会话并移交能力入口，**不执行业务**。
- `invoke` 属数据面：用 sessionId 执行一次能力（fetchPage / query / exec / listMessages）。

凭证只接受引用（`credentialRef`），明文不进 URL、不进日志、不进错误信封。会话只持有引用与元数据，能力入口随会话移交。

## 3. HTTP 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/mucp/api/catalog` | 目录视图：连接器 / 型号 / 能力 / 运行时开关 |
| GET | `/mucp/api/connectors` | 当前注册的连接器与能力清单 |
| POST | `/mucp/api/probe` | 只读探测，不建连 |
| POST | `/mucp/api/connect` | 建连并托管会话，返回 sessionId |
| POST | `/mucp/api/invoke` | 用 sessionId 执行一次能力 |
| GET | `/mucp/api/sessions` | 活动会话列表 |
| POST | `/mucp/api/close` | 关闭会话 |

### 请求示例

探测：

```json
POST /mucp/api/probe
{
  "url": "https://github.com?credential=vault://demo/github",
  "props": { "connector": "web-connector", "system": "github" }
}
```

连接：

```json
POST /mucp/api/connect
{
  "url": "https://github.com?credential=vault://demo/github",
  "props": { "connector": "web-connector", "system": "github" }
}
```

调用能力：

```json
POST /mucp/api/invoke
{
  "sessionId": "sess_xxx",
  "capability": "fetchPage",
  "params": { "url": "https://github.com" }
}
```

所有响应统一为 `{ "success": true, "data": ... }` 或 `{ "success": false, "error": { type, code, message, retryable } }`。

## 4. 配置

配置分三层，低 → 高覆盖：

1. `classpath:mucp-default.yml`（内置目录：连接器 / 驱动 / 授权策略 / 指纹）
2. 系统属性 `mucp.config` 指定的 YAML 文件
3. 系统属性 `mucp.mock=true` 可强制切 MOCK 模式（不联网，凭证占位）

`MucpService` 进程内只加载一次配置并复用；自研 IoC 不支持 `@PostConstruct`，用双重检查懒加载。

## 5. 新增连接器需要改什么

框架侧：

1. 实现 `Connector` 与 `MucpDriver`
2. 在 `META-INF/services` 注册 `Connector` / `ConnectorModule`
3. 在 `manifests/<id>.json` 写能力清单
4. 在 `mucp-default.yml` 补型号、驱动与指纹

业务侧：**不用改**。`MucpService.catalog()` 与 `/mucp/api/connectors` 从注册表动态读取，前端据此渲染，不写死连接器列表。

## 6. 验证

冒烟测试覆盖：配置加载 → 目录 → 注册 → 只读探测 → 建连 → 会话 → 能力调用 → 关闭。

```text
=== 结果: 通过 17 / 失败 0 ===
```

测试脚本：`tmp/mucp-verify/MucpServiceVerify.java`（mock 模式，不联网）。
