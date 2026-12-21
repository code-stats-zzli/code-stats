# Office / PDF 处理套件 · 预览功能设计文档

> 状态：方案评审稿（未实现）
> 目标：为办公套件增加"文件预览"能力，区分结构化预览与所见即所得预览，分三期落地。

## 1. 现状与问题

### 1.1 现状核查

| 入口 | 当前行为 | 本质 |
|---|---|---|
| 解析 tab | 上传 → 4 种解析器（docx/xlsx/pptx/pdf）→ `SuiteDoc` → 前端"标签+文本"裸列表 | 结构化大纲，无样式/图片/版式 |
| 导出 tab | "预览 HTML" → 后端返回 `text` 字段 → `textContent` 显示 | 纯文本，未渲染 |
| 转换 tab | 无预览，直接下载 | 无 |

项目内无 pdf.js、无 iframe 渲染、无任何可复用预览组件。

### 1.2 核心结论

- 已有 `parse → SuiteDoc → export` 完整管线和 `HtmlExporter`，这是预览的最佳底座。
- "预览"与"解析"是两件事：预览要版式与可读性，解析要结构化给下游用。二者共用 `SuiteDoc` 数据契约，但渲染层应独立成模块，不得污染 parse。
- 真正缺的是"原貌预览"（所见即所得），其中只有 PDF 值得且能够以合理成本做到高保真；Office 三件套的精确版式前端无法原生还原。

## 2. 设计目标与原则

1. **一套中间模型**：所有格式预览都以 `SuiteDoc` 为输入，避免 N 套预览器。
2. **分层交付**：L1 结构预览（零依赖）→ L2 PDF 原生预览（pdf.js）→ L3 Office 原貌（LibreOffice，按需）。
3. **前后端职责**：后端只负责"字节 → SuiteDoc"或"字节 → 可预览字节流"，前端负责"数据 → 视觉"。
4. **安全**：任何 HTML 注入渲染必须 sandbox；预览接口与下载接口同样做路径穿越校验。
5. **不重复造轮子**：能复用 `HtmlExporter` / `/converter/api/download` 的就不新写。

## 3. 能力分层模型

| 层次 | 定义 | 输入 | 输出 | 依赖 | 成本 |
|---|---|---|---|---|---|
| **L1 结构预览** | 语义级还原：标题分级、表格成表、列表/代码/引用分样式 | `SuiteDoc` | 带 CSS 的 HTML 片段 | 无 | 低 |
| **L2 转换预览** | 复用导出器把文档转成 HTML/PDF 再渲染 | `SuiteDoc` | HTML / PDF | 已有导出器 | 低-中 |
| **L3 原貌预览** | 与源文件在 Office/PDF 阅读器中一致 | 原始字节 | PDF.js 渲染 | pdf.js / LibreOffice | 中-高 |

保真度递增，成本也递增；建议按需止步于 L2 的 PDF 分支。

## 4. 分格式方案矩阵

| 格式 | 方案 | 层次 | 保真度 | 新增依赖 |
|---|---|---|---|---|
| PDF（上传件） | pdf.js 直接渲染原始字节 blob | L3 | 高，所见即所得 | pdf.js 前端库 |
| PDF（导出件） | 导出后复用同一 pdf.js 预览 | L3 | 高 | 同上 |
| DOCX | POI 解析 → `SuiteDoc` → 前端语义渲染 | L1 | 中，保结构与文字，丢图片/精确版式 | 无 |
| XLSX | 解析为表格块 → 前端渲染 `<table>`（含表头） | L1 | 中，保数据丢样式 | 无 |
| PPTX | 解析文本块 → 前端按"页"渲染成幻灯片卡片 | L1 | 中低，保文字丢图形 | 无 |
| HTML | `iframe srcdoc` 直接加载 | L2 | 高 | 无 |
| Markdown | 前端轻量 md→HTML，或复用后端导出 HTML 后 srcdoc | L2 | 高 | marked.js（可选） |
| TXT | `<pre>` 文本展示 | L1 | 高 | 无 |

### 关键取舍说明

