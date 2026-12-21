/**
 * Face 统一 API 层
 *
 * 所有业务模块通过这里访问后端，避免各模块散落 fetch 路径。
 * 路径对齐 codestats 单体版 Controller 的 @RequestMapping，
 * 后端模块迁移到 framework 后无需改前端（CONTEXT_PATH 由 shared/http.js 自动处理）。
 *
 * 复用：vue/shared/http.js 的 get / post / postForm / downloadFile / apiUrl / Poller
 */
import { get, post, postForm, downloadFile, apiUrl, Poller } from '../../../vue/shared/http.js';

/* ------------------------------------------------------------------ *
 * 通用 CRUD 工厂：大部分模块都是 list/get/save/delete 模式
 * ------------------------------------------------------------------ */
export function crudApi(base) {
    return {
        list: (params) => get(base + '/list', params),
        get: (id) => get(base + '/get', { id }),
        save: (body) => post(base + '/save', body),
        delete: (id) => post(base + '/delete', { id }),
        downloadUrl: (params) => {
            const qs = new URLSearchParams(params || {}).toString();
            return apiUrl(base + '/download' + (qs ? '?' + qs : ''));
        }
    };
}

/* ------------------------------------------------------------------ *
 * 各业务模块 API（路径对齐 codestats 单体）
 * ------------------------------------------------------------------ */

/** 代码分析（framework 已实现 /face/api/code/*） */
export const codeApi = {
    config: () => get('/face/api/code/config'),
    analyze: (body) => post('/face/api/code/analyze', body),
    browse: (path) => get('/face/api/code/browse', { path: path || '' }),
    modules: (rootDir) => get('/face/api/code/modules', { rootDir: rootDir || '' }),
    parseImport: (content) => post('/face/api/code/import/parse', { content }),
    executeImport: (body) => post('/face/api/code/import/execute', body),
    downloadUrl: (token) => apiUrl('/face/api/code/download?token=' + encodeURIComponent(token))
};

/** 数据库浏览器 */
export const dbApi = {
    databases: () => get('/dbclient1/api/databases'),
    tables: (params) => get('/dbclient1/api/tables', params),
    columns: (params) => get('/dbclient1/api/columns', params),
    tableData: (body) => post('/dbclient1/api/tableData', body),
    sqlQuery: (body) => post('/dbclient1/api/sqlQuery', body),
    connections: () => get('/connection/api/samples'),
    testConnection: (body) => post('/connection/api/test', body)
};

/** 文件管理 */
export const filesApi = {
    tree: (path) => get('/files/api/tree', { path: path || '' }),
    list: (path) => get('/files/api/list', { path: path || '' }),
    read: (path) => get('/files/api/read', { path }),
    save: (body) => post('/files/api/save', body),
    mkdir: (body) => post('/files/api/mkdir', body),
    rename: (body) => post('/files/api/rename', body),
    delete: (body) => post('/files/api/delete', body),
    resourcesList: (params) => get('/files/api/resources/list', params),
    resourcesUpload: (formData) => postForm('/files/api/resources/upload', formData),
    downloadZipUrl: (params) => apiUrl('/files/api/downloadZip?' + new URLSearchParams(params || {}).toString())
};

/** AI Agent / 聊天 */
export const agentApi = {
    chat: (body) => post('/agent/api/chat', body),
    chatStreamUrl: () => apiUrl('/agent/api/chat/stream'),
    close: () => post('/agent/api/close', {}),
    ollamaStatus: () => get('/agent/api/ollama/status'),
    ollamaPull: (body) => post('/agent/api/ollama/pull', body),
    ollamaRun: (body) => post('/agent/api/ollama/run', body)
};

/** 自动化测试 */
export const autotestApi = Object.assign(crudApi('/autotest/api/project'), {
    list: () => get('/autotest/api/project/projects'),
    cases: (projectId) => get('/autotest/api/case/cases', { projectId }),
    saveCase: (body) => post('/autotest/api/case/save', body),
    deleteCase: (id) => post('/autotest/api/case/delete', { id }),
    execute: (body) => post('/autotest/api/execute/execute', body),
    executions: (projectId) => get('/autotest/api/execute/executions', { projectId }),
    saveStep: (body) => post('/autotest/api/case/step/save', body),
    deleteStep: (id) => post('/autotest/api/case/step/delete', { id }),
    saveAssertion: (body) => post('/autotest/api/case/assertion/save', body),
    deleteAssertion: (id) => post('/autotest/api/case/assertion/delete', { id })
});

