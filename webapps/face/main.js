/**
 * 主应用装配
 *
 * 变更记录（Phase 0 Step 2）：
 *   1. 路由改用 ./router.js，支持 #tab 和 #tab/sub 两级
 *   2. Tab 挂载失败时渲染错误边界（不影响其他 Tab）
 *   3. 项目助手加载失败不阻塞主流程
 *   4. 保留原有的双兜底策略（$refs + data-tab-pane）
 */
import { Component } from '../vue/index.js';
import '../vue/ui/index.js';
import { Message } from '../vue/ui/feedback.js';
import { Router } from './router.js';

import { Intro }            from './components/Intro.js';
import { Sys }              from './components/Sys.js';
import { Database }         from './components/Database.js';
import { Files }            from './components/Files.js';
import { CodeStats }        from './components/CodeStats.js';
import { Agent }            from './components/Agent.js';
import { ApiExplorer }      from './components/ApiExplorer.js';
import { Expression }       from './components/Expression.js';
import { ScriptEngine }     from './components/ScriptEngine.js';
import { AutoTest }         from './components/AutoTest.js';
import { Converter }        from './components/Converter.js';
import { QuestionBank }     from './components/QuestionBank.js';
import { Spider }           from './components/Spider.js';
import { SystemCheck }      from './components/SystemCheck.js';
import { Diagram }          from './components/Diagram.js';
import { Builder }          from './components/Builder.js';
import { Three }            from './components/Three.js';
import { ProjectAssistant } from './components/ProjectAssistant.js';

const TABS = [
    { name: 'intro',        icon: '🚀', label: '项目介绍',   comp: Intro },
    { name: 'sys',          icon: '🖥️', label: '系统管理',   comp: Sys },
    { name: 'database',     icon: '⚡', label: '数据库',     comp: Database },
    { name: 'files',        icon: '🎨', label: '资源管理',   comp: Files },
    { name: 'codestats',    icon: '📈', label: '代码分析',   comp: CodeStats },
    { name: 'agent',        icon: '🧠', label: 'Agent',      comp: Agent },
    { name: 'apiexplorer',  icon: '🔌', label: 'API 调试',   comp: ApiExplorer },
    { name: '3d',           icon: '🌐', label: '3D 依赖图',  comp: Three },
    { name: 'scriptengine', icon: '⚙️', label: '脚本引擎',   comp: ScriptEngine },
    { name: 'expression',   icon: '🧮', label: '表达式引擎', comp: Expression },
    { name: 'autotest',     icon: '🧪', label: '自动化测试', comp: AutoTest },
    { name: 'builder',      icon: '🧱', label: '页面搭建',   comp: Builder },
    { name: 'diagram',      icon: '🎨', label: '画图',       comp: Diagram },
    { name: 'converter',    icon: '🔄', label: '格式转换',   comp: Converter },
    { name: 'questionbank', icon: '📚', label: '题库',       comp: QuestionBank },
    { name: 'spider',       icon: '🕷️', label: '爬虫',       comp: Spider },
    { name: 'systemcheck',  icon: '🛡️', label: '系统检查',   comp: SystemCheck }
];

/* ============================================================
 * App 主组件
 * ============================================================ */
