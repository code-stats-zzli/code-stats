# omni-dev 缺失功能迁移实现方案

> 对比基线：`D:/work/git/omni-dev`（单体参考项目，1150 个 Java 类）
> 目标项目：`D:/work/git/merge/code-stats-framework`（多模块拆分项目，865 个 Java 类）
> 生成时间：2026-12-21
> 说明：本文基于**源码全量类名规范化比对**（忽略 `framework/ext` 重定位差异），非基于旧文档推断。旧文档《Framework项目下一步改造计划.md》中"omni-business 只有 face 模块"的描述已严重过时，实际已有 37 个业务模块 / 419 个文件，请以本文为准。

---

## 一、结论摘要

当前项目**已经完成 codestats 经典 31 个模块的主体迁移**：框架层 8+4 个子包、业务层 37 个模块、前端 face 40 个视图均已落地。真正的缺口不是"老模块没搬完"，而是 **omni-dev 后期新增的三大子系统 + 4 个配套页面**尚未迁移：

| 层级 | 已覆盖 | 缺失 | 缺失体量 |
|---|---|---|---|
| 框架层 `framework` | 16 个子包（tomcat/spring/mybatis/jdbc/pool/log/spider/crawler/unzip/converter/crypto/datacube/jstats/resource + ext 中 codestats/expression/scriptexec/swag） | **mucp / z / zprobe** 三大子系统 + 少量零散类 | **301 个类** |
| 工具层 `common` | cache/datasource/excel/expression/util/converter | 基本无缺口，仅少量零散工具 | ≈0（converter 已上移至 framework） |
| 业务层 `business` | 37 个模块（agent/autotest/table/workbench/officesuite/repoarch/…） | mucp / zdb / zlang / workbench-env | 15 个类 |
| 页面层 `webapps` | face 40 个视图（比 demo 更全） | **mucp / zdb / zlang / connector** 4 个页面 | 4 个模块 |

> 一句话：**缺的是"AI 接入协议（MUCP）+ 自研语言数据库（ZLang/ZDB）+ 网络探测（ZProbe）"这三条新能力线，以及它们的 4 个前端页面。**

---

## 二、缺失清单（精确到类 / 包）

### 2.1 框架层缺口（`src/main/java/com/omni/framework/`）

| 子系统 | 参考路径 | 文件数 | 核心内容 |
|---|---|---|---|
| **MUCP** | `framework/mucp/**` | 122 | 统一接入控制协议运行时：auth(26)+auth/cas(13)+auth/support(9)、probe(8)、fingerprint、message(7)、module(6)、catalog(5)、driver(5)+builtin(4)、connector(database/mail/ssh/web)、resolver(5)、session、handoff、builder、spec、url、util(5)、error |
| **Z 引擎** | `framework/z/**` | 111 | 自研 Z 语言 + 嵌入式 zdb：z/db 整套（SQL AST 13 + lexer/parser/exec + data/store 8 + data/engine 4 + index 4 + txn 3 + jdbc + api/cli/config/runtime）、z/lang(6)、z/compiler、z/engine、z/vm、z/runtime(5)、z/host、z/legacy（旧内核 ast 10 + lexer 3 + sema 3 + parser） |
| **ZProbe** | `framework/zprobe/**` | 59 | 网络探测/指纹识别：model(18)、fingerprint(8)、web(7)、conn(6)、pipeline(5)、auth(5)、probe、guard(3)、replay(3)、mucp(3)、config |
| 零散 | `framework/util` | 4 | JsonUtil / TypeConverter / ReflectionUtil / ExceptionUtil —— **实际已迁到 `omni-common/common/util`，不算真缺失，仅需确认无引用残留** |
| 零散 | `framework/spring/mvc` | 2 | BoundaryFinder / HandlerMapping（需确认是否已内联为内部类或改名） |
| 零散 | `framework/codestats` | 2 | ByFileNameSorter（sorter）、GitIgnoreLoader（util 下重复路径，config 下已有） |
| 零散 | `framework/tomcat/servlet` | 1 | HelloServlet（演示类，建议不迁） |

### 2.2 工具层缺口（`common/`）

**无实质缺口。** omni-dev `common` 共 29 个类，当前 `omni-common` 35 个类已全部覆盖：cache、datasource、excel、expression、util；`converter` 按设计已上移至 `omni-framework/common/converter`。仅需确认 `common/expression` 的 2 个类与 `framework/ext/expression` 的分工边界。

### 2.3 业务层缺口（`business/assistance/`）