/** 网页分析 */
export const webAnalysisApi = {
    tasks: () => get('/webanalysis/api/tasks'),
    start: (body) => post('/webanalysis/api/start', body),
    status: (taskId) => get('/webanalysis/api/status', { taskId }),
    result: (taskId) => get('/webanalysis/api/result', { taskId }),
    stop: (taskId) => post('/webanalysis/api/stop', { taskId }),
    delete: (taskId) => post('/webanalysis/api/delete', { taskId }),
    connectors: () => get('/webanalysis/api/connectors'),
    probe: (body) => post('/webanalysis/api/connectors', body),
    exportUrl: (taskId, format) => apiUrl('/webanalysis/api/export?taskId=' + encodeURIComponent(taskId) + '&format=' + (format || 'json'))
};

/** 页面分析 */
export const pageAnalysisApi = {
    tasks: () => get('/pageanalysis/api/tasks'),
    start: (body) => post('/pageanalysis/api/start', body),
    status: (taskId) => get('/pageanalysis/api/status', { taskId }),
    result: (taskId) => get('/pageanalysis/api/result', { taskId }),
    stop: (taskId) => post('/pageanalysis/api/stop', { taskId }),
    catalogSummary: () => get('/pageanalysis/api/catalog/summary'),
    catalogPages: (connectorId) => get('/pageanalysis/api/catalog/pages', { connectorId }),
    catalogTree: (connectorId) => get('/pageanalysis/api/catalog/tree', { connectorId }),
    catalogPage: (params) => get('/pageanalysis/api/catalog/page', params)
};

/** 仓库架构分析 */
export const repoArchApi = {
    list: () => get('/repoarch/api/config'),
    analyze: (body) => post('/repoarch/api/analyze', body),
    config: () => get('/repoarch/api/config'),
    exportUrl: (format) => apiUrl('/repoarch/api/export?format=' + (format || 'json')),
    downloadUrl: (token) => apiUrl('/repoarch/api/download?token=' + encodeURIComponent(token))
};

/** 系统监控 */
export const monitorApi = {
    summary: () => get('/systemmonitor/api/summary'),
    all: () => get('/systemmonitor/api/all'),
    category: (name) => get('/systemmonitor/api/category', { name }),
    components: () => get('/systemmonitor/api/components')
};

/** 3D 可视化 */
export const threeApi = {
    list: () => get('/3d/api/modules'),
    graph: () => get('/3d/api/graph'),
    modules: () => get('/3d/api/modules'),
    classes: () => get('/3d/api/classes'),
    callChain: (params) => get('/3d/api/call-chain', params),
    scenes: () => get('/3d/api/scenes'),
    scene: (id) => get('/3d/api/scene/get', { id }),
    saveScene: (body) => post('/3d/api/scene/save', body),
    engineConfig: () => get('/3d/api/engine/config'),
    saveEngineConfig: (body) => post('/3d/api/engine/config/save', body)
};

/** 题库 */
export const questionApi = {
    list: (params) => get('/questionbank/api/search', params),
    merge: (body) => post('/questionbank/api/merge', body),
    ocr: (formData) => postForm('/questionbank/api/ocr', formData),
    preview: (params) => get('/questionbank/api/preview', params),
    exportUrl: (params) => apiUrl('/questionbank/api/exportExcel?' + new URLSearchParams(params || {}).toString())
};

/** 下载管理 / 传输 */
export const transferApi = {
    configs: () => get('/transfer/api/configs'),
    saveConfig: (body) => post('/transfer/api/config/save', body),
    parse: (body) => post('/transfer/api/parse', body),
    tasks: () => get('/transfer/api/tasks'),
    submitTask: (body) => post('/transfer/api/tasks/submit', body),
    executions: () => get('/transfer/api/executions'),
    connectors: () => get('/transfer/api/connectors'),
    probe: (body) => post('/transfer/api/connectors/probe', body),
    files: (params) => get('/transfer/api/files', params),
    downloadUrl: (params) => apiUrl('/transfer/api/download?' + new URLSearchParams(params || {}).toString())
};

