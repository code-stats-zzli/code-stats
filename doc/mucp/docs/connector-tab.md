# 顶层「连接器」工作台（MUCP）

入口：`/omni/demo/connector/index.html`，同时挂在顶层导航「数据 → 连接器」。

## 结构

左侧是三级目录树，右侧是对应配置与会话面板：

- **四类目录**：WEB / DATABASE / SSH / MAIL，可折叠展开。
- **场景**：每类下按使用场景分组（如 WEB 的「网站访问 / 接口调用」、DATABASE 的「关系型数据库 / 现有示例」）。
- **系统类型**：场景下的 MUCP 系统型号（key 对应 `mucp-default.yml`，如 `generic-http`、`mysql`、`mail-163`）。点击某一型号，右侧即显示该型号的配置表单；选中的 `system` 会随 target 传到 MUCP，真正决定建连用的系统型号。
- **DATABASE 子目录**：「现有示例 → 数据库连接管理（原有）」内嵌 `db/connection-manager.html`，可继续上传驱动、执行 SQL、保存数据源；该页的测试连接已改为 MUCP 优先。
- **会话面板**：连接测试成功后保留 `sessionId`，列出会话能力（query / exec / fetchPage / listMessages 等），可直接填写参数调用数据面能力，也可关闭会话。

## 调用链

```
目录选中系统类型 → 右侧表单 → target{type, system, ...}
    POST /mucp/connector/api/probe   只读探测（不建会话）
    POST /mucp/connector/api/test    建连 + 能力验证（保留会话，供能力测试）
    POST /mucp/connector/api/invoke  {sessionId, capability, params} 数据面调用
    POST /mucp/connector/api/close   关闭会话
    POST /mucp/connector/api/save    保存到本地连接器
    GET  /mucp/connector/api/saved?type=WEB  已保存列表（脱敏）
```

测试统一走 `MucpConnectorService`：四类业务配置翻译成 `EndpointSpec`（含前端选中的 system），由 MUCP 负责解析、授权、建连与能力验证。切换系统类型、重新测试、清空表单或关闭会话时都会回收上一个会话，避免泄漏。保存由 `LocalConnectorStore` 复用 `ConnectorFactory` 分发到既有存储，不新建一套。

## 本地存储映射

| 类型 | 存储位置 |
| --- | --- |
| WEB | `resources/transfer/connectors.json` |
| DATABASE | 数据源配置（`DataSourceConfigService`） |
| SSH | `resources/ssh-connections.json` |
| MAIL | `resources/discover/connectors.json`（通用记录） |

密码只在内存中注册为 MUCP 凭证引用；`/saved` 只返回引用与 `hasPassword`，不回传明文或密文。列表项点击可回填表单，但密码需重新输入。

## 注意

- 静态页面改完即时生效；新增/修改的后端接口需要**重启 28080 服务**才会生效。
- WEB 的 Token 字段（keyName / keyPrefix / tokenField）已随连接器一并落盘。
