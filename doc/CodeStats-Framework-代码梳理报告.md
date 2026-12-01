# CodeStats Framework 代码梳理报告（多模块版 / omni-parent-framework 分支）

> **分析对象**：`code-stats-framework/` —— Gitee 仓库 `zhouzuoli/code-stats` 的 `omni-parent-framework` 分支，HEAD `01f142e`，工作区干净
> **分析时间**：2026-12-01
> **说明**：这是一份基于真实源码与 Git 历史的代码梳理报告，路径均相对于项目根目录 `code-stats-framework/`。配套报告见 `code-stats/doc/CodeStats-代码梳理报告.md`。

---

## 一、一句话定位

本项目是单体 CodeStats 按领域拆分为 **omni-parent 多模块 Maven 结构**的实验分支：目标是把 843 个源文件拆成 4 个聚合 POM + 21 个叶子 jar 模块，严格遵循 `common → framework → business → bootstrap` 单向依赖。当前实际落地为 5 个扁平 jar 模块、342 个源文件，是一次**只完成约 1/4 的、以"物理搬目录"为主的未完成拆分**。

---

## 二、规模速览与对比

| 指标 | 单体 master | 本分支 framework | 比例 |
|---|---:|---:|---:|
| Java 文件数 | 843 | **342** | 40.6% |
| Java 行数 | ~82,383 | **20,245** | 24.6% |
| POM 数 | 1 | 6（1 根 + 5 子） | — |
| 前端文件 | 58 HTML + 255 JS | 55 文件（face 13 + vue 42） | — |
| Git 跟踪文件 | — | 417 | — |

**模块文件分布**：omni-common 34 / omni-framework 175 / omni-framework-extend 125 / omni-business 7 / omni-bootstrap 1。

**分支差异**（`git diff master...omni-parent-framework`，开启重命名检测）：587 files changed, +22,248 / -32,151；不检测重命名时 760 files, +29,211 / -39,114。（注：坊间流传的"删除 24.9 万行"在常规 diff 口径下无法复现，应以本实测为准。）

---

## 三、Maven 聚合结构

根 POM：`com.omni:omni-parent:1.0.0-SNAPSHOT`（packaging=pom），Java 17。

```
omni-parent (pom)
├── omni-common            (jar) 基础工具层，无自研依赖
├── omni-framework         (jar) 自研框架层，依赖 common
├── omni-framework-extend  (jar, 设计文档外新增) 依赖 common + framework
├── omni-business          (jar) 业务层，依赖 framework + extend + common
└── omni-bootstrap         (jar) 启动 + 前端，依赖全部；assembly 打 fat jar
```

**依赖图（单向、无声明层循环）**：

```
bootstrap → business → framework-extend → framework → common
     └────────────────→ (直接依赖各层)
```

### 3.1 POM 层面的问题

- 根 `dependencyManagement` **只登记了 omni-common、omni-framework 两个内部模块**，缺 extend/business/bootstrap；子模块版本全部硬编码 `1.0.0-SNAPSHOT`。
- `omni-framework-extend/pom.xml` 声明 `maven.compiler.source/target=26`，与父 POM 的 17 冲突；parent 未写 `relativePath`。
- 第三方依赖：jackson 2.15.2、snakeyaml 2.0、poi 5.2.3、jsoup 1.16.1、playwright 1.40.0、tess4j 5.7.0、mysql-connector-java 8.0.33、caffeine 3.1.8、jsch 0.2.20（**版本普遍低于单体版**）。
- 编译器插件 3.14.0 用 `source/target` 而非 `release`，注释说明是为访问 `com.sun.management`/`sun.misc` 内部 API。

---

## 四、各模块包结构与职责

### 4.1 omni-common（34 文件 / 2,451 行）

`com/omni/common/` 下 4 个子包：

| 子包 | 核心类 |
|---|---|
| `util/`（19） | `JsonUtil`、`FileUtils`、`SecurityUtil`、`ReflectionUtil`、`TypeConverter`、`ThreadPoolUtils`、`JarClassScanner`、`AppResourceExtractor` 等 |
| `cache/`（6） | `Cache`、`CacheConfig`、`CacheFactory`、`CacheManager`、`LocalCache`（**CaffeineCache 缺失**） |
| `datasource/`（7） | `DataSourceConfig`、`DriverJar`、`DataSourceType` 及 Mysql/Oracle/Postgres 实现 |
| `expression/`（2） | `ExpressionTextUtils`、`ExpressionValueUtils` |

### 4.2 omni-framework（175 文件 / 8,771 行）

保留自研框架核心：

