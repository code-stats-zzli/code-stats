# Framework 项目下一步改造计划

> 状态基线：2026-12-01（前端第 1 批改造已完成并验证通过）
> 适用范围：仅 `code-stats-framework` 项目（omni-parent-framework 分支），不改动 code-stats 单体项目

---

## 一、当前完成度盘点

### 1.1 已完成（本轮前端改造）

| 类别 | 内容 | 状态 |
|---|---|---|
| 前端模块 | `code`（原有）+ `db`/`files`/`agent`/`autotest`/`webanalysis`/`transfer`/`three`/`monitor`/`script`/`crypto`（新增 10 个） | ✅ 11 个 tab，全部 SimpleVue 组件化 |
| 共享设施 | `views/_api/index.js`（统一 API 层）、`views/_shared/ModulePage.js` + `index.js`（复用外壳） | ✅ 已落地 |
| 应用外壳 | `layout/App.js` 重写为手动 `new Component().mount()` 切换，规避编译器缺陷 | ✅ 已验证 11 tab + 切换渲染 |
| 框架缺陷规避 | 具名 slot、`v-if` 分支组件解析、`v-show`/`:style` 包裹组件三处缺陷已绕开 | ✅ 有明确范式 |

### 1.2 剩余差距（精确实测）

**前端**：codestats demo 共 31 个业务模块，已迁移 10 个（+code/原有），**剩余 21 个**：

| 优先级 | 剩余模块 | 规模特征 |
|---|---|---|
| P1 工具类 | `converter`/`expression`/`docs`/`preview`/`webpreview`/`diagram`/`spider`/`opensource`/`systemcheck`/`login`/`user`/`common`/`assets` | 多为 1-3 个 js，轻量 |
| P2 数据类 | `repoarch`(12 js)/`questionbank`/`apiexplorer`/`diskmanager`(12 js)/`sys`(6 js) | 中等复杂 |
| P3 大型 | `workbench`(30 js)/`builder`(22 js)/`officesuite`(14 js) | 巨型模块，需拆解 |

**后端框架层**：codestats `framework` 有 20 个子包；framework 分支 `omni-framework` 8 个 + `omni-framework-extend` 4 个 = 12 个已覆盖，**剩余 8 个子包、约 88 个 java 文件**：

| 缺口子包 | 文件数 | 说明 |
|---|---|---|
| `unzip` | 25 | 解压工具，业务模块（importfile/unzip）依赖 |
| `jstats` | 18 | 代码统计核心，需下沉到 ext 模块 |
| `crawler` | 14 | 爬虫，spider/webanalysis 依赖 |
| `converter` | 10 | 格式转换，业务 formatconverter 依赖 |
| `spider` | 10 | 网页抓取，webanalysis/spider 依赖 |
| `datacube` | 8 | 数据立方体，页面分析依赖 |
| `crypto` | 2 | 加解密，前端 crypto 模块后端支撑 |
| `resource` | 1 | 资源加载 |

> 注：`codestats`/`expression`/`scriptexec`/`swag` 已在 `omni-framework-extend` 中（分别 68/43/10/4 文件），无需重复迁移。

**后端 common 层**：framework `omni-common` 有 `cache`/`datasource`/`expression`/`util` 4 子包（34 文件），对照 codestats 缺 `converter`、`excel` 等工具。

**后端业务层**：codestats `business.assistance` 有 **37 个模块、约 420 个 java 文件**；framework `omni-business` 目前**只有 `face` 模块（controller/model/service 三层，约 7 文件）**。这是最大缺口。

**前端 CSS**：11 个模块的内联 style 已按 `face.css` 令牌编写，但尚未抽成公共组件样式层，`face.css` 与模块 style 有重复。

---

## 二、总体原则（延续本轮已确立的口径）

