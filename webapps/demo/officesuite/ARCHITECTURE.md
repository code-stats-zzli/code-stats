# Office / PDF 处理套件 · 架构设计

## 核心思路：一套中间模型打通所有格式

传统做法需要为每对格式实现一个转换（doc→pdf、doc→html、xlsx→pdf …… N² 个转换器）。
本套件引入统一中间模型 `SuiteDoc`，把流程拆成两步：

```
任意源格式 --parse--> SuiteDoc --export--> 任意目标格式
```

- **解析（parse）**：把 docx/xlsx/pptx/pdf 归一成 `SuiteDoc`（标题 + 内容块列表）
- **导出（export）**：把 `SuiteDoc`（或前端直接传入的元素数组）生成为 docx/xlsx/pptx/pdf/html/md/txt
- **转换（convert）**：先 parse 再 export，任意支持格式互转，无需两两配对

新增格式只需加一个 Parser + 一个 Exporter，并在注册表登记，其余代码不动。

## 后端目录（com.omni.business.assistance.officesuite）

```
model/     SuiteFormat / SuiteBlock / SuiteDoc / ExportRequest   —— 数据契约
parse/     DocParser 接口 + ParserRegistry + 四个格式解析器        —— Extract
export/    DocExporter 接口 + ExporterRegistry + BlockSupport
           + Docx/Xlsx/Pptx/Pdf/Html/Markdown/Text 七个导出器      —— Generate
convert/   DocumentConverter —— parse → SuiteDoc → export 编排
service/   OfficeSuiteService —— 门面：能力清单 / 解析 / 导出 / 转换 / 落盘
controller/OfficeSuiteController —— HTTP 入口
```

职责边界：解析器只负责「字节 → SuiteDoc」，导出器只负责「SuiteDoc → 字节」，
转换器只做编排，服务层负责落盘与能力发现，控制器只处理传输协议。

## API

| 路径 | 方法 | 说明 |
|---|---|---|
| `/officesuite/api/capabilities` | GET | 支持格式及 parse/export 能力标记 |
| `/officesuite/api/parse` | POST(file) | 上传文件 → 返回 SuiteDoc 结构 |
| `/officesuite/api/export` | POST(json) | 元素数组 + 目标格式 → 生成并下载 |
| `/officesuite/api/convert` | POST(file) | 上传文件 → 解析 → 导出目标格式 |

产物复用框架 `TempFileManager` 落盘，`/converter/api/download?name=` 下载，路径穿越严格校验。

## 技术选型

- Word / Excel / PPT：Apache POI 5.2.5（XWPF / XSSF / XSLF），已在项目中
- PDF：PDFBox 3.0.1（本次新增 pom 依赖），文本抽取用 `PDFTextStripper`
- PDF 中文：加载系统 TTF（优先 simhei.ttf），嵌入字体，自动分页；TTC 集合字体不被 PDFBox 支持，跳过
- 依赖版本需与 POI 5.2.5 匹配：commons-compress ≥ 1.25、commons-io ≥ 2.16

## 前端目录（webapps/demo/officesuite）

```
css/officesuite.css
js/core/          namespace(命名空间+事件总线) / store(单一状态) / http(请求+工具)
js/modules/export/  {service,controller} —— 元素编辑器 + 生成下载
js/modules/parse/   {service,controller} —— 上传 + 结构化预览
js/modules/convert/ {service,controller} —— 上传 + 两步流程 + 下载
js/app.js          唯一编排入口：能力发现 → 填充下拉 → tab 切换
```

首页通过 `data-tab="officesuite"` → `panel-officesuite` iframe 接入，切换逻辑通用自动生效。

## 已知边界

- PDF 解析基于文本抽取，扫描件（图片 PDF）无法提取文字，需 OCR
- PPT 解析只取文本框内容，不解析图形内的文字与图表数据
- 复杂 Word 排版（分栏、样式继承、浮动对象）会简化为纯文本/表格
- PDF 字体依赖运行机器上存在中文字体；无字体时导出会明确报错