| 子包 | 文件数 | 核心类 |
|---|---:|---|
| `spring` | 80 | `SpringApplication`、`AnnotationConfigApplicationContext`、`DispatcherServlet`、`RequestMappingHandlerMapping`、14 个 ArgumentResolver、`ProxyFactory`、21 个注解、`ConfigLoader` |
| `tomcat` | 46 | `Catalina`、`Connector`、`StandardServer/Service/Engine/Host/Context/Wrapper`、`Pipeline/Valve`、`Lifecycle`、`ApplicationFilterChain`、`WebappClassLoader` |
| `jdbc` | 20 | `JdbcTemplate`、`DynamicSqlExecutor`、`DataSourceUtils`、5 种方言、`DatabaseMetadataService` |
| `log` | 14 | `LoggerFactory`、`Logger`、`Console/File/RollingFile/AsyncAppender`、`PatternLayout` |
| `mybatis` | 10 | `BaseMapper`、`MapperProxy`、`SqlParser`、SQL 注解 |
| `pool` / `util` / `web` | 2 / 2 / 1 | `SimpleDataSource`、`PooledConnection`、`ParamUtils`、`TraceContextHolder` |

### 4.3 omni-framework-extend（125 文件 / 8,174 行）—— 设计文档外的新模块

把偏应用/工具层的框架能力从 core 隔离出来，包名加 `ext`：

| 子包 | 文件数 | 核心类 |
|---|---:|---|
| `ext/codestats` | 68 | `CodestatsEngine`、8 个 Pipeline Stage、Java 依赖提取/调用树/PlantUML、过滤器、输出格式化、**Swing GUI（CodeStatsGUI 等）** |
| `ext/expression` | 43 | `ExpressionEngine`、`StandardEvaluator`、11 种 AST 节点、`BuiltinFunctions`、`Lexer` |
| `ext/scriptexec` | 10 | `ScriptEngine` 及 C/Cpp/Java/Python/Rest 执行器 |
| `ext/swag` | 4 | `SwagHandler`、`@ApiModule/@ApiOperation`（**无调用方，死代码**） |

> 这是唯一违反设计文档"包名不改"原则的地方：`com.omni.framework.codestats` → `com.omni.framework.ext.codestats`（expression/scriptexec/swag 同理）。

### 4.4 omni-business（7 文件 / 840 行）—— 仅有 face 模块

`com/omni/business/face/` 是全项目唯一的业务包，也是唯一控制器所在：

- `FaceCodeController`：`@RequestMapping("/face/api/code")`，7 个端点（config / modules / browse / analyze / import:parse / import:execute / download）。
- `FaceCodeService`：`scanModules()`（默认勾选 `omni-` 前缀目录）、`browseDirectory()`（含根目录越界校验）、`analyze()`（调用 extend 的 Collect/Analyze/Merge/Sorter）、`parseMergeText()`/`executeImport()`（合并文本导入）。
- `MergeOutputRegistry`：UUID token → 文件路径映射，TTL 2 小时，惰性清理。
- `model/`：`DirectoryNode`、`FaceCodeRequest/Response`、`ImportModels`（含 6 个静态内部类）。

**单体版的 35 个业务子包（agent、autotest、auth、directory、table、three3d、workbench……）在此全部消失。**

### 4.5 omni-bootstrap

- 唯一 Java 文件：`Bootstrap.java`（9 行），仅 `SpringApplication.run(Bootstrap.class, args)`。
- 配置：`application.properties`、`config.yaml`、`log-config.xml`。
- 前端：`omni-bootstrap/webapps/`（face 13 文件 + vue 42 文件），但**位于模块根目录，不在 src/main/resources，也未在 pom 中声明为资源**，fat jar 不含 webapps。

---

## 五、启动链路与配置

```
Bootstrap.main() → SpringApplication.run(Bootstrap.class)
   ├─ 扫描根包 com.omni → AnnotationConfigApplicationContext.refresh()
   ├─ new Catalina().load().start()
   │     └─ server.port=28081, context.path=/omni, docBase=webapps/demo
   ├─ executeApplicationRunners()
   └─ shutdown hook + 15s 看门狗 + latch.await()
```

- **端口 28081**（README 仍写 28080，未同步）。
- `ConfigLoader`：classpath 默认值 + `user.dir/resources/others/system-params.json` 覆盖（可运行时写回）；仓库存在两份 system-params.json（13 项 / 49 项，后者含大量已删功能残留键）。
- **`server.filters` 反射注册与 `AuthFilter` 在本分支被整体删除**——认证/鉴权能力缺失，这是与 master 最关键的差异之一。
- `scan.packages` 配置项存在但启动代码实际用 `primarySource.getPackage()`，未读取该配置。
- 静态资源通过 `DispatcherServlet` 的 `webapps.roots` 多候选探测（user.dir/webapps、user.dir/omni-bootstrap/webapps、jar 目录），带 5 秒缓存。

---

## 六、拆分进度评估（对照 `doc/项目设计方案.md`）

设计文档目标：21 个叶子模块，11 个阶段迁移，纪律为"包名不改、单向依赖、每阶段冒烟"。

