# 顶层「连接器」工作台（MUCP）

入口：`/omni/demo/connector/index.html`，同时挂在顶层导航「数据 → 连接器」。

## 结构

- **四类分区**：WEB / DATABASE / SSH / MAIL，切换时独立维护表单、预设与已保存列表。
- **常见连接类型**：每类内置 MUCP 目录支持的型号预设，点击即填充表单。
  - WEB：通用 HTTP、表单登录、Bearer Token API
  - DATABASE：MySQL、PostgreSQL、Oracle
  - SSH：Linux SSH(22)、自定义端口
  - MAIL：163 IMAP、通用 IMAP
- **DATABASE 子目录**：分区内嵌原有 `db/connection-manager.html` 示例，可继续上传驱动、执行 SQL、保存数据源；该页的测试连接已改为 MUCP 优先。

## 调用链

```
预设/表单 → target
    POST /mucp/connector/api/probe   只读探测（不建会话）
    POST /mucp/connector/api/test    建连 + 能力验证（成功即回收会话）
    POST /mucp/connector/api/save    保存到本地连接器
    GET  /mucp/connector/api/saved?type=WEB  已保存列表（脱敏）
```

测试统一走 `MucpConnectorService`：四类业务配置翻译成 `EndpointSpec`，由 MUCP 负责解析、授权、建连与能力验证。保存由 `LocalConnectorStore` 复用 `ConnectorFactory` 分发到既有存储，不新建一套。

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
