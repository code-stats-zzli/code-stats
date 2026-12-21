import { Component } from '../../vue/core/Component.js';

/**
 * Face 应用根组件（SimpleVue）
 *
 * 36 个业务模块全部位于 views/<模块>/Index.js，使用 SimpleVue + ModulePage + 共享 API 层。
 *
 * ★ 两个关键设计（规避 SimpleVue 编译器缺陷 + 优化加载性能）：
 *   1. 不把子组件写进 template（v-if 分支组件解析有缺陷），手动 new Component().mount(host)。
 *   2. 模块用动态 import() 按需加载——避免一次性并发导入 36 个模块导致的加载阻塞。
 *   切换时先 $destroy 旧实例（触发 beforeDestroy 停轮询），再挂载新实例。
 */
const PATHS = {
    code: '../views/code/AnalysisWorkbench.js',
    db: '../views/db/Index.js',
    files: '../views/files/Index.js',
    agent: '../views/agent/Index.js',
    autotest: '../views/autotest/Index.js',
    webanalysis: '../views/webanalysis/Index.js',
    transfer: '../views/transfer/Index.js',
    three: '../views/three/Index.js',
    monitor: '../views/monitor/Index.js',
    script: '../views/script/Index.js',
    crypto: '../views/crypto/Index.js',
    apiexplorer: '../views/apiexplorer/Index.js',
    converter: '../views/converter/Index.js',
    spider: '../views/spider/Index.js',
    questionbank: '../views/questionbank/Index.js',
    repoarch: '../views/repoarch/Index.js',
    sys: '../views/sys/Index.js',
    systemcheck: '../views/systemcheck/Index.js',
    diskmanager: '../views/diskmanager/Index.js',
    expression: '../views/expression/Index.js',
    officesuite: '../views/officesuite/Index.js',
    webpreview: '../views/webpreview/Index.js',
    projectanalysis: '../views/projectanalysis/Index.js',
    discover: '../views/discover/Index.js',
    datacube: '../views/datacube/Index.js',
    cluster: '../views/cluster/Index.js',
    apipublisher: '../views/apipublisher/Index.js',
    workbench: '../views/workbench/Index.js',
    importfile: '../views/importfile/Index.js',
    builder: '../views/builder/Index.js',
    diagram: '../views/diagram/Index.js',
    docs: '../views/docs/Index.js',
    login: '../views/login/Index.js',
    opensource: '../views/opensource/Index.js',
    preview: '../views/preview/Index.js',
    user: '../views/user/Index.js',
    mucp: '../views/mucp/Index.js',
    zdb: '../views/zdb/Index.js',
    zlang: '../views/zlang/Index.js',
    connector: '../views/connector/Index.js',
};
const EXPORTS = {
    code: 'AnalysisWorkbench',
    db: 'DbModule',
    files: 'FilesModule',
    agent: 'AgentModule',
    autotest: 'AutotestModule',
    webanalysis: 'WebAnalysisModule',
    transfer: 'TransferModule',
    three: 'ThreeModule',
    monitor: 'MonitorModule',
    script: 'ScriptModule',
    crypto: 'CryptoModule',
    apiexplorer: 'ApiExplorerModule',
    converter: 'ConverterModule',
    spider: 'SpiderModule',
    questionbank: 'QuestionBankModule',
    repoarch: 'RepoArchModule',
    sys: 'SysModule',
    systemcheck: 'SystemCheckModule',
    diskmanager: 'DiskManagerModule',
    expression: 'ExpressionModule',
    officesuite: 'OfficeSuiteModule',
    webpreview: 'WebPreviewModule',
    projectanalysis: 'ProjectAnalysisModule',
    discover: 'DiscoverModule',
    datacube: 'DataCubeModule',
    cluster: 'ClusterModule',
    apipublisher: 'ApiPublisherModule',
    workbench: 'WorkbenchModule',
    importfile: 'ImportFileModule',
    builder: 'BuilderModule',
    diagram: 'DiagramModule',
    docs: 'DocsModule',
    login: 'LoginModule',
    opensource: 'OpenSourceModule',
    preview: 'PreviewModule',
    user: 'UserModule',
    mucp: 'MucpModule',
    zdb: 'ZdbModule',
    zlang: 'ZlangModule',
    connector: 'ConnectorModule',
};

