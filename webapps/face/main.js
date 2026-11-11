import { Component } from '/codestats/vue/index.js';
import '/codestats/vue/ui/index.js';
import { Message } from '/codestats/vue/ui/feedback.js';
import { Intro } from './components/Intro.js';
import { Database } from './components/Database.js';
import { Directory } from './components/Directory.js';
import { Agent } from './components/Agent.js';
import { CodeStats } from './components/CodeStats.js';

const App = new Component({
    template: `
        <div>
            <header class="topbar">
                <div class="topbar-brand">🔷 CodeStats · SimpleVue 重构版</div>
                <nav class="topbar-tabs">
                    <button v-for="t in tabs" :key="t.name" class="tab-btn" :class="{active: activeTab === t.name}" @click="switchTab(t.name)">{{t.icon}} {{t.label}}</button>
                </nav>
            </header>
            <main class="main-content">
                <div class="tab-panel" :class="{active: activeTab === 'intro'}">
                    <div id="panel-intro"></div>
                </div>
                <div class="tab-panel" :class="{active: activeTab === 'database'}">
                    <div id="panel-database"></div>
                </div>
                <div class="tab-panel" :class="{active: activeTab === 'directory'}">
                    <div id="panel-directory"></div>
                </div>
                <div class="tab-panel" :class="{active: activeTab === 'agent'}">
                    <div id="panel-agent"></div>
                </div>
                <div class="tab-panel" :class="{active: activeTab === 'codestats'}">
                    <div id="panel-codestats"></div>
                </div>
            </main>
        </div>
    `,
    data() {
        return {
            activeTab: 'intro',
            tabs: [
                { name: 'intro', icon: '🚀', label: '项目介绍' },
                { name: 'database', icon: '🗄️', label: '数据库' },
                { name: 'directory', icon: '📂', label: '目录管理' },
                { name: 'agent', icon: '🧠', label: 'AI Agent' },
                { name: 'codestats', icon: '📈', label: '代码分析' }
            ]
        };
    },
    methods: {
        switchTab(name) {
            this.activeTab = name;
            this.$nextTick(() => {
                if (name === 'database' && window.__dbComponent) window.__dbComponent.reload();
                if (name === 'directory' && window.__dirComponent) window.__dirComponent.reload();
            });
        }
    },
    mounted() {
        const panels = [
            { sel: '#panel-intro', comp: Intro, key: '__introComponent' },
            { sel: '#panel-database', comp: Database, key: '__dbComponent' },
            { sel: '#panel-directory', comp: Directory, key: '__dirComponent' },
            { sel: '#panel-agent', comp: Agent, key: '__agentComponent' },
            { sel: '#panel-codestats', comp: CodeStats, key: '__csComponent' }
        ];
        panels.forEach(p => {
            const inst = new Component(p.comp);
            inst.mount(p.sel);
            window[p.key] = inst;
        });
    }
});
App.mount('#app-root');