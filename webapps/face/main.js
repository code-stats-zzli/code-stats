/**
 * 主应用装配
 *
 * 修复要点：
 *   1. import 改为相对路径 ../vue/...（原硬编码 /codestats/ 在 /omni/ 下 404，导致 main.js 整体不执行）
 *   2. tab 容器加 :ref 和 :data-tab-pane，ensureMounted 用双兜底策略取容器
 *      （原 :ref 走 bindProp 只 setAttribute，不写 $refs，容器永远取不到）
 *   3. 保留 hash 路由、项目助手全局挂载
 */
import { Component } from '../vue/index.js';
import '../vue/ui/index.js';
import { Message } from '../vue/ui/feedback.js';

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
            this.activeTab = name;
            this.$nextTick(() => this.ensureMounted(name));
        },
        ensureMounted(name) {
            if (this.mountedTabs[name]) return;
            const tab = TABS.find(t => t.name === name);
            if (!tab) return;

            // 双兜底：先 $refs，再 data-tab-pane DOM 查询
            let container = this.$refs && this.$refs['pane_' + name];
            if (Array.isArray(container)) container = container[0];
            if (!container && this.$el) {
                container = this.$el.querySelector('[data-tab-pane="' + name + '"]');
            }
            if (!container) {
                console.warn('[App] 未找到 tab 容器:', name);
                return;
            }
            try {
                const inst = new Component(tab.comp);
                inst.mount(container);
                this.mountedTabs[name] = inst;
            } catch (e) {
                console.error('[App] 组件挂载失败', name, e);
                Message.error('模块加载失败：' + name + '（' + e.message + '）');
            }
        }
    },
    mounted() {
        // 全局项目助手
        try {
            const pa = new Component(ProjectAssistant);
            pa.mount(document.body);
        } catch (e) {
            console.warn('[App] 项目助手加载失败', e);
        }
        // hash 路由
        const hash = window.location.hash.replace('#', '');
        if (hash && TABS.some(t => t.name === hash)) {
            this.activeTab = hash;
        }
        this.$nextTick(() => this.ensureMounted(this.activeTab));

        window.addEventListener('hashchange', () => {
            const h = window.location.hash.replace('#', '');
            if (h && TABS.some(t => t.name === h)) {
                this.activeTab = h;
                this.$nextTick(() => this.ensureMounted(h));
            }
        });
    }
});

App.mount('#app-root');