| 模块 | 参考路径 | 文件数 | 核心内容 |
|---|---|---|---|
| **mucp** | `business/assistance/mucp/**` | 9 | MucpController/MucpConnectorController + MucpService/MucpBatchProbeService/MucpInteractiveDetectService/MucpCasService/MucpConnectorService/ZprobeUnifiedService + LocalConnectorStore |
| **zdb** | `business/assistance/zdb/**` | 2 | ZdbController / ZdbService（旧 zdb 库表浏览/CRUD/SQL） |
| **zlang** | `business/assistance/zlang/**` | 2 | ZlangController / ZlangService（新版 `/zlang/api/*` 会话化 API） |
| workbench-env | `business/assistance/workbench/env/**` | 2 | env 的 controller/service（workbench 子模块补齐） |

### 2.4 页面层缺口（`webapps/`）

当前 `face` 有 40 个视图（agent/db/code/workbench/officesuite/builder/repoarch/three/…），比 demo 的经典模块更全。对照 demo 的 35 个一级模块，真正缺的是 omni-dev 后期新增的 4 个：

| 页面 | 参考路径 | 说明 |
|---|---|---|
| **mucp** | `webapps/demo/mucp/` | 8 js + css + index.html：api/fingerprint/portscan/range/runner/scenario/page-tabs；**zprobe 能力由此页面承载** |
| **zdb** | `webapps/demo/zdb/` | zdb.js + 2 css + index.html：库表浏览/CRUD/SQL |
| **zlang** | `webapps/demo/zlang/` | app.js + 8 个 tab js（source/sql/examples/runtime/graph/about等）：新版 Z 语言演示台 |
| **connector** | `webapps/demo/connector/` | connector.js/css/html：连接器管理 |

> 注：demo 是"传统 HTML 页面版"，face 是"SimpleVue 组件化版"。迁移目标应保持 face 技术路线，将 4 个页面改写为 `face/views/<模块>/Index.js`，复用 `ModulePage` + `_api` + ui 组件，而非照搬 demo 的原生页面。

---

## 三、按功能模块拆分（迁移单元）

将缺失内容重组为 5 个可独立交付的功能模块 + 1 个收尾模块：

```
M1  MUCP 统一接入协议      framework/mucp(122) + business/mucp(9) + 页面 mucp(含 zprobe)
M2  ZLang 自研语言引擎      framework/z 的语言/编译/VM 部分(约 45) + business/zlang(2) + 页面 zlang
M3  ZDB 嵌入式数据引擎      framework/z 的 db 部分(约 66) + business/zdb(2) + 页面 zdb
M4  ZProbe 网络探测         framework/zprobe(59) —— 后端能力，前端并入 M1 页面
M5  Connector 连接器       页面 connector(4)；后端 connector 由 M1 的 mucp/connector 提供
M6  零散补齐与联调          6 个零散框架类 + workbench/env + 全局编译/启动/渲染验收
```

**模块间依赖关系：**

```
M6(零散/util) ──► M2(ZLang) ──► M3(ZDB)      (ZDB 复用 z/db 数据引擎，ZLang 门面 ZHost 聚合两者)
       │
       └──► M4(ZProbe) ──► M1(MUCP) ──► M5(Connector 页面)
                              │
                         (mucp 页面依赖 zprobe 探测能力)
```

---

## 四、分模块实现方案

### M1 — MUCP 统一接入协议

**目标**：把 omni-dev 的 MUCP（Model Unified Connection Protocol）运行时迁入，使平台具备"识别未知端点 → 下载连接器 → 吸收认证 → 托管会话 → 移交 MCP"的 Agent 接入能力。

**落位**（延续项目 ext 分层策略，MUCP 是业务相关框架扩展）：
- `omni-framework-extend/src/main/java/com/omni/framework/ext/mucp/**`（122 类，包名 `com.omni.framework.mucp` → `com.omni.framework.ext.mucp`，保持内部引用一致）
- `omni-business/src/main/java/com/omni/business/assistance/mucp/**`（9 类）
- 配置/消息 schema：`resources/mucp/`（从 omni-dev `doc/mucp/schemas` 与 `resources/mucp` 取）

**依赖**：`omni-common`（JsonUtil/YamlConfigLoader）、`omni-framework`（web/mvc、spring context）、tess4j/bcprov 若指纹模块用到。

**步骤**：
1. 整体拷贝 `framework/mucp/**` 到 ext 模块，包名统一加 `.ext`，全局替换 import。
2. 优先迁 auth/cas、connector、driver 三条主干（被 service 依赖），再迁 probe/message/module/resolver/session。
3. 迁 business/mucp 的 9 个类，controller 路径保持 `/mucp/api/*`。
4. 处理外部依赖：`cas`/`ssh`/`mail` 连接器依赖 jsch、jakarta.mail（父 pom 已有 jsch，需补 mail）。
5. 编译门禁：`mvn -pl omni-framework-extend,omni-business -am compile`。

