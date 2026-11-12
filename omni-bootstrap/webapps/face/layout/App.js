import { AnalysisWorkbench } from '../views/code/AnalysisWorkbench.js';

export const App = {
    name: 'face-app',
    components: {
        'face-analysis-workbench': AnalysisWorkbench
    },
    data() {
        return {
            activeTab: 'code',
            tabs: [
                { id: 'code', label: '📊 代码分析' }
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
                <face-analysis-workbench v-if="activeTab === 'code'"></face-analysis-workbench>
            </main>
        </div>
    `,
    style: ``
};