/** 脚本引擎 */
export const scriptApi = {
    execute: (body) => post('/script/api/execute', body),
    upload: (formData) => postForm('/script/api/upload', formData)
};

/** 加解密工具 */
export const cryptoApi = {
    algorithms: () => get('/crypto/api/algorithms'),
    hash: (body) => post('/crypto/api/hash', body),
    hmac: (body) => post('/crypto/api/hmac', body),
    encode: (body) => post('/crypto/api/encode', body),
    symmetric: (body) => post('/crypto/api/symmetric/encrypt', body),
    asymmetric: (body) => post('/crypto/api/asymmetric/operation', body),
    keys: () => get('/crypto/api/keys'),
    generateKey: (body) => post('/crypto/api/keys/generate', body)
};

/** API 探索器 */
export const apiExplorerApi = {
    list: () => get('/apiexplorer/api/modules'),
    modules: () => get('/apiexplorer/api/modules'),
    detail: (module) => get('/apiexplorer/api/modules', { module })
};

/** 爬虫 */
export const spiderApi = {
    list: (params) => get('/spider/api/articles', params),
    articles: (params) => get('/spider/api/articles', params),
    start: (body) => post('/spider/api/start', body),
    status: (taskId) => get('/spider/api/status', { taskId }),
    downloadUrl: (params) => apiUrl('/spider/api/download?' + new URLSearchParams(params || {}).toString())
};

/** 格式转换 */
export const converterApi = {
    list: () => get('/converter/api/supported'),
    convert: (body) => post('/converter/api/text', body),
    downloadUrl: (token) => apiUrl('/converter/api/download?token=' + encodeURIComponent(token))
};

/** 系统管理（SSH/日志/参数） */
export const sysApi = {
    list: () => get('/sys/api/ssh/connections'),
    logs: (params) => get('/sys/api/log/files', params),
    params: () => get('/sys/api/params/list'),
    saveParam: (body) => post('/sys/api/params/update', body),
    sshConnections: () => get('/sys/api/ssh/connections'),
    exec: (body) => post('/sys/api/ssh/exec', body),
    portScan: (body) => post('/sys/api/ssh/port-scan', body)
};

/* ------------------------------------------------------------------ *
 * 补充模块 API（阶段 5/6 新增，路径对齐已迁移的 Controller）
 * ------------------------------------------------------------------ */

/** 系统自检 */
export const systemCheckApi = {
    list: (params) => get('/systemcheck/api/config', params),
    run: (body) => post('/systemcheck/api/run', body),
    status: () => get('/systemcheck/api/status'),
    detail: (params) => get('/systemcheck/api/config', params)
};

/** 磁盘管理 */
export const diskApi = {
    list: () => get('/diskmanager/api/volumes'),
    roots: () => get('/diskmanager/api/volumes'),
    files: (params) => get('/diskmanager/api/scan', params),
    usage: (params) => get('/diskmanager/api/volumes', params),
    operate: (body) => post('/diskmanager/api/delete', body)
};

/** 表达式引擎 */
export const expressionApi = {
    list: () => get('/expression/api/functions'),
    functions: () => get('/expression/api/functions'),
    evaluate: (body) => post('/expression/api/evaluate', body),
    validate: (body) => post('/expression/api/evaluate', body)
};

/** 办公套件 */
export const officeApi = {
    list: () => get('/officesuite/api/disk-tree'),
    files: () => get('/officesuite/api/disk-tree'),
    convert: (body) => post('/officesuite/api/convert', body),
    preview: (params) => get('/officesuite/api/preview', params),
    parse: (body) => post('/officesuite/api/parse', body),
    export: (body) => post('/officesuite/api/export', body),
    capabilities: () => get('/officesuite/api/capabilities')
};

/** 网页预览 */
export const webPreviewApi = {
    list: () => get('/webpreview/api/profiles'),
    history: () => get('/webpreview/api/profiles'),
    open: (body) => post('/webpreview/api/gw', body),
    snapshot: (params) => get('/webpreview/api/gw', params)
};