| 目标模块 | 状态 | 说明 |
|---|---|---|
| omni-common-log / core / config / excel | ❌ 未独立 | 日志仍在 framework；excel 完全缺失；ConfigLoader 未改名 |
| omni-common-cache | ⚠️ 部分 | 代码在 common/cache，未独立 jar，CaffeineCache 缺失 |
| omni-framework-jdbc / mybatis / web | ❌ 未独立 | 仍是同一个 omni-framework jar 内的包 |
| omni-framework-expression / codestats / scriptexec | ⚠️ 部分 | 已移到 `ext/` 下并改包名，但未独立 jar |
| omni-framework-spider / jstats / v4j | ❌ 缺失 | 代码已删除 |
| omni-business-common / ai / data / devtool / analysis / file / system | ❌ 缺失 | 全部业务领域删除，仅存 face |
| omni-bootstrap | ⚠️ 部分 | 类与配置齐全，但 webapps 打包方式不达标 |

**结论：21 个叶子模块中 0 个按要求落地为独立 jar。** 实际只建立 5 个扁平 jar，`omni-framework-extend` 是设计之外的过渡容器。

### 6.1 原 framework 20 个子包的去向

- **留在 omni-framework（8）**：jdbc、log、mybatis、pool、spring、tomcat、util、web
- **迁入 framework-extend（4）**：codestats、expression、scriptexec、swag
- **彻底删除（8）**：converter、crawler、crypto、datacube、jstats、resource、spider、unzip

### 6.2 已解决的设计文档重构点

- ✅ `SpringApplication → ScreenshotAssistantBootstrap` 反向依赖已消除，改用 `ApplicationRunner` 扩展点。
- ✅ `SimpleApplicationContext`、`DatabaseClientController2`、`com/omni/run/**` 等遗留类已删除。

---

## 七、架构亮点

1. **四层单向依赖清晰**：bootstrap → business → framework-extend → framework → common，声明层面无循环依赖。
2. **core / extend 分层意图明确**：core 保留"容器/IoC/MVC/ORM/日志/连接池"基础设施，extend 承载"代码分析/表达式/脚本执行/文档"扩展能力，为后续拆 jar 预留物理边界。
3. **完整复刻框架核心**：IoC（PackageScanner 通配扫描 + 字段注入 + Mapper 动态代理）、MVC（14 个参数解析器 + 4 个返回值处理器）、Tomcat 容器层级 + Pipeline-Valve + Lifecycle、优雅停机（15s 看门狗）。
4. **ApplicationRunner 扩展点**：替代了硬编码的启动期反向调用。

---

## 八、未完成项与技术债（按优先级）

1. **拆分只到"物理搬目录"层**：叶子模块 0 个独立 jar；dependencyManagement 不完整、版本硬编码。
2. **Java 版本冲突**：extend 模块写 26，父 POM 写 17。
3. **静态资源打包缺陷**：webapps 不在 jar 内，换工作目录即 404。
4. **零测试**：全项目无 `src/test/java`。
5. **双 ConfigLoader 同名**：`spring/config` 与 `ext/codestats/config` 各一个，文档要求的改名未做。
6. **认证能力缺失**：AuthFilter 与 server.filters 注册被删除。
7. **依赖空转 / 死代码**：CacheFactory 反射加载不存在的 CaffeineCache；playwright/jsoup/tess4j/poi/jsch 无使用方；SwagHandler 无调用方。
8. **安全隐患**：`FaceCodeController` 的 legacy `file` 参数可直接读任意可读文件（无根目录校验）。
9. **文档不同步**：README 端口错误、功能矩阵（AI Agent/数据库浏览器/三种模式）代码中无实现；`config.yaml` 的 `rootDir` 指向其他仓库路径。
10. **构建产物与 IDE 文件入库**：`dependency-reduced-pom.xml`（残留旧坐标 `com.codestats:codestats:1.7.0` 和旧主类）、`target/*.jar`、`*.iml`、空目录 merged_outputs 等。
11. **表述不符**：README 称"三级缓存解决循环依赖"，实际只有一层 `singletonObjects`。
12. **层内混杂**：extend 的 `ext/codestats/gui/` 含 Swing 桌面类（展示层职责放在 framework 层）。

---

## 九、结论与建议

`code-stats-framework` 是一次**方向正确但完成度低的多模块拆分实验**：已建立清晰的四层依赖骨架和 core/extend 边界，保留并整理了框架核心（342 文件/2 万行），新增了 face 代码分析业务与合并导入能力；但相对设计文档的 21 个叶子模块目标，实际 0 个独立成 jar，且大量业务模块（含认证）被删除而非迁移，前端资源未正确打包。

**若要继续推进，建议顺序**：
1. 先修构建一致性（Java 版本、dependencyManagement、relativePath）与 webapps 打包；
2. 按设计文档阶段 1 建立真正的叶子模块骨架（先 `omni-common-log`、`omni-framework-web`）；
3. 把认证能力以 `server.filters` 机制补回业务层（可参照 master 的 `business.assistance.auth`）；
4. 从 master 逐步迁移业务领域模块（ai、data、file、analysis 等），每阶段 mvn install + 启动冒烟；
5. 清理死代码/空转依赖/残留配置，修正 README。

> 本分支与单体版是同一仓库的不同分支，二者可直接用 `git diff master...omni-parent-framework` 对照迁移进度。
