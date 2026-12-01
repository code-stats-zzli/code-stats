# Framework 项目完整改造实施计划与工期估算

> **目标**：以 `code-stats-framework/`（omni-parent-framework 分支）为**唯一改造对象**，把 `code-stats/`（master 单体版）的框架层、common 工具、业务模块、自研 SimpleVue 前端**完整迁移改造过来**，按模块目录划分，前端组件优先复用。
> **原则**：后端分为 framework（框架）+ common（工具）+ business（业务）；前端分为框架（SimpleVue）+ 组件（可复用）+ 业务页面（按目录）；**先框架、再组件复用、再功能 API、最后页面与 CSS**。
> **编制时间**：2026-12-01　｜　**基线**：framework 342 个 Java / 单体 843 个 Java

---

## 一、现状差距盘点（实测数据）

### 1.1 后端差距

| 层次 | 单体版（源） | framework 版（目标现状） | 缺口 |
|---|---|---|---|
| **框架层** | 20 个子包 / 385 文件 | omni-framework 175 + extend 125 = 300 文件 | **缺 8 个子包 ~85 文件** |
| **common 工具层** | 6 子包 / 29 文件 | 4 子包 / 34 文件 | 缺 converter、excel；util/expression 已具备 |
| **业务层** | assistance 37 模块 / ~420 文件 | 仅 face 7 文件 | **缺 37 个业务模块 ~420 文件** |
| 合计 | 843 文件 | 342 文件 | **~500 文件待迁移改造** |

**框架层缺失的 8 个子包**（需从单体迁入 framework 或 extend）：

| 子包 | 文件数 | 归属建议 | 说明 |
|---|---:|---|---|
| `crawler` | 14 | framework-extend → 独立 crawler | CrawlEngine/HttpPageFetcher/BrowserPageFetcher/LinkExtractor/UrlClassifier/AuthProbe |
| `unzip` | 25 | framework-extend | 压缩包处理 + PathTraversalGuard |
| `jstats` | 18 | framework-extend → 独立 jstats | JVM 监控，5 种 jstat 解析器 |
| `converter` | 10 | common | 格式转换（ConverterRegistry + builtin） |
| `spider` | 10 | framework-extend | CSDN 爬虫核心 |
| `datacube` | 8 | framework-extend | CubeEngine + ProviderRegistry |
| `crypto` | 2 | **common**（需下沉） | CryptoUtil + CryptoKeyStore（被 common 依赖，必须在 common 层） |
| `resource` | 1 | **common**（需下沉） | JsonTableStore（JSON 表存储，业务与框架共用） |

**业务层缺失的 37 个模块**（按领域归类到 omni-business）：

| 领域包（建议） | 包含的单体模块 | 文件数小计 |
|---|---|---:|
| `business/ai` | agent(10)、workbench(73)、questionbank(3)、screenshot(12)、projectassistant | ~98 |
| `business/devtool` | autotest(45)、api(2)、apipublisher(6)、scriptengine(4)、expression(2)、formatconverter(4) | ~63 |
| `business/analysis` | codestat(4)、repoarch(19)、pageanalysis(12)、webanalysis(2)、projectanalysis(5)、three3d(9)、datacube(4) | ~55 |
| `business/file` | directory(2)、officesuite(27)、transfer(19)、compress(3)、unzip(4)、importfile(12)、diskmanager(10)、webpreview(5) | ~82 |
| `business/data` | table(19)、datasource、connection(3)、crypto(3) | ~25 |
| `business/system` | sys(22)、systemcheck(19)、systemmonitor(16)、cluster(10)、auth(7)、introduction(2)、discover(14)、spider(3) | ~93 |
| **face（已有）** | face | 7（已存在） |

> 说明：领域划分参照 `doc/项目设计方案.md`，但以"目录聚合、包名尽量不改"为务实原则，避免大规模改包名导致的编译风险。

### 1.2 前端差距