**验收**：启动后 `/mucp/api/*` 返回 200；MUCP health/spec 接口可访问。

---

### M2 — ZLang 自研语言引擎

**目标**：迁入从独立 zlang-core 最新内核迁移来的 Z 语言引擎（类 Java 语法、VM、runtime），提供会话化 `/zlang/api/*`。

**落位**：
- `omni-framework-extend/.../ext/z/` 下仅语言相关包：`compiler/`、`lang/`、`engine/`、`vm/`、`runtime/`、`host/`、`legacy/`（约 45 类）
- `omni-business/.../zlang/`（controller/service 2 类）
- `resources/examples/`、`demos/`（白名单示例：`examples/v2/directory-demo`、`demos/dynamic-render`）

**依赖**：`omni-common`（配置加载）、zdb 数据引擎（M3，ZHost 门面聚合）。

**步骤**：
1. 先迁 `z/legacy/**` 与 `z/lang/**`（基础 AST/词法/语义），再迁 `compiler`/`engine`/`vm`/`runtime`/`host`。
2. 保留 `ZHost` 统一门面；保留新内核类 Java 语法，v1 `fn/var/->` 作兼容。
3. 迁 `ZlangService`/`ZlangController`，实现 `omni-dev-migration-status.md` 中列出的 18 个 `/zlang/api/*` 接口。
4. 会话状态用 JVM 内存 + sessionId（与参考一致），工作目录以项目根为边界做路径校验。
5. 编译门禁：`mvn -pl omni-framework-extend,omni-business -am compile`。

**验收**：`/zlang/api/health` + 18 项直连冒烟（源码运行、invoke、SQL、目录树、状态/关系图、循环启停）通过。

**风险**：源码引擎与数据面板尚未共享 oid 底座（参考文档明确），迁移时保持现状，不做统一重构。

---

### M3 — ZDB 嵌入式数据引擎

**目标**：迁入 z/db 数据引擎，作为平台配置/页面分析/连接器的默认存储后端，并保留旧 zdb 库表浏览能力。

**落位**：
- `omni-framework-extend/.../ext/z/db/**`（约 66 类：SQL AST/lexer/parser/exec、data/store/engine/sql、index、txn、jdbc、api/cli/config/runtime）
- `omni-business/.../zdb/`（controller/service 2 类）

**依赖**：`omni-common`；`ZdbConfig`/`ZdbRuntime` 是 omni-dev 特有包装，必须保留（JsonTableStore 默认内存后端）。

**步骤**：
1. 迁 `z/db/config/ZdbConfig`、`z/db/runtime/ZdbRuntime`（包装层优先）。
2. 迁 `z/db/data/**`（JsonTableStore 等存储引擎）与 `z/db/sql/**`（AST/lexer/parser/exec）。
3. 迁 `z/db/index`、`txn`、`jdbc`、`api`/`cli`。
4. 保留 `storage.backend=disk` 的磁盘回退分支。
5. 迁 business/zdb，保留旧 `/zdb/api/*` 库表浏览/CRUD/SQL/持久化入口。

**验收**：加载 15 张表 / 50 行数据正常；CHECKPOINT 与持久化周期任务可用。

---

### M4 — ZProbe 网络探测

**目标**：迁入 zprobe 后端能力（端口扫描、指纹识别、协议探测、replay），为 MUCP 页面提供探测数据。

**落位**：`omni-framework-extend/.../ext/zprobe/**`（59 类，包名加 `.ext`）。

**依赖**：`omni-framework`（web/pipeline）、jsch（SSH conn）。

**步骤**：
1. 迁 `model/`(18) 数据模型（无外部依赖，先迁）。
2. 迁 `fingerprint/`(8)、`conn/`(6)、`pipeline/`(5)、`guard/`、`replay/`。
3. 迁 `auth/`(5)、`web/`(7)、`mucp/`(3)（与 MUCP 对接部分，需在 M1 之后或同步）。
4. 迁 `config`。

**验收**：探测接口返回结构化指纹；M1 的 `/mucp/api/portscan`、`fingerprint` 可消费。

---

### M5 — Connector 页面

**目标**：补齐前端连接器管理页面。

**落位**：`omni-bootstrap/webapps/face/views/connector/Index.js` + 在 `layout/App.js` 挂载 tab。

**依赖**：M1 的 mucp/connector 后端接口。

