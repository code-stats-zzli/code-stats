import { Component } from '../../vue/core/Component.js';
import { AnalysisWorkbench } from '../views/code/AnalysisWorkbench.js';
import { DbModule } from '../views/db/Index.js';
import { FilesModule } from '../views/files/Index.js';
import { MonitorModule } from '../views/monitor/Index.js';
import { ScriptModule } from '../views/script/Index.js';
import { CryptoModule } from '../views/crypto/Index.js';
import { AgentModule } from '../views/agent/Index.js';
import { AutotestModule } from '../views/autotest/Index.js';
import { WebAnalysisModule } from '../views/webanalysis/Index.js';
import { TransferModule } from '../views/transfer/Index.js';
import { ThreeModule } from '../views/three/Index.js';

/**
 * Face 应用根组件（SimpleVue）
 *
 * 所有业务模块位于 views/<模块>/Index.js，全部用 SimpleVue 组件实现。
 *
 * ★ 重要：SimpleVue 编译器对 v-if/v-else-if 分支中的自定义组件解析有缺陷
 *   （切换后新分支的组件标签不会被解析，只保留为空壳标签）。
 *   因此这里不把子组件写进 template，而是在 mounted/switchTab 时
 *   手动 new Component(def).mount(host)，完全绕开该缺陷。
 *   切换时先 $destroy 旧实例（触发 beforeDestroy 停轮询），再挂载新实例。
 */
const MODULES = {
    code: AnalysisWorkbench,
    db: DbModule,
    files: FilesModule,
    agent: AgentModule,
    autotest: AutotestModule,
    webanalysis: WebAnalysisModule,
    transfer: TransferModule,
    three: ThreeModule,
    monitor: MonitorModule,
    script: ScriptModule,
    crypto: CryptoModule
};

export const App = {
    name: 'face-app',
    data() {
        return {
            activeTab: 'code',
            tabs: [
                { id: 'code',        label: '📊 代码分析', icon: '📊' },
                { id: 'db',          label: '🗄️ 数据库',    icon: '🗄️' },
                { id: 'files',       label: '📁 文件管理',  icon: '📁' },
                { id: 'agent',       label: '🤖 AI Agent',  icon: '🤖' },
                { id: 'autotest',    label: '🧪 自动化测试', icon: '🧪' },
                { id: 'webanalysis', label: '🌐 网页分析',  icon: '🌐' },
                { id: 'transfer',    label: '📥 下载管理',  icon: '📥' },
                { id: 'three',       label: '🌐 3D 可视化', icon: '🌐' },
                { id: 'monitor',     label: '📈 系统监控',  icon: '📈' },
                { id: 'script',      label: '⚡ 脚本引擎',  icon: '⚡' },
                { id: 'crypto',      label: '🔐 加解密',    icon: '🔐' }
            ]
        };
    },
    methods: {
        mountCurrent() {
            const host = document.getElementById('face-host');
            if (!host) return;
            if (this._currentModule) {
                try { this._currentModule.$destroy(); } catch (e) { /* noop */ }
                this._currentModule = null;
            }
            host.innerHTML = '';
            const def = MODULES[this.activeTab];
            if (def) {
                const inst = new Component(def);
                inst.mount(host);
                this._currentModule = inst;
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
    style: ``
};