| 层次 | 单体版（源） | framework 版（目标现状） | 结论 |
|---|---|---|---|
| **框架层（SimpleVue 核心）** | vue/core 11 文件（Vue2 defineProperty 风格，无虚拟 DOM） | vue/core 11 + VNode/Patch/Router/Scheduler + ui/* 15 个组件 | ✅ **framework 更先进，直接复用，不回退** |
| **公共组件层** | 散落在 demo 各模块，无统一组件 | 已有 ui/*(15)、components/*(3)、shared/*(7)、utils/*(4) | ⚠️ 组件库已有，需在迁移中复用 |
| **业务页面** | demo 31 模块目录，HTML 58 / JS 255 / CSS 61 | 仅 face 13 文件 | **缺 31 个业务模块页面** |

**关键判断**：framework 的 SimpleVue 已含虚拟 DOM（VNode/Patch）、路由（Router）、调度器（Scheduler）和成套 UI 组件，架构上比单体版更新。因此前端改造的正确方向是**把单体的业务页面按 framework 的新框架/组件体系重写适配**，而不是把旧的 defineProperty 版本搬过来——正好符合"框架组件务必复用"的要求。

---

## 二、目标目录结构

### 2.1 后端

```
code-stats-framework/
├── omni-common/                      # 工具层（无自研依赖）
│   └── com/omni/common/
│       ├── util/ cache/ datasource/ expression/     (已有)
│       ├── converter/        ← 迁入单体 converter(10) 中的通用部分
│       ├── excel/            ← 迁入单体 common/excel(1) + 单体 util 中 ExcelUtil
│       ├── crypto/           ← 迁入单体 framework/crypto(2)【下沉】
│       └── resource/         ← 迁入单体 framework/resource(1) JsonTableStore【下沉】
├── omni-framework/                   # 核心框架层
│   └── com/omni/framework/
│       ├── spring/ tomcat/ jdbc/ mybatis/ log/ pool/ web/ util/   (已有)
├── omni-framework-extend/            # 框架扩展层
│   └── com/omni/framework/ext/
│       ├── codestats/ expression/ scriptexec/ swag/   (已有)
│       ├── crawler/ unzip/ jstats/ spider/ datacube/   ← 迁入
├── omni-business/                    # 业务层（按领域模块目录）
│   └── com/omni/business/
│       ├── face/                                       (已有)
│       ├── ai/ devtool/ analysis/ file/ data/ system/   ← 37 模块按领域聚合迁入
├── omni-bootstrap/                   # 启动 + 配置 + webapps
│   ├── com/omni/Bootstrap.java
│   └── webapps/
│       ├── vue/                      # 框架层：SimpleVue 核心（复用，勿回退）
│       ├── shared/                   # 公共组件层：ui/* components/* shared/* utils/*
│       │   └── css/theme.css  js/global.js  icons/   ← 从单体 assets 迁入统一
│       └── business/                 # 业务页面（按目录，与后端模块一一对应）
│           ├── agent/ code/ db/ autotest/ workbench/ three/ transfer/ ...  ← 31 模块迁入
```

### 2.2 依赖关系（严格单向，禁止环）

```
omni-bootstrap  →  omni-business  →  omni-framework-extend  →  omni-framework  →  omni-common
      ↑                  ↑                     ↑                      ↑
   页面/CSS          业务 API/Service      扩展框架能力            核心容器/IOC/MVC     工具/加密/存储
```

**下沉决策**：`crypto`、`resource(JsonTableStore)` 必须放 common（被业务与框架共用）；`converter`、`excel` 放 common；`crawler/jstats/unzip/spider/datacube` 放 framework-extend（框架能力，非核心容器）。

---

## 三、实施顺序（用户指定：框架 → 组件复用 → API → 页面 CSS）

```
阶段0 基线校准 → 阶段1 后端框架层 → 阶段2 common工具层 → 阶段3 前端框架组件层
      → 阶段4 业务模块后端 → 阶段5 业务功能API → 阶段6 业务页面+CSS → 阶段7 集成验收
```

每个阶段都必须：**编译通过 + 启动冒烟通过**后才进入下一阶段（沿用 `项目设计方案.md` 的纪律）。

---

## 四、分阶段任务拆解与工期估算

> 工期口径：按**1 名熟悉本项目的开发者**、每天有效工时 6h 估算。括号内为乐观/基准/保守（人天）。多人并行时见第 5 节。

### 阶段 0：基线校准（1.5 / 2 / 3 人天）
- 统一 Java 版本冲突（extend 的 26 → 17）、补全 dependencyManagement（4 个内部模块）、补 relativePath
- 修复 webapps 打包（移入 `omni-bootstrap/src/main/resources` 或 pom 声明 `<resources>`），保证 fat jar 内含前端
- 建立 `git tag baseline-before-migrate`
- **产出**：`mvn clean install` 成功，fat jar 启动后 `/omni/` 首页可访问

### 阶段 1：后端框架层补齐（6 / 8 / 11 人天）
迁移单体缺失的 6 个框架子包到 framework-extend（crawler14 / unzip25 / jstats18 / spider10 / datacube8），包名改 `com.omni.framework.ext.*`：
- 逐个迁移并编译，处理对 spring/jdbc/common 的依赖方向
- 把 `PlaywrightStealthUtil` 归位 spider；清理 `CacheFactory` 对不存在 CaffeineCache 的反射
- **产出**：8 个子包编译通过，无反向依赖

### 阶段 2：common 工具层补齐（3 / 4 / 6 人天）
- `crypto`(2)、`resource/JsonTableStore`(1) **下沉到 omni-common**（关键：这是业务与框架共用的前置依赖）
- `converter`(10)、`excel`(1) 迁入 common
- 清理 `metedata` 拼写、绝对路径残留
- **产出**：common 层自洽，framework/business 可引用

### 阶段 3：前端框架与公共组件层（4 / 6 / 9 人天）—— **复用核心阶段**
- **不回退** framework 已有的 VNode/Patch/Router/Scheduler
- 从单体迁入统一资源：`assets/css/theme.css`、`theme-config.js`、`global.js`、`icon-map.js`、`iconify.js`、`icons/common/*`（129 个 SVG）、55/58 个 HTML 的公共注入
- 沉淀可复用组件：把单体各模块重复的「表格/表单/弹窗/树/上传/图表」抽取到 `shared/ui/*`，制定组件 API 规范
- **产出**：组件库可独立被业务页面 import，1 个示范页面验证复用链路

### 阶段 4：业务模块后端迁移（20 / 28 / 38 人天）—— **最大工作量**
按领域分 6 批迁移 37 个模块（~420 文件），每批遵循"先 Model → Service → Mapper → Controller"：
1. data 批（table/connection/crypto ~25）
2. system 批（sys/systemcheck/systemmonitor/cluster/auth/discover/spider ~93）
3. file 批（directory/officesuite/transfer/compress/unzip/importfile/diskmanager/webpreview ~82）
4. ai 批（agent/workbench/questionbank/screenshot ~98）
5. analysis 批（codestat/repoarch/pageanalysis/webanalysis/projectanalysis/three3d ~55）
6. devtool 批（autotest/api/apipublisher/scriptengine/expression/formatconverter ~63）
- 包名 `com.omni.business.assistance.*` → `com.omni.business.<领域>.*`
- 处理跨模块依赖、循环依赖、与 `server.filters` 认证挂接
- **产出**：omni-business 编译通过，所有 Service/Controller 可被容器扫描注册

### 阶段 5：业务功能 API 联调（8 / 12 / 16 人天）
- 逐模块启动服务，用 curl/浏览器验证 Controller 端点（约 150+ 个 API）
- 修复 Mapper 代理、参数绑定、JSON 存储路径、静态资源前缀（`/omni/demo/...`）问题
- 挂回认证（AuthFilter → server.filters），dev/deploy 双模式
- **产出**：核心 API 端到端通过，无 500 错误

### 阶段 6：业务页面 + CSS 迁移改造（16 / 24 / 34 人天）
- 31 个业务模块页面按目录迁入 `webapps/business/*`
- **用阶段 3 的组件库重写**：页面只写业务布局，通用表格/表单/弹窗/图表一律 import 公共组件（这是"组件务必复用"的落地）
- CSS 收敛到 `theme.css` 令牌体系，消灭内联硬编码色值，接入样式配置面板
- **产出**：55+ 页面可访问，组件复用率 ≥ 60%，无重复 CSS

### 阶段 7：集成测试与验收（5 / 8 / 12 人天）
- 全模块回归（编译 + 启动 + 页面巡检 + API 冒烟）
- 修复遗留：README 端口/启动类、dependency-reduced-pom、空目录、死代码
- **产出**：可交付的 framework 项目

### 工期汇总

| 阶段 | 内容 | 乐观 | 基准 | 保守 |
|---|---|---:|---:|---:|
| 0 | 基线校准 | 1.5 | 2 | 3 |
| 1 | 后端框架层补齐 | 6 | 8 | 11 |
| 2 | common 工具层 | 3 | 4 | 6 |
| 3 | 前端框架组件层（复用核心） | 4 | 6 | 9 |
| 4 | 业务模块后端（37 模块） | 20 | 28 | 38 |
| 5 | 业务功能 API 联调 | 8 | 12 | 16 |
| 6 | 业务页面 + CSS（31 模块） | 16 | 24 | 34 |
| 7 | 集成验收 | 5 | 8 | 12 |
| **合计（人天）** | | **63.5** | **92** | **129** |

**按三大块归集**（用户关注口径）：

| 块 | 基准人天 | 占比 |
|---|---:|---:|
| **框架**（后端框架层 + common + 前端框架组件 + 基线） | 20 | 22% |
| **公共组件**（组件库沉淀 + 资源统一） | 6 | 7% |
| **业务**（业务后端 + API + 页面 CSS + 验收） | 72 | 71% |
| **总计** | **92 人天** | 100% |

---

## 五、工期换算与并行建议

| 团队规模 | 预计自然周期（基准 92 人天） | 说明 |
|---|---|---|
| **1 人** | **约 4.5 个月**（按 20 工作日/月） | 串行，最稳妥，避免冲突 |
| **2 人**（后端 + 前端分工） | **约 2.5 个月** | 后端做阶段1/2/4/5，前端做阶段3/6，阶段0/7 协作 |
| **3 人**（框架 / 业务后端 / 前端） | **约 2 个月** | 框架负责阶段1/2/3，业务后端阶段4/5，前端阶段6，需强接口约定 |

**并行前提**：阶段 0 必须先完成（统一构建与打包）；阶段 2 的 crypto/resource 下沉必须先于阶段 4 业务迁移；阶段 3 的组件库 API 必须先冻结，阶段 6 才能大规模复用。

**关键路径**：阶段 0 → 阶段 2 → 阶段 4（业务后端 28 人天，最长）→ 阶段 5 → 阶段 6 → 阶段 7。

---

## 六、风险与缓解

| 风险 | 影响 | 缓解措施 |
|---|---|---|
| 业务模块 420 文件的包名/依赖改动量大 | 高 | 分批迁移，每批编译通过再继续；包名只改一级领域，其余不动 |
| 跨模块循环依赖（如 workbench ↔ agent ↔ table） | 高 | 提前画依赖图；用接口下沉到 common/framework 解耦；必要时保留领域内聚合 |
| 前端页面 250 JS 重写触及大量内联样式 | 中 | 组件库先冻结 API；页面分批改造；CSS 用令牌批量替换脚本 |
| framework 自带 SimpleVue 与单体版行为差异 | 中 | 示范页面先验证组件链路；不把旧 defineProperty 版本回迁 |
| 认证从 master 移植时 server.filters 机制缺失 | 中 | 阶段 5 统一挂回，参照 master 的 `business.assistance.auth` |
| 工期低估（尤其业务联调） | 中 | 采用基准 92 人天，预留保守档 129 人天缓冲；每阶段冒烟门禁 |

---

## 七、验收标准（Definition of Done）

1. `mvn clean install` 全绿，fat jar 内含 webapps 与 resources
2. 5 个模块依赖单向无环，版本统一 17
3. 37 个业务模块 + 8 个框架子包 + common 工具全部到位，共 ~842 文件
4. 150+ API 端点冒烟通过，认证 dev/deploy 双模式可用
5. 55+ 页面可访问，业务页面组件复用率 ≥ 60%，CSS 无重复硬编码色
6. README 与代码一致（端口、启动类、功能矩阵）

---

## 八、结论

本次改造是一次**约 500 文件的系统性迁移**，工作量集中在业务层（占 71%）。按单人估算需 **~92 人天（约 4.5 个月）**，2 人分工约 **2.5 个月**，3 人并行约 **2 个月**。

**最重要的三个决策**：
1. **框架不回退**——framework 的 SimpleVue（虚拟 DOM + Router + 组件库）比单体版新，直接复用；
2. **crypto/resource 下沉 common**——它们是业务与框架共用的前置依赖，必须最先迁；
3. **组件库先行冻结**——阶段 3 先定好公共组件 API，阶段 6 的 31 个页面才能真正复用而非各写各的。

> 若需开工，建议从**阶段 0（基线校准）**开始；我可以立即执行阶段 0 与阶段 1 的框架层迁移。