**步骤**：按 face 范式（`ModulePage` + `_api` + ui 组件）重写 demo/connector 的原生页面；API 走 `views/_api`。

**验收**：浏览器渲染 + 真实数据加载。

---

### M6 — 零散补齐与联调

**目标**：清理零散缺口并完成全局验收。

**任务**：
1. 确认 `framework/util` 的 4 个类已在 `omni-common/common/util`，清理残留引用（**不重复迁移**）。
2. 确认 `spring/mvc/BoundaryFinder`、`HandlerMapping` 是否已内联/改名；若确为独立类且被引用，补迁到 `omni-framework/spring/mvc`。
3. `codestats/sorter/ByFileNameSorter` 补迁到 ext/codestats/sorter（若代码分析排序需要）；`GitIgnoreLoader` 已有 config 版本，不重复。
4. `workbench/env` 的 controller/service 补迁（2 类）。
5. `HelloServlet` 演示类不迁。
6. 前端 mucp/zdb/zlang 三个页面按 face 范式补齐（可与 M1/M2/M3 并行，前端先行、API 后校准）。
7. 全局 CSS 令牌统一、全量 44 视图渲染验证、`mvn clean package` 成功。

---

## 五、实施路线图与工期

| 阶段 | 模块 | 人天 | 依赖 | 门禁 |
|---|---|---|---|---|
| 0 | 基线备份 + 零散类确认（M6 前半） | 2 | — | `mvn clean package` 通过 |
| 1 | M2 ZLang 语言引擎 | 18 | 0 | 18 项 `/zlang/api/*` 冒烟 |
| 2 | M3 ZDB 数据引擎 | 14 | 0（与 M1 并行） | 15 表/50 行加载 + CHECKPOINT |
| 3 | M4 ZProbe 网络探测 | 8 | M3 | 探测接口结构化返回 |
| 4 | M1 MUCP 统一接入 | 20 | M4（探测能力）、M3 | `/mucp/api/*` 200 |
| 5 | M5 Connector + M6 前端 4 页面 | 10 | M1/M2/M3 | 44 视图渲染无断链 |
| 6 | M6 全局联调与验收 | 8 | 全部 | 全量构建 + 启动冒烟 |

**总计约 80 人天**：单人串行约 4 个月；2 人并行（后端/前端分工）约 2 个月；3 人并行（框架/业务/前端三线）约 1.5 个月。

---

## 六、关键风险与建议

1. **包名重定位是最大坑**：omni-dev 是单模块 `com.omni.framework.*`，当前项目 ext 模块用 `com.omni.framework.ext.*`。迁移必须"包名加 `.ext` + 全局替换 import"，否则编译期大量 NoClassDefFound。建议用 IDEA 全局 Replace in Files，迁一个包编译一个包。
2. **Z 内核体量大且耦合**：z/db 与 z/lang 通过 `ZHost` 聚合，M2/M3 需同批推进、统一编译，避免拆到一半无法启动。
3. **依赖方向纪律**：严格 `common → framework → framework-extend → business → bootstrap` 单向。MUCP 的 service 若反向依赖 business，用反射或上移到 bootstrap 解决（参考《项目设计方案.md》对 ScreenshotAssistantBootstrap 的处理）。
4. **不要照搬 demo 页面**：demo 是原生 HTML，face 是 SimpleVue 组件化且已绕过 3 处编译器缺陷（具名 slot、v-if 分支组件、v-show/:style 包裹组件）。新页面必须沿用 `ModulePage` + `App.js` 手动 `mount()` 范式。
5. **前端先行、后端跟进**：前端先按参考 Controller 路径封装 `_api`，后端迁移到位后逐模块校准字段，避免"有壳无数据"。
6. **建议起点**：从阶段 0（确认零散类）+ M3 ZDB 开工——ZDB 被 M2/M1 共同依赖，且改动 isolated、风险低，能快速让新能力线跑起来。

---

## 附：数据来源与核对方法

- 类名比对：对两边 `src/main/java` 全量 `.java` 文件取相对 `com/omni/` 的规范化路径，将当前项目 `framework/ext/` 段归一化后做集合差集，得到 316 个缺失类（301 框架 + 15 业务）。
- 页面比对：对比 `omni-dev/webapps/demo` 的 35 个一级模块目录与 `code-stats-framework/omni-bootstrap/webapps/face/views` 的 40 个视图目录，并结合 `index.html` 导航确认 4 个缺页。
- 子系统语义：参考 `doc/mucp/README.md`（MUCP 协议定位）、`doc/zlang/omni-dev-migration-status.md`（Z 内核迁移状态/API 映射/限制）。