- **为什么 Office 不做 L3**：docx/pptx 的版式由样式继承、浮动对象、主题等决定，浏览器无法原生还原；唯一现实路径是服务端 LibreOffice 转 PDF，机器开销大、部署重，除非有明确的"与 Office 一致"验收要求，否则不建议。
- **为什么 PDF 值得做 L3**：PDF 是版式固定格式，pdf.js 成熟稳定，一次投入覆盖"上传预览 + 导出预览"两个场景，是性价比最高的原生预览。

## 5. 后端设计

### 5.1 新增 API

| 路径 | 方法 | 请求 | 响应 | 说明 |
|---|---|---|---|---|
| `/officesuite/api/preview` | POST | multipart：file + source（源格式） | `{success, mode, html?, downloadUrl?}` | 统一预览入口：文本类返回 html 片段，二进制落盘返回下载地址 |
| `/officesuite/api/preview-file` | GET | `?name=storedName` | 二进制流 `application/pdf` | PDF 预览字节流（pdf.js 用），复用 `TempFileManager.resolve` 的严格路径校验 |

说明：

- `preview` 不新造解析逻辑，内部调用 `OfficeSuiteService.parse()` 得到 `SuiteDoc`；
- 对 PDF 分支，`preview` 直接把上传字节经 `TempFileManager.store` 落盘，返回 `downloadUrl`（pdf.js 用 fetch 取字节），**不重新导出**——保证所见即所得的是原文件本身；
- 对 HTML/MD/TXT，直接返回文本（HTML 需 sanitize 或交给前端 sandbox隔离）；
- 对 docx/xlsx/pptx，返回 `SuiteDoc`，由前端 L1 渲染器出图。

### 5.2 目录变更（仅新增，不动现有）

```
controller/OfficeSuiteController.java   + preview / preview-file 两个方法
service/OfficeSuiteService.java         + preview(byte[], source) 封装
```

无需新增 Parser/Exporter——预览复用 parse 结果。

### 5.3 响应契约

```json
// L1 结构化（docx/xlsx/pptx）
{ "success": true, "mode": "structured", "doc": { "title": "...", "blocks": [...] } }

// L2 内联（html/md/txt）
{ "success": true, "mode": "inline", "text": "..." }

// L3 PDF 原貌
{ "success": true, "mode": "binary", "previewUrl": "/officesuite/api/preview-file?name=xxx.pdf" }
```

前端按 `mode` 分派到不同渲染器，渲染逻辑完全在前端。

## 6. 前端设计

### 6.1 目录结构

```
webapps/demo/officesuite/
  index.html                        + 预览 tab / 预览区容器
  css/officesuite.css               + 预览区样式（受主题变量约束）
  js/core/                          不变
  js/modules/export/{service,controller}    改造：预览 HTML 走 iframe.srcdoc
  js/modules/parse/{service,controller}     改造：结果区复用统一预览渲染器
  js/modules/preview/               新增（按现有功能单位拆分）
    preview-service.js              POST /preview、按 mode 取预览数据
    preview-controller.js           tab 编排：选文件 → 请求 → 选择渲染器 → 展示
    preview-renderer.js             L1 核心：SuiteDoc → HTML 片段（标题/表格/列表/代码/引用）
    pdf-preview.js                  L3：pdf.js 初始化、worker 配置、翻页/缩放
```

### 6.2 预览服务（preview-service.js）

```
preview(file, source)   → POST multipart 到 /officesuite/api/preview
                         返回 { mode, doc|text|previewUrl }
```

沿用 `core/http.js` 的 `apiUrl()` 拼接 context path，禁止硬编码 `/omni`。

### 6.3 渲染器（preview-renderer.js）

输入 `SuiteDoc`，输出 HTML 字符串，按 block.type 分派：

| block.type | 渲染 |
|---|---|
| title / heading | `<h1>`…`<h4>`，按 level |
| paragraph | `<p>` |
| list | `<ul><li>` |
| table | `<table><thead><tbody>`，识别 headerRow |
| code | `<pre><code>` |
| quote | `<blockquote>` |

所有文本必须经 `U.esc()` 转义后再拼入 HTML，防止 XSS。

### 6.4 PDF 预览（pdf-preview.js）

```
1. fetch(previewUrl) → arrayBuffer → Blob('application/pdf') → blob URL
2. pdfjsLib.getDocument({ url: blobUrl }) → PDFDocumentProxy
3. 逐页 render 到 <canvas>（按容器宽度缩放）
4. 控件：上一页/下一页、页码、缩放 +/-
```