export const App = {
    name: 'face-app',
    data() {
        return {
            activeTab: 'code',
            tabs: [
                { id: 'code',          label: '📊 代码分析', icon: '📊' },
                { id: 'db',            label: '🗄️ 数据库', icon: '🗄️' },
                { id: 'files',         label: '📁 文件管理', icon: '📁' },
                { id: 'agent',         label: '🤖 AI Agent', icon: '🤖' },
                { id: 'autotest',      label: '🧪 自动化测试', icon: '🧪' },
                { id: 'webanalysis',   label: '🌐 网页分析', icon: '🌐' },
                { id: 'transfer',      label: '📥 下载管理', icon: '📥' },
                { id: 'three',         label: '🌐 3D 可视化', icon: '🌐' },
                { id: 'monitor',       label: '📈 系统监控', icon: '📈' },
                { id: 'script',        label: '⚡ 脚本引擎', icon: '⚡' },
                { id: 'crypto',        label: '🔐 加解密', icon: '🔐' },
                { id: 'apiexplorer',   label: '🔍 API 探索', icon: '🔍' },
                { id: 'converter',     label: '🔄 格式转换', icon: '🔄' },
                { id: 'spider',        label: '🕷️ 网页爬虫', icon: '🕷️' },
                { id: 'questionbank',  label: '📚 题库管理', icon: '📚' },
                { id: 'repoarch',      label: '🏗️ 仓库架构', icon: '🏗️' },
                { id: 'sys',           label: '⚙️ 系统管理', icon: '⚙️' },
                { id: 'systemcheck',   label: '🩺 系统自检', icon: '🩺' },
                { id: 'diskmanager',   label: '💽 磁盘管理', icon: '💽' },
                { id: 'expression',    label: '🧮 表达式引擎', icon: '🧮' },
                { id: 'officesuite',   label: '📄 办公套件', icon: '📄' },
                { id: 'webpreview',    label: '🌍 网页预览', icon: '🌍' },
                { id: 'projectanalysis', label: '📁 项目分析', icon: '📁' },
                { id: 'discover',      label: '🔎 数据源发现', icon: '🔎' },
                { id: 'datacube',      label: '🧊 数据立方体', icon: '🧊' },
                { id: 'cluster',       label: '🖧 集群管理', icon: '🖧' },
                { id: 'apipublisher',  label: '📢 API 发布', icon: '📢' },
                { id: 'workbench',     label: '🛠️ 工作台', icon: '🛠️' },
                { id: 'importfile',    label: '📥 文件导入', icon: '📥' },
                { id: 'builder',       label: '🧱 应用构建器', icon: '🧱' },
                { id: 'diagram',       label: '🕸️ 架构图', icon: '🕸️' },
                { id: 'docs',          label: '📖 项目文档', icon: '📖' },
                { id: 'login',         label: '🔑 登录管理', icon: '🔑' },
                { id: 'opensource',    label: '📦 开源组件', icon: '📦' },
                { id: 'preview',       label: '👁️ 预览中心', icon: '👁️' },
                { id: 'user',          label: '👤 用户管理', icon: '👤' },
                { id: 'mucp',          label: '🔗 MUCP 接入', icon: '🔗' },
                { id: 'zdb',           label: '🗃️ ZDB 引擎', icon: '🗃️' },
                { id: 'zlang',         label: '🧬 ZLang', icon: '🧬' },
                { id: 'connector',     label: '🔌 连接器', icon: '🔌' },
            ]
        };
    },
    methods: {
        async mountCurrent() {
            const host = document.getElementById('face-host');
            if (!host) return;
            const token = (this._loadToken = (this._loadToken || 0) + 1);
            if (this._currentModule) {
                try { this._currentModule.$destroy(); } catch (e) { /* noop */ }
                this._currentModule = null;
            }
            host.innerHTML = '<div class="face-loading">模块加载中...</div>';
            const id = this.activeTab;
            try {
                const mod = await import(PATHS[id]);
                if (token !== this._loadToken) return;
                const def = mod[EXPORTS[id]];
                if (!def) { host.innerHTML = '<div class="face-error">模块定义缺失：' + id + '</div>'; return; }
                host.innerHTML = '';
                const inst = new Component(def);
                inst.mount(host);
                this._currentModule = inst;
            } catch (e) {
                if (token !== this._loadToken) return;
                host.innerHTML = '<div class="face-error">模块加载失败：' + (e && e.message ? e.message : e) + '</div>';
            }
        },
        switchTab(id) {
            if (id === this.activeTab) return;
            this.activeTab = id;
            this.mountCurrent();
        }
    },
    mounted() { this.mountCurrent(); },
    beforeDestroy() {
        if (this._currentModule) {
            try { this._currentModule.$destroy(); } catch (e) { /* noop */ }
        }
    },
    template: `
        <div class="face-app">
            <header class="face-topbar">
                <div class="face-brand">🔷 CodeStats</div>
                <nav class="face-tabs">
                    <button v-for="t in tabs" :key="t.id"
                            class="face-tab"
                            :class="{ active: activeTab === t.id }"
                            @click="switchTab(t.id)">{{ t.label }}</button>
                </nav>
            </header>
            <main class="face-main" id="face-host"></main>
        </div>
    `,
    style: ''
};
