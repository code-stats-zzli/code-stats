import { CodeView } from '../views/code/CodeView.js';

export const App = {
    name: 'face-app',
    components: {
        'face-code-view': CodeView
    },
    data() {
        return {
            activeTab: 'code',
            tabs: [
                { id: 'code', label: '📊 代码分析' }
                // 后续模块在此追加：数据库、资源管理、3D、系统管理……
            ]
        };
    },
    methods: {
        switchTab(id) {
            this.activeTab = id;
        }
    },
    template: `
        <div class="face-app">
            <header class="face-topbar">
                <div class="face-brand">🔷 CodeStats Face</div>
                <nav class="face-tabs">
                    <button v-for="t in tabs" :key="t.id"
                            class="face-tab"
                            :class="{ active: activeTab === t.id }"
                            @click="switchTab(t.id)">{{ t.label }}</button>
                </nav>
            </header>
            <main class="face-main">
                <face-code-view v-if="activeTab === 'code'"></face-code-view>
            </main>
        </div>
    `,
    style: ``
};