要点：

- worker 路径与 pdf.js 版本匹配，本地随静态资源部署，不走 CDN（离线可用）；
- 预览完 `URL.revokeObjectURL` 释放；
- 大 PDF 只渲染当前页，避免一次性建几十个 canvas。

### 6.5 与现有 tab 的集成

- 解析 tab：解析成功后，结果区从"裸列表"换成 `preview-renderer` 渲染的富文本；保留"查看原始结构"折叠项。
- 导出 tab：HTML/MD/TXT 预览改为 `iframe.srcdoc`（md 先转 HTML）；二进制产物旁增加"预览"按钮走 L2/L3。
- 新增独立"预览"tab（可选）：统一上传入口，自动识别格式并选择渲染策略，作为上述两个 tab 的快捷方式。

### 6.6 安全

- HTML 预览 iframe 必须 `sandbox="allow-same-origin"`（不放行 scripts）；
- `preview-renderer` 所有动态文本转义；
- `preview-file` 下载/预览接口复用 `TempFileManager.resolve` 的路径穿越校验（已实现）；
- pdf.js 关闭外部链接自动跳转。

## 7. 数据流

```
上传文件
   │
   ├─ PDF ──────────────► TempFileManager 落盘 ──► pdf.js 渲染原文件（L3 原貌）
   │
   ├─ HTML/MD/TXT ──────► 读文本 ──► iframe.srcdoc / md→HTML（L2 内联）
   │
   └─ DOCX/XLSX/PPTX ───► Parser ──► SuiteDoc ──► preview-renderer（L1 结构化）
                                        │
                                        └─ 导出时亦可走 HtmlExporter → srcdoc（L2）

导出文件 ──► 目标格式 ──┬─ PDF ──► pdf.js（L3）
                       └─ HTML ──► iframe.srcdoc（L2）
```

## 8. 分期实施计划

### 一期 · L1 结构预览增强（零依赖，最快见效）

- 新增 `preview-renderer.js`，把解析结果渲染成带样式的 HTML（标题/表格/列表/代码/引用）。
- 解析 tab 结果区接入渲染器；导出 tab 的 HTML 预览改 `iframe.srcdoc`。
- 验收：上传 docx/xlsx/pptx 后能看到结构清晰、表格成型的预览；HTML 导出预览能渲染出页面效果。

### 二期 · L2/L3 PDF 预览（真正的"预览"能力）

- 后端加 `/preview-file` 字节流接口（复用落盘与路径校验）。
- 前端引入本地 pdf.js，实现 `pdf-preview.js`（翻页/缩放/canvas 渲染）。
- 上传 PDF 与导出 PDF 均接入。
- 验收：PDF 预览与原阅读器一致，可翻页缩放；大 PDF 不卡顿、不内存泄漏。

### 三期 · L3 Office 原貌（按需，暂不排期）

- 方案 A：服务端 LibreOffice headless 转 PDF → pdf.js。
- 方案 B：集成 OnlyOffice / Office Online 外部预览服务。
- 触发条件：出现"必须与 Office 显示一致"的明确验收要求。

## 9. 风险与边界

- **图片丢失**：L1/L2 的 Office 预览基于文本抽取，图片/图形/图表不会显示——这是 `SuiteDoc` 的固有边界，需在 UI 上明确提示"结构预览，不含图片"。
- **扫描件 PDF**：无文本层，L3 原貌预览反而能正常显示（因为是渲染原文件），L1 解析才需要 OCR。
- **加密 PDF**：两类预览都会失败，需单独设计密码输入流程（本次不纳入）。
- **pdf.js 体积**：约 1MB 级资源，随静态资源本地部署，首次加载有开销，可接受。
- **样式一致性**：预览区 CSS 应使用项目主题变量（`--os-*`），避免与浅色主题冲突。

## 10. 待评审决策点

1. 是否新增独立"预览"tab，还是仅增强现有解析/导出两个 tab？（建议：先增强现有 tab，独立 tab 作为二期可选）
2. pdf.js 是本地内置还是 CDN 引入？（建议：本地内置，保证离线可用）
3. 三期 LibreOffice 是否需要排期？（建议：暂缓，等明确验收要求）
4. 加密 PDF / 扫描件 OCR 是否纳入本期？（建议：不纳入，单独立项）