1. **框架/组件优先且必须复用**——先补齐框架层与共享组件，业务模块只能消费既有 API，不得自建轮子。
2. **后端按依赖顺序迁移**——common → framework 缺口 → business；被依赖者先迁（如 `crypto`/`unzip` 是业务前置）。
3. **前端按模块目录改造**——全部放 `face/views/<模块>/`，用 SimpleVue + ui 组件 + `ModulePage` 外壳，API 走 `views/_api`。
4. **前端先行、后端跟进**——前端按 codestats 原 Controller 路径封装 API，后端迁移到位后联调校准字段。
5. **每阶段设门禁**——编译通过 + 启动冒烟 + 浏览器渲染验证，不通过不进入下一阶段。

---

## 三、分阶段实施计划

### 阶段 1：后端 common 层补齐（约 3 人天）

**任务**
- 从 codestats `common` 迁移 `converter`/`excel` 等工具到 `omni-common` 对应子包
- 统一 `omni-common` 的 package 命名（保持 `com.omni.common.*`）

**依赖**：无（起始阶段）
**产出**：`omni-common` 工具子包补齐
**门禁**：`mvn -pl omni-common compile` 通过

---

### 阶段 2：后端 framework 缺口子包迁移（约 15 人天）

**任务**（按依赖顺序）
1. `crypto`(2) / `resource`(1) — 无外部依赖，最先迁
2. `unzip`(25) / `converter`(10) — 依赖 crypto/resource
3. `crawler`(14) / `spider`(10) — 依赖 unzip、http 工具
4. `datacube`(8) / `jstats`(18) — 依赖 crawler，统计核心

**放置策略**：纯框架能力放 `omni-framework`；业务相关扩展（`jstats`/`spider`/`datacube`）放 `omni-framework-extend`，与现有 `codestats`/`expression` 同级。

**依赖**：阶段 1
**产出**：8 个子包 / 88 文件迁移完成，`omni-framework` + `omni-framework-extend` 覆盖 codestats 全部 20 个 framework 子包
**门禁**：`mvn -pl omni-framework,omni-framework-extend -am compile` 通过

---

### 阶段 3：后端 business 核心模块迁移（约 30 人天）

**任务**：优先迁移已做前端的 10 个模块对应的后端 controller/service/model，让前端 API 能真正对接：

| 前端模块 | 对应 codestats business 模块 | 文件数 |
|---|---|---|
| db | `table`/`directory`/`importfile` | 19+2+12 |
| files | `discover`/`compress` | 14+3 |
| agent | `agent` | 10 |
| autotest | `autotest` | 45 |
| webanalysis | `webanalysis`/`pageanalysis` | 2+12 |
| transfer | `transfer` | 19 |
| three | `three3d` | 9 |
| monitor | `systemmonitor`/`sys` | 16+22 |
| script | `scriptengine` | 4 |
| crypto | `crypto` | 3 |

**依赖**：阶段 2
**产出**：`omni-business` 下按模块分目录（如 `business/db`、`business/agent`），每个含 controller/service/model
**门禁**：`mvn -pl omni-business -am compile` 通过；启动后至少 `/face/api/code/*` + 3 个新模块 API 返回 200

---

### 阶段 4：前端 API 联调校准（约 8 人天）

**任务**
- 逐模块核对 `views/_api/index.js` 封装的路径与实际迁移后的 Controller 路径、字段名
- 修正前端字段映射（本轮前端字段是按原 Controller 推断的，需校准）
- 补充错误态、空态处理

**依赖**：阶段 3
**产出**：11 个模块 API 全部真实可用
**门禁**：浏览器实测每个模块能加载真实数据（非 mock）

---

### 阶段 5：前端剩余模块 P1（工具类，约 12 人天）

**任务**：新增 13 个轻量模块目录，全部用 `ModulePage` + ui 组件 + `_api` 范式：
`converter`/`expression`/`docs`/`preview`/`webpreview`/`diagram`/`spider`/`opensource`/`systemcheck`/`login`/`user`/`common`/`assets`

**依赖**：阶段 3（API 层已校准，范式已稳定）
**产出**：13 个新模块 tab，总数达 24 个
**门禁**：语法校验 + 浏览器渲染验证

---

### 阶段 6：前端剩余模块 P2/P3（数据类 + 大型，约 28 人天）

