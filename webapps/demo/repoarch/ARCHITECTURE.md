# RepoArch · 轻量架构分析模块

借鉴 repoarch 的极简理念：**Scan → Extract → Group → Score → 输出**，用正则换精度、以轻量换速度，输出单个自包含 HTML，无服务器、无 AI。

本实现接入 CodeStats 现有 Java Web 框架：后端提供分析 API，前端 demo 提供可视化工作台，导出仍保持"单 HTML 文件可独立打开"的部署模式。

## 流水线（Pipeline）

| 阶段 | 职责 | 实现文件 |
|---|---|---|
| **Scan** | 遍历目录，跳过 `.git` / `node_modules` / `venv` / `target` 等，按扩展名识别源码，控制深度/数量/大小 | `scanner/FileScanner.java` |
| **Extract** | 用正则提取 `import` / `require` / `using` / `#include` 等语句，仅 JDK 标准库 | `extractor/ImportExtractor.java`、`RegexImportExtractor.java`、`ExtractorRegistry.java` |
| **Group** | 文件映射到顶层组件：剥离 `src/main/java` 等源码根，Java 用包名最长公共前缀定位模块层；解析 import → 组件 | `grouper/ComponentGrouper.java` |
| **Score** | 依依赖网络中心性（入度×2 + 出度 + 体量）排名，识别核心组件 | `scorer/CentralityScorer.java` |
| **Build** | 组装统一 `ArchGraph`（节点/边/语言分布/元信息） | `service/RepoArchService.java` |
| **输出** | Mermaid / Graphviz DOT / JSON / 自包含 HTML 四种格式 | `exporter/*` |

## 目录结构与最小职责

```
后端  src/main/java/com/omni/business/assistance/repoarch/
├── model/         纯数据对象：ScanOptions / SourceFile / DependencyEdge / Component / ArchGraph
├── scanner/       目录扫描（Scan）
├── extractor/     语言导入提取（Extract）+ 注册表（开放-封闭：加语言只注册一条规则）
├── grouper/       组件分组与 import 解析（Group）
├── scorer/        中心性评分（Score）
├── exporter/      格式导出 + ExporterFactory 集中注册
├── service/       RepoArchService：只做流水线编排
└── controller/    RepoArchController：HTTP 入口，只做参数解析与响应封装

前端  webapps/demo/repoarch/
├── css/repoarch.css
├── js/core/       namespace（命名空间+事件总线）/ store（单一状态源）/ http（请求封装）
├── js/modules/    config / scan / graph / export —— 每个功能一个 service + controller
├── js/app.js      唯一编排入口
└── index.html     三栏工作台：左配置 / 中图 / 右排行·详情·导出
```

## API

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/repoarch/api/config` | 默认配置（排除目录、支持扩展名、导出格式） |
| POST | `/repoarch/api/analyze` | 执行扫描分析，body 为 ScanOptions JSON |
| POST | `/repoarch/api/export` | 导出指定格式，body = `{ graph, format }` |
| GET | `/repoarch/api/download?rootDir=&format=` | 扫描并直接导出下载 |

## 设计取舍

- **精度 vs 轻量**：正则无法处理条件导入、别名、动态 require，会有误报/漏报；换取零外部依赖与极快扫描。
- **分组启发式**：Java 以包名公共前缀后的段为组件（如 `...assistance` 后的 `repoarch`/`codestat`/`workbench`）；其他语言按路径前 N 段。
- **自包含导出**：HTML 导出把图数据 + 环形布局 SVG 渲染逻辑全部内嵌，双击即可查看，适合归档/分享/离线评审。
- **一致性**：后端沿用框架 `@Service/@Controller/@RequestMapping/@ResponseBody` 约定；前端沿用 `RA` 命名空间 + service/controller 分层，与主工作台 OmniCode 的 `OC` 架构同源。