/** 项目分析 */
export const projectAnalysisApi = {
    list: () => get('/project/api/tree'),
    analyze: (body) => post('/project/api/maven/scan', body),
    result: (params) => get('/project/api/task/log', params),
    config: () => get('/project/api/config/load')
};

/** 数据源发现 */
export const discoverApi = {
    list: () => get('/discover/api/connectors'),
    scan: (body) => post('/discover/api/scan', body),
    status: () => get('/discover/api/status')
};

/** 导入文件 */
export const importApi = {
    // 后端 importfile 仅提供 formats/parse/import，无任务列表接口；parse 需要 POST body，
    // 用 GET 调用会 500。列表语义用本地空数组兜底，保持 CRUD 外壳可用且不产生后端错误。
    list: () => Promise.resolve([]),
    tasks: () => Promise.resolve([]),
    formats: () => get('/import/api/formats'),
    upload: (formData) => postForm('/import/api/parse', formData),
    start: (body) => post('/import/api/import', body)
};

/** 压缩/解压 */
export const compressApi = {
    list: () => get('/compress/api/supported'),
    compress: (body) => post('/compress/api/upload', body),
    extract: (body) => post('/unzip/api/upload', body),
    formats: () => get('/compress/api/supported')
};

/** 数据立方体 */
export const cubeApi = {
    list: () => get('/cube/api/list'),
    schemas: () => get('/cube/api/list'),
    query: (body) => post('/cube/api/query', body),
    schema: (params) => get('/cube/api/get', params)
};

/** 集群管理 */
export const clusterApi = {
    list: () => get('/cluster/api/nodes'),
    nodes: () => get('/cluster/api/nodes'),
    status: () => get('/cluster/api/nodes'),
    add: (body) => post('/cluster/api/node/register', body)
};

/** API 发布 */
export const apiPublisherApi = {
    list: () => get('/api/publish/api/list'),
    publish: (body) => post('/api/publish/api/save', body),
    gateway: () => get('/api/gateway/execute')
};

/** 工作台 */
export const workbenchApi = {
    list: () => get('/workbench/api/project/list'),
    projects: () => get('/workbench/api/project/list'),
    sessions: () => get('/workbench/api/session/list'),
    config: () => get('/workbench/api/bootstrap'),
    saveConfig: (body) => post('/workbench/api/config/save', body),
    chat: (body) => post('/workbench/api/chat', body),
    exec: (body) => post('/workbench/api/exec', body),
    usage: () => get('/workbench/api/usage')
};

/** MUCP 统一接入协议 */
export const mucpApi = {
    catalog: () => get('/mucp/api/catalog'),
    connectors: () => get('/mucp/api/connectors'),
    probe: (body) => post('/mucp/api/probe', body),
    probeBatch: (body) => post('/mucp/api/probe/batch', body),
    connect: (body) => post('/mucp/api/connect', body),
    invoke: (body) => post('/mucp/api/invoke', body),
    sessions: () => get('/mucp/api/sessions'),
    close: (body) => post('/mucp/api/close', body),
    types: () => get('/mucp/connector/api/types'),
    detect: (body) => post('/mucp/connector/api/detect', body),
    descriptor: (body) => post('/mucp/connector/api/zprobe/descriptor', body),
    saved: () => get('/mucp/connector/api/saved'),
    saveConnector: (body) => post('/mucp/connector/api/save', body),
    testConnector: (body) => post('/mucp/connector/api/test', body)
};

/** ZDB 嵌入式数据引擎 */
export const zdbApi = {
    overview: () => get('/zdb/api/overview'),
    tables: () => get('/zdb/api/tables'),
    rows: (params) => get('/zdb/api/rows', params),
    config: () => get('/zdb/api/config'),
    sql: (body) => post('/zdb/api/sql', body),
    save: (body) => post('/zdb/api/save', body),
    delete: (body) => post('/zdb/api/delete', body),
    persist: () => post('/zdb/api/persist', {})
};

