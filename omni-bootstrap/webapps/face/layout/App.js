import { Component } from '../../vue/core/Component.js';

/**
 * Face 应用根组件（SimpleVue）
 *
 * 严格对齐 omni-dev / demo 的真实外壳：
 *   - 顶部品牌区（brand-logo / CodeStats / 开发者工具平台）
 *   - 26 个模块 tab，按"数据 / 分析 / 工具 / 系统"分组，带分组标签与分隔线
 *   - 右侧状态栏（就绪 / 模块加载指示）
 *   - 每个 tab 对应一个 iframe 面板，加载 embedded/ 下 demo 的真实功能页面
 *     功能代码与样式 100% 保留 omni-dev 原始实现（12 万行）
 *
 * 全部使用 SimpleVue 标准组件语法：v-for 渲染分组与 tab、:class 控制激活态、
 * v-show 控制面板显隐、@click 切换、computed 派生当前面板。
 */

/** 与 demo/index.html 完全一致的分组 + tab + iframe 映射 */
const GROUPS = [
    { label: '', tabs: [
        { id: 'intro', label: '项目介绍', icon: 'rocket-brand.svg', src: 'embedded/docs/project.html' }
    ]},
    { label: '数据', tabs: [
        { id: 'diskmanager', label: '磁盘', icon: 'disk-brand.svg', src: 'embedded/diskmanager/index.html' },
        { id: 'transfer', label: '下载', icon: 'arrow-down-brand.svg', src: 'embedded/transfer/index.html' },
        { id: 'database', label: '数据库', icon: 'database-brand.svg', src: 'embedded/db/dbclient.html' },
        { id: 'zlang', label: 'ZLang', icon: 'settings-brand.svg', src: 'embedded/zlang/index.html' },
        { id: 'zdb', label: 'ZDB', icon: 'database-brand.svg', src: 'embedded/zdb/index.html' },
        { id: 'connector', label: '连接器', icon: 'plug-brand.svg', src: 'embedded/connector/index.html' },
        { id: 'mucp', label: 'MUCP', icon: 'plug-brand.svg', src: 'embedded/mucp/index.html' },
        { id: 'files', label: '资源', icon: 'palette-brand.svg', src: 'embedded/files/files.html' },
        { id: 'preview', label: '预览', icon: 'play-brand.svg', src: 'embedded/preview/index.html' }
    ]},
    { label: '分析', tabs: [
        { id: 'webanalysis', label: '网页', icon: 'web-brand.svg', src: 'embedded/webanalysis/index.html' },
        { id: 'codestats', label: '代码', icon: 'chart-brand.svg', src: 'embedded/code/codeStats.html' },
        { id: 'repoarch', label: '架构', icon: 'building-brand.svg', src: 'embedded/repoarch/index.html' },
        { id: 'autotest', label: '测试', icon: 'beaker-brand.svg', src: 'embedded/autotest/index.html' },
        { id: '3d', label: '3D', icon: 'globe-brand.svg', src: 'embedded/three/studio/index.html' }
    ]},
    { label: '工具', tabs: [
        { id: 'agent', label: 'OmniCode', icon: 'robot-brand.svg', src: 'embedded/workbench/workbench.html' },
        { id: 'apiexplorer', label: 'API', icon: 'plug-brand.svg', src: 'embedded/apiexplorer/index.html' },
        { id: 'scriptengine', label: '脚本', icon: 'settings-brand.svg', src: 'embedded/scriptengine/scriptengine.html' },
        { id: 'expression', label: '表达式', icon: 'calculator-brand.svg', src: 'embedded/expression/expression.html' },
        { id: 'builder', label: '搭建', icon: 'layers-brand.svg', src: 'embedded/builder/index.html' },
        { id: 'diagram', label: '画图', icon: 'palette-brand.svg', src: 'embedded/diagram/index.html' },
        { id: 'converter', label: '转换', icon: 'refresh-brand.svg', src: 'embedded/converter/index.html' },
        { id: 'officesuite', label: 'Office', icon: 'file-brand.svg', src: 'embedded/officesuite/index.html' },
        { id: 'crypto', label: '加解密', icon: 'lock-brand.svg', src: 'embedded/crypto/index.html' }
    ]},
    { label: '系统', tabs: [
        { id: 'sys', label: '系统', icon: 'monitor-brand.svg', src: 'embedded/sys/sys.html' },
        { id: 'user', label: '用户', icon: 'users-ink.svg', src: 'embedded/user/index.html' }
    ]}
];

const ALL_TABS = GROUPS.reduce((a, g) => a.concat(g.tabs), []);

export const App = {
    name: 'face-app',
    data() {
        return {
            groups: GROUPS,
            activeTab: 'intro',
            statusText: '就绪',
            statusOk: true,
            toasts: [],
            // 懒加载：只有激活过的 tab 才创建 iframe，避免 26 个页面并发加载导致卡顿
            loadedSet: ['intro']
        };
    },
    computed: {
        allTabs() { return ALL_TABS; }
    },
    methods: {
        isActive(id) { return this.activeTab === id; },
        isLoaded(id) { return this.loadedSet.indexOf(id) >= 0; },
        switchTab(id) {
            if (id === this.activeTab) return;
            if (this.loadedSet.indexOf(id) < 0) this.loadedSet.push(id); // 首次激活才创建 iframe
            this.activeTab = id;
            const t = ALL_TABS.find(x => x.id === id);
            this.statusText = t ? (t.label + ' 已加载') : '就绪';
            this.statusOk = true;
            // 对齐 demo：hash 同步，便于刷新后停在同 tab
            try { history.replaceState(null, '', '#' + id); } catch (e) {}
        },
        onFrameLoad(id) {
            if (this.activeTab === id) { this.statusText = '就绪'; this.statusOk = true; }
        },
        onFrameError(id) {
            if (this.activeTab === id) { this.statusText = '面板加载异常'; this.statusOk = false; }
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
        // 对齐 demo：支持 #tab 直达
        const hash = (window.location.hash || '').replace('#', '');
        if (hash && ALL_TABS.some(t => t.id === hash)) {
            this.activeTab = hash;
            if (this.loadedSet.indexOf(hash) < 0) this.loadedSet.push(hash);
        }
        // 暴露给 iframe 调用的全局桥（demo 中 window.Platform 的等价物）
        const self = this;
        window.Platform = {
            switchTab: (id) => self.switchTab(id),
            showToast: (m, t) => self.showToast(m, t),
            updateStatus: (text, ok) => { self.statusText = text; self.statusOk = ok !== false; },
            getActiveTab: () => self.activeTab
        };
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
            <main class="main-content" id="mainContent">
                <div class="tab-panel" :class="{ active: isActive(t.id) }"
                     v-for="t in allTabs" :key="t.id" :id="'panel-' + t.id"
                     v-show="isActive(t.id)">
                    <iframe v-if="isLoaded(t.id)" :src="t.src" class="panel-iframe" :title="t.label"
                            @load="onFrameLoad(t.id)" @error="onFrameError(t.id)"></iframe>
                </div>
            </main>
            <div class="toast-container" id="toastContainer">
                <div class="toast" :class="'toast-' + t.type" v-for="t in toasts" :key="t.id">{{ t.msg }}</div>
            </div>
        </div>
    `,
    style: ''
};
