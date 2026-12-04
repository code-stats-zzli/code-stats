# 网站分析与连接测试的 MUCP 改造说明

> 本文说明网站分析与连接测试如何从「各自直连」改造为「统一走 MUCP 服务」，以及四类连接器的构建方式。

## 1. 改造前的问题

改造前，业务侧有三条互不相通的链路：

| 场景 | 原实现 | 问题 |
|---|---|---|
| 网站分析的 Web 连接 | `WebAnalysisService` 直接调 `LoginHelper` + `WebConnectorService` | 探测/登录逻辑与框架重复，无统一会话托管 |
| 数据库连接测试 | `TempConnectionManager` 直接用 `SimpleDataSource` | 不识别系统型号，无探测结论，驱动问题靠异常兜底 |
| 四类连接器 | 散落在 transfer / datasource / sys / discover 四个模块 | 新增类型要改多处，能力清单前端写死 |

框架侧其实已经有完整的四类连接器（web / database / ssh / mail）与六阶段建连骨架，只是业务层没有消费。

## 2. 改造后的统一链路

```text
业务连接器配置（WebConnector / DataSourceConfig / SshConnection / 邮箱记录）
     │  toEndpoint()：配置 → MUCP 意图（凭证换成 vault 引用）
     ▼
MucpConnectorService                       ← 业务层统一门面
     │
     ├─ probe()            只读探测，回答"背后是什么系统"
     ├─ test()             建连 + 能力验证（SELECT 1 / echo / fetchPage / listMessages）
     ├─ connect()          建连并交给会话管理器托管
     ├─ invoke()           数据面能力调用
     └─ close()            会话回收
     │
     ▼
MucpService → MUCP Framework               ← 控制面：PARSE/RESOLVE/PROBE/VERIFY/LOAD/CONNECT
     │
     ▼
Web / DB / SSH / Mail 连接器                ← 数据面：原生协议请求
```

**关键原则**：MUCP 只管控制面（能不能连、会话在哪），数据面流量仍走原生协议。
网站分析抓页面继续用 `CrawlEngine`，只是会话资料（Cookie / Token）来自 MUCP Web 会话。

## 3. 四类连接器的映射

统一服务 `MucpConnectorService` 把业务配置翻译成 `EndpointSpec`：

| 业务类型 | MUCP connector | system | 验证能力 |
|---|---|---|---|
| WEB | `web-connector` | `generic-http` | `fetchPage` |
| DATABASE | `database-connector` | mysql / oracle / postgresql / sqlserver | `query`（SELECT 1） |
| SSH | `ssh-connector` | `linux` | `exec`（echo） |
| MAIL | `mail-connector` | `generic-imaps` | `listMessages` |

- 数据库支持两种入口：已有 `DataSourceConfig`，或连接测试表单里的 JDBC URL（查询参数如 `useSSL` 原样透传）。
- Web 连接器的首页进 `homeUrl` 字段，登录地址进业务参数 `loginUrl`，自定义请求头进 `header.*`。
- 明文密码只在调用点瞬时存在，注册进 MUCP 内存保险库后换回 `vault://biz/...` 引用。

## 4. 网站分析的改造

`WebAnalysisService.prepareSession` 的顺序：

1. 有连接器时先走 MUCP：探测（记录到 `mucpProbe`）→ 建连 → 拿到 `sessionId`。
2. 从 MUCP Web 会话导出 Cookie / Token，注入 `CrawlOptions.SessionState`。
3. 爬虫用这份会话资料抓页面；任务结束（完成 / 失败 / 停止）统一关闭 MUCP 会话。
4. MUCP 任一步失败时回退原 `LoginHelper` 逻辑，保证既有功能不受影响。

`status` 接口新增 `mucpProbe` / `mucpSession` 字段，便于前端显示会话来源；
`/webanalysis/api/mucpTypes` 返回四类连接器目录。

## 5. 连接测试的改造

`ConnectionManagerController./test` 改为 MUCP 优先：

1. 用表单里的连接串构造 `EndpointSpec`；
2. MUCP 只读探测，拿到识别出的系统型号与置信度；
3. MUCP 建连 + `SELECT 1` 能力验证，成功返回 `sessionId`（兼容字段 `tempId`）；
4. 只有 MUCP 因驱动类问题失败时，才回退 `TempConnectionManager` 并返回结构化 `driver_load` 诊断。

`/execute` 走 MUCP 会话的 `query` 能力，`/close` 按 `sess_` 前缀区分 MUCP 会话与旧临时连接。
响应里的 `mucp: true/false` 标明实际走的链路。

## 6. Web 接口

### 统一连接器入口 `/mucp/connector/api`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/types` | 四类连接器与能力目录 |
| POST | `/probe` | 只读探测：`{"type":"WEB","target":{...}}` |
| POST | `/test` | 建连 + 能力验证 |
| POST | `/connect` | 建连并托管会话 |
| POST | `/invoke` | 数据面能力调用 |
| POST | `/close` | 关闭会话 |

`target` 按类型填写：
- WEB：`{homeUrl, loginUrl, username, password, id, ...}`
- DATABASE：`{jdbcUrl, dbType, username, password, version}` 或 `{host, port, database, dbType, username, password}`
- SSH：`{host, port, username, password}`
- MAIL：`{host, port, username, password, id}`

### 既有入口的兼容变化

- `/connection/api/test`、`/execute`、`/close`：MUCP 优先，保留旧路径兜底，响应新增 `mucp` / `probe` / `verify` 字段。
- `/webanalysis/api/status`：新增 `mucpProbe` / `mucpSession`。
- `/webanalysis/api/mucpTypes`：新增，返回四类连接器目录。

## 7. 安全边界

- 明文凭证不进 URL、不进日志、不进错误信封；端点 URL 里只有 `vault://biz/...` 引用。
- 注册凭证使用稳定 key，重复测试覆盖同一条目，避免长跑进程凭证无限增长。
- 网站分析任务结束强制回收 MUCP 会话；连接测试能力验证失败时立即关闭半开会话。
- 会话资料（Cookie / Token）只在进程内从 MUCP 传给爬虫，不回传浏览器。

## 8. 验证结果

mock 模式端到端冒烟 **24/24 全绿**：

- 四类连接器目录完整；
- WEB / DATABASE / SSH / MAIL 各自探测返回正确 connector，建连 + 能力验证成功；
- Web 会话资料可读且不含明文凭证；数据库 `query` 能力可调用；
- 会话关闭与重复关闭幂等；端点 URL 不含明文。

## 9. 调试

- 无网 / 演示环境：`-Dmucp.mock=true`；
- 指定配置：`-Dmucp.config=<path>`；
- 配置合并顺序：内置目录打底 → 指定文件覆盖 → 业务层动态凭证注册。
