import { AnalysisModeSidebar } from './AnalysisModeSidebar.js';
import { ProjectAnalysisPanel } from './ProjectAnalysisPanel.js';
import { ImportModePanel } from './ImportModePanel.js';
import { LocalIdePanel } from './LocalIdePanel.js';

export const AnalysisWorkbench = {
    name: 'analysis-workbench',
    components: {
        'analysis-mode-sidebar': AnalysisModeSidebar,
        'project-analysis-panel': ProjectAnalysisPanel,
        'import-mode-panel': ImportModePanel,
        'local-ide-panel': LocalIdePanel
    },
    data() {
        return {
            activeMode: 'project',
            modes: [
                { id: 'project',  label: '项目分析',   icon: '📊' },
                { id: 'import',   label: '代码导入',   icon: '📥' },
                { id: 'local',    label: 'WEB-IDE',    icon: '💻' },
                { id: 'server',   label: '服务器分析', icon: '🖥️', disabled: true },
                { id: 'crawler',  label: '网页爬虫',   icon: '🕷️', disabled: true },
                { id: 'question', label: '题库分析',   icon: '📚', disabled: true },
                { id: 'check',    label: '系统检查',   icon: '🛡️', disabled: true }
            ]
        };
    },
    template: `
        <div class="analysis-workbench">
            <analysis-mode-sidebar v-model="activeMode" :modes="modes"></analysis-mode-sidebar>
            <main class="analysis-workbench-main">
                <project-analysis-panel v-if="activeMode === 'project'"></project-analysis-panel>
                <import-mode-panel v-else-if="activeMode === 'import'"></import-mode-panel>
                <local-ide-panel v-else-if="activeMode === 'local'"></local-ide-panel>
                <div v-else class="analysis-placeholder">该分析模式建设中</div>
            </main>
        </div>
    `,
    style: `
        .analysis-workbench{display:flex;gap:14px;height:100%;min-height:0;padding:12px 0}
        .analysis-workbench-main{flex:1;min-width:0;min-height:0;display:flex;
            flex-direction:column;overflow:hidden}
        .analysis-placeholder{display:flex;align-items:center;justify-content:center;
            height:100%;color:#94a3b8;font-size:14px;
            border:1px dashed rgba(0,102,255,.25);border-radius:18px}
    `
};

