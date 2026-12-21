import { Component } from '../../vue/core/Component.js';

/**
 * Face 应用根组件（SimpleVue）
 *
 * 严格对齐 omni-dev / demo 的真实外壳：
 *   - 顶部品牌区 + 26 个模块 tab（数据 / 分析 / 工具 / 系统分组）+ 右侧状态栏
 *   - 每个 tab 对应一个 SimpleVue 标准组件（views/<模块>/Index.js），
 *     用动态 import() 按需加载并挂载到 #face-host，全部功能走真实 API。
 *
 * 关键设计：
 *   1. 子组件用 new Component(def).mount(host) 手动挂载（不用 template 里写 v-if 分支组件）。
 *   2. 动态 import() 按需加载，避免一次性并发导入 26 个模块阻塞。
 *   3. 切换时 $destroy 旧实例（停轮询/清定时器），再挂载新实例。
 */

/** 与 demo/index.html 完全一致的分组 + tab 映射 */
const GROUPS = [
    { label: '', tabs: [
        { id: 'intro', label: '项目介绍', icon: 'rocket-brand.svg' }
    ]},
    { label: '数据', tabs: [
        { id: 'diskmanager', label: '磁盘', icon: 'disk-brand.svg' },
        { id: 'transfer', label: '下载', icon: 'arrow-down-brand.svg' },
        { id: 'database', label: '数据库', icon: 'database-brand.svg' },
        { id: 'zlang', label: 'ZLang', icon: 'settings-brand.svg' },
        { id: 'zdb', label: 'ZDB', icon: 'database-brand.svg' },
        { id: 'connector', label: '连接器', icon: 'plug-brand.svg' },
        { id: 'mucp', label: 'MUCP', icon: 'plug-brand.svg' },
        { id: 'files', label: '资源', icon: 'palette-brand.svg' },
        { id: 'preview', label: '预览', icon: 'play-brand.svg' }
    ]},
    { label: '分析', tabs: [
        { id: 'webanalysis', label: '网页', icon: 'web-brand.svg' },
        { id: 'codestats', label: '代码', icon: 'chart-brand.svg' },
        { id: 'repoarch', label: '架构', icon: 'building-brand.svg' },
        { id: 'autotest', label: '测试', icon: 'beaker-brand.svg' },
        { id: '3d', label: '3D', icon: 'globe-brand.svg' }
    ]},
    { label: '工具', tabs: [
        { id: 'agent', label: 'OmniCode', icon: 'robot-brand.svg' },
        { id: 'apiexplorer', label: 'API', icon: 'plug-brand.svg' },
        { id: 'scriptengine', label: '脚本', icon: 'settings-brand.svg' },
        { id: 'expression', label: '表达式', icon: 'calculator-brand.svg' },
        { id: 'builder', label: '搭建', icon: 'layers-brand.svg' },
        { id: 'diagram', label: '画图', icon: 'palette-brand.svg' },
        { id: 'converter', label: '转换', icon: 'refresh-brand.svg' },
        { id: 'officesuite', label: 'Office', icon: 'file-brand.svg' },
        { id: 'crypto', label: '加解密', icon: 'lock-brand.svg' }
    ]},
    { label: '系统', tabs: [
        { id: 'sys', label: '系统', icon: 'monitor-brand.svg' },
        { id: 'user', label: '用户', icon: 'users-ink.svg' }
    ]}
];

const ALL_TABS = GROUPS.reduce((a, g) => a.concat(g.tabs), []);

/** tab id → SimpleVue 组件模块（按需 import） */
const MODULES = {
    intro:        { path: '../views/docs/Index.js',           exp: 'DocsModule' },
    diskmanager:  { path: '../views/diskmanager/Index.js',    exp: 'DiskManagerModule' },
    transfer:     { path: '../views/transfer/Index.js',       exp: 'TransferModule' },
    database:     { path: '../views/db/Index.js',             exp: 'DbModule' },
    zlang:        { path: '../views/zlang/Index.js',          exp: 'ZlangModule' },
    zdb:          { path: '../views/zdb/Index.js',            exp: 'ZdbModule' },
    connector:    { path: '../views/connector/Index.js',      exp: 'ConnectorModule' },
    mucp:         { path: '../views/mucp/Index.js',           exp: 'MucpModule' },
    files:        { path: '../views/files/Index.js',          exp: 'FilesModule' },
    preview:      { path: '../views/preview/Index.js',        exp: 'PreviewModule' },
    webanalysis:  { path: '../views/webanalysis/Index.js',    exp: 'WebAnalysisModule' },
    codestats:    { path: '../views/code/AnalysisWorkbench.js', exp: 'AnalysisWorkbench' },
    repoarch:     { path: '../views/repoarch/Index.js',       exp: 'RepoArchModule' },
    autotest:     { path: '../views/autotest/Index.js',       exp: 'AutotestModule' },
    '3d':         { path: '../views/three/Index.js',          exp: 'ThreeModule' },
    agent:        { path: '../views/workbench/Index.js',      exp: 'WorkbenchModule' },
    apiexplorer:  { path: '../views/apiexplorer/Index.js',    exp: 'ApiExplorerModule' },
    scriptengine: { path: '../views/scriptengine/Index.js',   exp: 'ScriptEngineModule' },
    expression:   { path: '../views/expression/Index.js',     exp: 'ExpressionModule' },
    builder:      { path: '../views/builder/Index.js',        exp: 'BuilderModule' },
    diagram:      { path: '../views/diagram/Index.js',        exp: 'DiagramModule' },
    converter:    { path: '../views/converter/Index.js',      exp: 'ConverterModule' },
    officesuite:  { path: '../views/officesuite/Index.js',    exp: 'OfficeSuiteModule' },
    crypto:       { path: '../views/crypto/Index.js',         exp: 'CryptoModule' },
    sys:          { path: '../views/sys/Index.js',            exp: 'SysModule' },
    user:         { path: '../views/user/Index.js',           exp: 'UserModule' }
};

