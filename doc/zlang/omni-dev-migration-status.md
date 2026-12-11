# omni-dev ZLang 迁移状态、使用限制与兼容说明

更新时间：2026-12-11

## 1. 当前状态

omni-dev 的 `framework/z` 已从独立 `D:/work/git/zlang/zlang-core` 最新内核整体迁入，包路径统一为 `com.omni.framework.z.*`，共 111 个 Java 源文件。新内核是原先 omni-dev 旧内核的超集：

- 默认语法为类 Java 语法（`public static void main()`、`class`、`public/private` 字段与方法），v1 `fn/var/->` 语法保留兼容但不再作为演示入口。
- `ZHost` 是统一门面：源码引擎、SQL 数据面板、zdb 统一数据引擎、运行态快照、关系图、CHECKPOINT、内置示例全部经它暴露。
- `ZdbDataEngine` / `z.db.data.*` 同时承载对象数据面板与关系表；旧 `z.sql`、`z.console`、`z.store` 包中不再需要的实现已移除，关系表 zdb 的 `api/common/engine` 保留。
- `framework/z/db/config/ZdbConfig.java` 与 `framework/z/db/runtime/ZdbRuntime.java` 是 omni-dev 特有包装，继续作为 `JsonTableStore` 的默认内存后端；独立项目没有这两层，迁移中已保留。
- `webapps/demo/zlang/` 已替换为独立 zlang-web 最新演示界面，五个页签为源码运行、SQL 数据面板、一键示例、运行态、关于 Z；旧 zdb 页面保留在顶层独立「ZDB」tab，不再内嵌于 zlang。示例与演示源码复制到项目根 `examples/` 与 `demos/`。
- 后端 `ZlangService` / `ZlangController` 提供新版 `/zlang/api/*` 会话化 API，同时保留旧版无 `sessionId` 接口兼容老页面。

## 2. 使用限制

### 2.1 语言与 SQL

- 明确不实现：继承、接口、多态、数组、异常、字符串核心类型。
- v1 `fn/var/->` 语法只用于历史回归；新代码和演示统一使用类 Java 语法。
- SQL 支持建类/改类、字段增删改、方法增删、CRUD、`CALL`、`RUN`、事务、`DESCRIBE/SHOW`、CHECKPOINT 等 24 条命令。
- SQL 明确不支持 `JOIN`、子查询、`ORDER BY`、`LIMIT`、聚合；设计稿中的 `CASCADE`、`USING`、`CALL Class.method(...)` 也未实现。
- `WHERE` 支持 `= != <> < <= > >=`、`IS NULL/IS NOT NULL`、`AND/OR`；字段为基础八类型，`@n` 表示对象 OID。
- 源码引擎与数据面板尚未共享同一 oid 底座：当前由 `ZHost` 把 SQL 类渲染成源码前缀实现互通；SQL 事务与 zdb UndoLog 也尚未统一。
- 目录运行只加载完整类，不执行选中源码的 `main()`；顶层「单次运行」才按真实 `main()` 入口加载同目录源码并运行。

### 2.2 Web 演示台

- 每个浏览器会话由 `sessionId` 隔离，会话状态在 JVM 内存中，服务重启后失效；运行目录是系统临时目录下的 `zlang-omni-*`。
- 工作目录树以项目根（向上查找 `pom.xml`）为边界，排除 `.git/.idea/.workbuddy/.mvn/target/build/node_modules/.zrun` 及所有点开头目录，路径越界会被拒绝。
- 内置示例目录是白名单：`examples/v2/directory-demo`、`demos/dynamic-render`。
- 循环运行是守护线程；默认每 2 秒执行一次，工作目录示例由源码内置 `count(类名)` 决定停止条件，兼容旧 `TickCounter.step()` 100 次归零循环。
- 前端通过 `window.Auth.apiFetch` 调 `/zlang/api/*`，自动携带 omni-dev 登录 token；未登录时沿用平台统一认证行为。
- 后端新增 class 后，运行中的 JVM 必须重启才能加载新 class；纯前端文件改动刷新即可。

### 2.3 zdb 兼容

- zdb 仍是平台配置/页面分析/连接器等业务的默认存储后端，`JsonTableStore` 默认走 `ZdbRuntime`，磁盘后端只在 `storage.backend=disk` 时回退。
- 新版 ZLang 的 SQL 数据面板是统一数据引擎，不等于直接改写 `JsonTableStore` 的关系表；旧 zdb 的库表浏览、CRUD、SQL、持久化入口保留在顶层独立「ZDB」tab。
- zdb 启动从磁盘 JSON 加载数据到内存，按配置周期持久化；冒烟验证加载 15 张表、50 行数据正常。

## 3. API 映射

新版前端调用 `/zlang/api/*`，所有新版响应为 `{ok:true, <key>:...}`；错误为 `{ok:false, error:...}`。

| 路径 | 用途 |
| --- | --- |
| `GET /zlang/api/health` | 引擎健康 |
| `POST /zlang/api/session` | 新建会话 |
| `POST /zlang/api/source/run` | 运行 Z 源码 |
| `GET /zlang/api/directories` | 示例目录 |
| `GET /zlang/api/source/tree` | 白名单源码浏览 |
| `POST /zlang/api/source/create-class` | 目录/文件仅注册完整类 |
| `GET /zlang/api/workspace/tree` | 工作目录树 |
| `GET /zlang/api/workspace/run-targets` | `main()` 运行候选 |
| `POST /zlang/api/workspace/run` | 单次运行工作目录源码 |
| `POST /zlang/api/invoke` | 调用顶层函数 |
| `POST /zlang/api/sql` | SQL 数据面板 |
| `POST /zlang/api/demo` | 一键示例 |
| `POST /zlang/api/live/start`、`/live/stop` | 循环运行 |
| `GET /zlang/api/status`、`/graph` | 运行态与关系图快照 |

旧接口 `/zlang/api/overview|source|load|run|execute|invoke-name|reset|sql-legacy|checkpoint|runtime|limit` 保留，响应为 `{success, data}`。

## 4. 主题适配

- 页面加载顺序：`style.css`（独立 zlang 最新样式）→ `assets/css/theme.css`（omni-dev 设计令牌，必须在其后）→ `zlang-theme.css`（把独立项目的暗色变量映射到 `--ui-*`）。
- `global.js` 提供 context path 与 `Auth.apiFetch`；`assets/js/theme-config.js` 负责主题切换、BroadcastChannel/storage 同步。
- ZLang 顶栏已压缩：移除图标与标题副标题，状态点与「新会话」按钮移入页签横栏右侧。
- 顶层 ZDB 页加载 `theme.css` → `zdb.css` → `zdb-theme.css`，并引入 `theme-config.js`，通过 BroadcastChannel 与父页面实时同步主题。

## 5. 验证结果

- 后端整体编译：通过（迁移动态生成代码、ZlangService、ZlangController、ZdbService、ZdbController、JsonTableStore 同批编译）。
- 前端 JS 语法：app.js 与 8 个模块全部 `node --check` 通过；zlang 内嵌 zdb 页面已移除。
- 静态引用：新版 HTML 的脚本引用全部存在；动态弹窗字段由 `runtime-tab.js` 创建，不属于静态 HTML 缺失。
- 服务直连冒烟：18/18 通过，覆盖 health、session、examples、源码运行、invoke、SQL CRUD、目录树、工作目录运行、状态/关系图、示例、循环启停、CHECKPOINT、zdb 兼容概览。
- 需重启 28080 端口服务以加载新编译 class；之后从顶层 `ZLang` tab 进入。