**任务**：
- P2 数据类：`repoarch`/`questionbank`/`apiexplorer`/`diskmanager`/`sys`（5 个）
- P3 大型：`workbench`/`builder`/`officesuite`（3 个，需拆成多子视图，如 workbench 的 30 js 拆为 _shared + 子面板）

**依赖**：阶段 5
**产出**：31 个模块全部迁移，前端功能对齐 codestats
**门禁**：全部模块渲染验证 + 导航无断链

---

### 阶段 7：后端 business 剩余模块（约 30 人天）

**任务**：迁移剩余 27 个 business 模块（`workbench` 73 文件、`autotest` 已做、`officesuite` 27、`systemcheck` 19、`repoarch` 19、`transfer` 已做等），按前端模块分组迁移。

**依赖**：阶段 3（框架/API 范式稳定），可与阶段 5/6 并行
**产出**：`omni-business` 覆盖 codestats 全部 37 个业务模块
**门禁**：`mvn -pl omni-business -am compile` 通过

---

### 阶段 8：CSS 公共样式层与集成验收（约 6 人天）

**任务**
- 抽取各模块内联 style 中的公共样式到 `face.css`（按钮组、卡片网格、表单栅格、状态标签）
- 统一设计令牌（颜色/间距/圆角/字号），消除重复
- 全量集成验收：31 tab 渲染 + API 联调 + 启动冒烟 + 构建打包验证

**依赖**：阶段 6 + 阶段 7
**产出**：样式统一、功能完整的可交付版本
**门禁**：`mvn clean package` 成功；浏览器端 31 个模块逐个渲染通过

---

## 四、工期汇总

| 阶段 | 内容 | 人天 | 可并行性 |
|---|---|---|---|
| 1 | common 补齐 | 3 | — |
| 2 | framework 缺口 8 子包 | 15 | 依赖 1 |
| 3 | business 核心 10 模块 | 30 | 依赖 2 |
| 4 | 前端 API 联调 | 8 | 依赖 3 |
| 5 | 前端 P1 工具类 13 模块 | 12 | 依赖 3，与 4 部分并行 |
| 6 | 前端 P2/P3 8 模块 | 28 | 依赖 5 |
| 7 | business 剩余 27 模块 | 30 | 依赖 3，与 5/6 并行 |
| 8 | CSS 统一 + 集成验收 | 6 | 依赖 6+7 |

**总计约 132 人天**

- 单人串行：约 6.5 个月
- 2 人并行（前端/后端分工）：约 3.5 个月
- 3 人并行（前端/框架/业务三线）：约 2.5 个月

> 本轮已完成的前端 10 模块约 20 人天不计入上述剩余工期。

---

## 五、关键风险与建议

1. **SimpleVue 编译器缺陷**（已发现 3 处）：具名 slot 不渲染、`v-if` 分支组件不解析、`v-show`/`:style` 包裹组件不渲染。**后续所有模块必须沿用本轮范式**：`ModulePage` 的 `actions` 数组 prop + `App.js` 手动 `mount()`，不要回退到 slot 或条件渲染组件。
2. **字段映射校准**：本轮前端字段是按 Controller 路径推断的，阶段 4 必须逐模块联调，否则页面有壳无数据。
3. **巨型模块拆解**：`workbench`/`builder`/`officesuite` 各含 20-30 js，直接照搬会违背"组件复用"原则，应在阶段 6 先抽象共享子视图再迁移。
4. **后端 business 体量**：37 模块 420 文件是最大工作量，建议阶段 7 尽早启动并与前端并行，避免成为关键路径瓶颈。
5. **建议起点**：从阶段 1+2（common + framework 缺口）开工——它们是所有业务模块的前置依赖，且改动 isolated、风险低，能快速让 framework 层"完整可用"。

---

## 六、立即可执行的第一步

若确认开工，我可立即执行：

- **阶段 1**：迁移 `omni-common` 的 converter/excel 工具
- **阶段 2**：迁移 `omni-framework` 的 crypto/resource/unzip/converter（前 4 个无强依赖子包）

这两步完成后，`mvn compile` 全绿，为阶段 3 的业务模块迁移扫清框架依赖。请确认是否开始。
