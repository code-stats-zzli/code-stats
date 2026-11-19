/* ============================================================
 * OmniCode · core/namespace.js
 * 全局命名空间 + 事件常量 + 领域常量。所有模块挂载到 window.OC。
 * ============================================================ */
(function (global) {
    'use strict';

    var OC = global.OC || (global.OC = {});

    // 应用级事件名（发布订阅），避免模块间直接互相调用
    OC.Events = {
        BOOTSTRAP_OK: 'bootstrap:ok',         // 初始数据加载完成
        STATUS: 'status',                     // 顶栏状态 {text, ok}
        TOAST: 'toast',                       // 轻提示 {msg}
        SESSION_CHANGED: 'session:changed',   // 当前会话切换/更新
        SESSION_LIST_CHANGED: 'session:list', // 会话列表变更
        MESSAGE_APPEND: 'message:append',     // 追加一条消息 {role, content, raw}
        MESSAGE_STREAM: 'message:stream',     // 流式占位/更新
        SEND_REQUEST: 'send:request',         // 请求发送一条输入 {text}
        STOP_REQUEST: 'send:stop',            // 中止当前流式生成
        CHAT_DONE: 'chat:done',               // 一次对话完成
        MODEL_CHANGED: 'model:changed',       // 模型/后端/温度变化
        CONTEXT_CHANGED: 'context:changed',   // 上下文（文件/会话）变化
        CHIPS_CHANGED: 'chips:changed',       // 附件 chips 变化
        PROJECT_CHANGED: 'project:changed',   // 项目列表变化
        USAGE_CHANGED: 'usage:changed',       // 用量变化
        MODE_CHANGED: 'mode:changed',         // {mode} chat/ide/connector
        INSPECTOR_TOGGLE: 'inspector:toggle', // 右栏展开/折叠
        CONNECTOR_PICK: 'connector:pick',     // {type, conn} 选中连接
        CONNECTOR_OPEN: 'connector:open',     // {type} 打开配置弹层
        SQL_RESULT: 'sql:result',             // SQL 查询结果
        SSH_OUTPUT: 'ssh:output',             // SSH 终端输出
        BUILD_START: 'build:start',           // {cmd, kind}
        BUILD_LOG: 'build:log',               // {text}
        BUILD_DONE: 'build:done',             // {success}
        FILE_OPENED: 'file:opened',           // {path, content}
        TOKEN_OPEN: 'token:open',             // 打开 Token 弹窗
        WORKSPACE_CHANGED: 'workspace:changed',// {source, path, name} 当前工作区变化
        DIR_PICK: 'dir:pick',                 // {title, source, path} 打开服务器目录选择器
        DIR_PICKED: 'dir:picked',             // {path, source, purpose} 目录选择完成
        AGENT_PLAN_READY: 'agent:plan',       // {plan, question} 计划就绪
        AGENT_STEP: 'agent:step',             // {id, status, output}
        ENV_SCANNED: 'env:scanned'            // 环境扫描完成
    };

    // 领域常量
    OC.Const = {
        PERMISSION_LABEL: {
            default: '权限:默认',
            auto: '权限:自动',
            readonly: '权限:只读'
        },
        MODES: [
            { key: 'chat', label: '对话' },
            { key: 'ide', label: '开发' },
            { key: 'connector', label: '连接器' }
        ],
        WORKFLOW_PROMPT: {
            review: '请梳理当前项目的结构、核心模块与依赖关系，并给出阅读入口。',
            code: '请帮我编写/修改代码。我会把相关文件和需求一并提供，先给出实现方案，再给出完整代码。',
            database: '请帮我完成数据库相关操作：设计表结构或编写 SQL。我会提供已配置的数据源信息。',
            run: '请给出运行当前项目的完整步骤与命令，说明需要的前置条件。',
            build: '请给出编译/构建当前项目的命令，并说明产物位置。',
            deploy: '请给出将当前项目部署到目标环境的方案与步骤（本地或远程服务器）。',
            aideploy: '请指导在本机部署免费的 DeepSeek R1 1.5B 模型（Ollama），并验证服务能力。'
        },
        MAX_ATTACH_CHARS: 6000,
        DATA_VERSION: 1,

        /** 左栏「快捷功能」三入口：项目 / 对话 / 开发 */
        LAUNCH: [
            { key: 'project', label: '项目', ico: '▦', desc: '选择服务器目录并读取项目结构' },
            { key: 'chat', label: '对话', ico: '✦', desc: '带着工作区上下文与 Agent 编排需求' },
            { key: 'dev', label: '开发', ico: '▶', desc: '编辑文件 · Maven 构建 · 启动运行' }
        ],

        /** Agent 可执行工具（右栏展示，同时用于前端校验） */
        AGENT_TOOLS: [
            { key: 'tree', label: '项目目录树', desc: '列出项目文件结构' },
            { key: 'search', label: '代码搜索', desc: '关键字 / 扩展名过滤' },
            { key: 'read', label: '读取文件', desc: '读单个项目文件' },
            { key: 'readmany', label: '多文件读取', desc: '一次读多个文件带行号' },
            { key: 'exec', label: '服务器命令', desc: '本地命令 / 系统信息状态' },
            { key: 'sysinfo', label: '系统信息', desc: 'OS/CPU/内存/磁盘/网络/进程' },
            { key: 'conn', label: '列出连接', desc: '数据库 / SSH 连接清单' },
            { key: 'conntest', label: '测试连接', desc: '测试数据库 / SSH 可用性' },
            { key: 'sql', label: '数据库 SQL', desc: '选择数据源执行查询' },
            { key: 'ssh', label: 'SSH 远程命令', desc: '连接远程服务器后执行' },
            { key: 'api', label: '项目 API 清单', desc: '扫描已有接口能力' },
            { key: 'maven', label: 'Maven 构建', desc: '编译 / 打包 / 安装' },
            { key: 'write', label: '代码落盘', desc: '按目录结构写入文件' }
        ]
    };

    OC.services = OC.services || {};
    OC.controllers = OC.controllers || {};
})(window);