export const App = {
    name: 'face-app',
    data() {
        return {
            groups: GROUPS,
            activeTab: 'intro',
            statusText: '就绪',
            statusOk: true,
            toasts: []
        };
    },
    computed: {
        allTabs() { return ALL_TABS; }
    },
    methods: {
        isActive(id) { return this.activeTab === id; },
        async mountCurrent() {
            const host = document.getElementById('face-host');
            if (!host) return;
            const token = (this._loadToken = (this._loadToken || 0) + 1);
            if (this._currentModule) {
                try { this._currentModule.$destroy(); } catch (e) { /* noop */ }
                this._currentModule = null;
            }
            host.innerHTML = '<div class="face-loading">模块加载中…</div>';
            const id = this.activeTab;
            const def0 = MODULES[id];
            const tab = ALL_TABS.find(t => t.id === id);
            if (!def0) {
                host.innerHTML = '<div class="face-error">模块未定义：' + id + '</div>';
                return;
            }
            try {
                const mod = await import(def0.path);
                if (token !== this._loadToken) return;
                const def = mod[def0.exp];
                if (!def) {
                    host.innerHTML = '<div class="face-error">模块导出缺失：' + id + ' (' + def0.exp + ')</div>';
                    return;
                }
                host.innerHTML = '';
                const inst = new Component(def);
                inst.mount(host);
                this._currentModule = inst;
                this.statusText = '就绪';
                this.statusOk = true;
            } catch (e) {
                if (token !== this._loadToken) return;
                console.error('[Face] 模块加载失败:', id, e);
                host.innerHTML = '<div class="face-error">模块加载失败：' +
                    (e && e.message ? e.message : e) + '</div>';
                this.statusText = '加载失败';
                this.statusOk = false;
            }
        },
        switchTab(id) {
            if (id === this.activeTab) return;
            this.activeTab = id;
            const t = ALL_TABS.find(x => x.id === id);
            this.statusText = t ? (t.label + ' 加载中…') : '就绪';
            this.statusOk = true;
            try { history.replaceState(null, '', '#' + id); } catch (e) {}
            this.mountCurrent();
        },
        showToast(msg, type) {
            const id = Date.now() + Math.random();
            this.toasts.push({ id, msg, type: type || 'info' });
            const self = this;
            setTimeout(() => {
                const i = self.toasts.findIndex(t => t.id === id);
                if (i >= 0) self.toasts.splice(i, 1);
            }, 3000);
        }
    },
    mounted() {
        const hash = (window.location.hash || '').replace('#', '');
        if (hash && ALL_TABS.some(t => t.id === hash)) this.activeTab = hash;
        const self = this;
        window.Platform = {
            switchTab: (id) => self.switchTab(id),
            showToast: (m, t) => self.showToast(m, t),
            updateStatus: (text, ok) => { self.statusText = text; self.statusOk = ok !== false; },
            getActiveTab: () => self.activeTab
        };
        this.mountCurrent();
    },
    beforeDestroy() {
        if (this._currentModule) {
            try { this._currentModule.$destroy(); } catch (e) { /* noop */ }
        }
    },
    template: `
        <div class="face-app">
            <header class="topbar">
                <div class="topbar-brand">
                    <span class="brand-icon"><img src="embedded/assets/icons/common/brand-logo-white.svg" alt=""></span>
                    <span class="brand-text">CodeStats</span>
                    <span class="brand-sub">开发者工具平台</span>
                </div>
                <nav class="topbar-tabs">
                    <div class="nav-group" v-for="g in groups" :key="g.label">
                        <span class="nav-group-label" v-if="g.label">{{ g.label }}</span>
                        <button class="topbar-tab" :class="{ active: isActive(t.id) }"
                                v-for="t in g.tabs" :key="t.id"
                                @click="switchTab(t.id)" :title="t.label">
                            <img class="ico" :src="'embedded/assets/icons/common/' + t.icon" alt="">{{ t.label }}
                        </button>
                    </div>
                </nav>
                <div class="topbar-status" id="topbarStatus">
                    <span class="status-dot" :class="{ bad: !statusOk }"></span>
                    <span class="status-text">{{ statusText }}</span>
                </div>
            </header>
            <main class="main-content" id="face-host"></main>
            <div class="toast-container" id="toastContainer">
                <div class="toast" :class="'toast-' + t.type" v-for="t in toasts" :key="t.id">{{ t.msg }}</div>
            </div>
        </div>
    `,
    style: ''
};