const App = new Component({
    template: `
        <div class="cs-app">
            <header class="cs-topbar">
                <div class="cs-topbar-brand">
                    <span>🔷</span><span>CodeStats · SimpleVue</span>
                </div>
                <nav class="cs-topbar-tabs">
                    <button v-for="t in tabs" :key="t.name"
                            class="cs-topbar-tab"
                            :class="{ active: activeTab === t.name }"
                            @click="switchTab(t.name)">
                        <span>{{t.icon}}</span><span>{{t.label}}</span>
                    </button>
                </nav>
            </header>
            <main class="cs-main">
                <div v-for="t in tabs" :key="t.name"
                     class="cs-panel-pane"
                     :class="{ active: activeTab === t.name }"
                     :ref="'pane_' + t.name"
                     :data-tab-pane="t.name"></div>
            </main>
        </div>
    `,
    data() {
        return { tabs: TABS, activeTab: 'intro', mountedTabs: {} };
    },
    methods: {
        switchTab(name) {
            if (this.activeTab === name) return;
            Router.push(name);
        },
        ensureMounted(name) {
            if (this.mountedTabs[name]) return;
            const tab = TABS.find(t => t.name === name);
            if (!tab) return;

            let container = this.$refs && this.$refs['pane_' + name];
            if (Array.isArray(container)) container = container[0];
            if (!container && this.$el) {
                container = this.$el.querySelector('[data-tab-pane="' + name + '"]');
            }
            if (!container) {
                console.warn('[App] 未找到 tab 容器:', name);
                return;
            }

            container.innerHTML = '<div class="cs-loading">加载中...</div>';

            try {
                const inst = new Component(tab.comp);
                container.innerHTML = '';
                inst.mount(container);
                this.mountedTabs[name] = inst;
            } catch (e) {
                console.error('[App] 组件挂载失败', name, e);
                this._renderBoundaryError(container, name, e);
                Message.error('模块加载失败：' + name);
            }
        },
        _renderBoundaryError(container, name, err) {
            const msg = String((err && (err.stack || err.message)) || err);
            const shortMsg = err && err.message ? err.message : String(err);
            container.innerHTML = `
                <div class="cs-boundary-error">
                    <div class="cs-boundary-icon">❌</div>
                    <div class="cs-boundary-title">模块加载失败：${this._escHtml(name)}</div>
                    <div class="cs-boundary-msg">${this._escHtml(shortMsg)}</div>
                    <details class="cs-boundary-detail">
                        <summary>查看详细堆栈</summary>
                        <pre>${this._escHtml(msg)}</pre>
                    </details>
                    <div class="cs-boundary-actions">
                        <button class="cs-btn primary" onclick="window.location.reload()">🔄 刷新页面</button>
                    </div>
                </div>
            `;
        },
        _escHtml(s) {
            if (s == null) return '';
            return String(s).replace(/[&<>"']/g, m => ({
                '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
            }[m]));
        },
        handleRoute(state) {
            const tabName = state && state.tab ? state.tab : 'intro';
            const tab = TABS.find(t => t.name === tabName);
            if (!tab) {
                // 未知 tab，回退到 intro 且不写回 hash（避免死循环）
                this.activeTab = 'intro';
                this.$nextTick(() => this.ensureMounted('intro'));
                return;
            }
            this.activeTab = tabName;
            this.$nextTick(() => this.ensureMounted(tabName));
        }
    },
    mounted() {
        // 挂载全局项目助手
        try {
            const pa = new Component(ProjectAssistant);
            pa.mount(document.body);
        } catch (e) {
            console.warn('[App] 项目助手加载失败', e);
        }

        // 路由监听 + 启动
        Router.onChange((state) => this.handleRoute(state));
        Router.start();
    },
    style: `
        .cs-boundary-error {
            display: flex;
            flex-direction: column;
            align-items: center;
            justify-content: center;
            padding: 60px 20px;
            text-align: center;
            gap: 14px;
            color: #1e293b;
            height: 100%;
        }
        .cs-boundary-icon { font-size: 64px; }
        .cs-boundary-title {
            font-size: 18px;
            font-weight: 600;
            color: #dc2626;
        }
        .cs-boundary-msg {
            font-family: 'JetBrains Mono', 'Consolas', monospace;
            font-size: 13px;
            color: #ef4444;
            background: #fef2f2;
            padding: 10px 16px;
            border-radius: 8px;
            max-width: 600px;
            word-break: break-all;
        }
        .cs-boundary-detail {
            max-width: 800px;
            width: 100%;
            text-align: left;
            background: #f8fafc;
            border-radius: 8px;
            padding: 10px 14px;
            font-size: 12px;
        }
        .cs-boundary-detail summary {
            cursor: pointer;
            color: #0066ff;
            font-weight: 600;
        }
        .cs-boundary-detail pre {
            margin: 8px 0 0;
            white-space: pre-wrap;
            word-break: break-all;
            font-family: 'JetBrains Mono', 'Consolas', monospace;
            color: #475569;
            max-height: 240px;
            overflow-y: auto;
        }
        .cs-boundary-actions {
            display: flex;
            gap: 10px;
        }
    `
});

App.mount('#app-root');