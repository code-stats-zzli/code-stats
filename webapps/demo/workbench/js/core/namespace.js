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
        TOKEN_OPEN: 'token:open'              // 打开 Token 弹窗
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
        DATA_VERSION: 1
    };

    OC.services = OC.services || {};
    OC.controllers = OC.controllers || {};
})(window);