/** ZLang 自研语言引擎 */
export const zlangApi = {
    health: () => get('/zlang/api/health'),
    session: () => post('/zlang/api/session', {}),
    sourceRun: (body) => post('/zlang/api/source/run', body),
    directories: () => get('/zlang/api/directories'),
    sourceTree: (params) => get('/zlang/api/source/tree', params),
    workspaceTree: (params) => get('/zlang/api/workspace/tree', params),
    runTargets: (params) => get('/zlang/api/workspace/run-targets', params),
    workspaceRun: (body) => post('/zlang/api/workspace/run', body),
    invoke: (body) => post('/zlang/api/invoke', body),
    sql: (body) => post('/zlang/api/sql', body),
    examples: (body) => post('/zlang/api/examples', body),
    demo: (body) => post('/zlang/api/demo', body),
    liveStart: (body) => post('/zlang/api/live/start', body),
    liveStop: () => post('/zlang/api/live/stop', {}),
    status: () => get('/zlang/api/status'),
    graph: () => get('/zlang/api/graph')
};

/** 连接器管理 */
export const connectorApi = {
    types: () => get('/mucp/connector/api/types'),
    saved: () => get('/mucp/connector/api/saved'),
    save: (body) => post('/mucp/connector/api/save', body),
    test: (body) => post('/mucp/connector/api/test', body),
    connect: (body) => post('/mucp/connector/api/connect', body),
    close: (body) => post('/mucp/connector/api/close', body),
    invoke: (body) => post('/mucp/connector/api/invoke', body)
};

/**
 * 统一解包后端 {success, data} 响应。
 * 后端 ok() 返回 {success:true, data:...}，error() 返回 {success:false, error:...}。
 * @param {Promise} p API 调用返回的 Promise
 * @returns {Promise<any>} 解包后的 data（失败则 throw Error）
 */
export async function unwrap(p) {
    const json = await p;
    if (json == null) return null;
    if (typeof json === 'object' && 'success' in json) {
        if (!json.success) throw new Error(json.error || '请求失败');
        // 标准 ok() 包装：{success:true, data:...} → 返回 data
        if ('data' in json) return json.data;
        // 非标准包装：{success:true, users:[...]} / {success:true, sessions:[...]} 等
        // 去掉 success 标志后返回整个对象，让调用方 pickList / 解构能拿到字段。
        const rest = Object.assign({}, json);
        delete rest.success;
        if ('error' in rest && rest.error == null) delete rest.error;
        return rest;
    }
    return json; // 兼容直接返回裸数据的端点
}

/** 认证 / 用户管理（/auth/api） */
export const authApi = {
    current: () => get('/auth/api/current'),
    login: (body) => post('/auth/api/login', body),
    logout: () => post('/auth/api/logout', {}),
    users: () => get('/auth/api/users'),
    roles: () => get('/auth/api/roles'),
    config: () => get('/auth/api/config'),
    saveConfig: (body) => post('/auth/api/config/save', body),
    saveUser: (body) => post('/auth/api/user/save', body),
    deleteUser: (body) => post('/auth/api/user/delete', body),
    resetPassword: (body) => post('/auth/api/user/reset-password', body)
};

/** 集群管理（/cluster/api） */
export const clusterApiFull = {
    nodes: () => get('/cluster/api/nodes'),
    status: () => get('/cluster/api/status'),
    list: () => get('/cluster/api/list')
};

/** 数据立方体（/cube/api） */
export const cubeApiFull = {
    datasources: () => get('/cube/api/datasources'),
    query: (body) => post('/cube/api/query', body),
    preview: (body) => post('/cube/api/preview', body)
};

/** 开源组件 DeepSeek 聊天（/deepseek/api） */
export const deepseekApi = {
    chat: (body) => post('/deepseek/api/chat', body),
    close: (body) => post('/deepseek/api/close', body)
};

/** 项目文档导航（/api/project） */
export const projectDocApi = {
    nav: () => get('/api/project/nav'),
    // 后端实际接口是 /api/project/detail?moduleId=xxx，返回 HTML 片段
    content: (params) => get('/api/project/detail', { moduleId: params && (params.moduleId || params.path || params.id) })
};

export { get, post, postForm, downloadFile, apiUrl, Poller };
