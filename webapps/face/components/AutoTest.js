/**
 * 自动化测试 - 壳组件
 */
import { PageHeader } from './_PageHeader.js';
import { ProjectTab } from './autotest/ProjectTab.js';
import { CaseTab } from './autotest/CaseTab.js';
import { ExecuteTab } from './autotest/ExecuteTab.js';
import { ReportTab } from './autotest/ReportTab.js';

export const AutoTest = {
    components: { PageHeader, ProjectTab, CaseTab, ExecuteTab, ReportTab },
    template: `
        <div class="cs-page">
            <page-header title="🧪 自动化测试" sub="项目 / 用例 / 执行 / 报告"></page-header>
            <div class="cs-page-body">
                <div class="at-tabs">
                    <button class="at-tab" :class="{active: tab==='project'}" @click="tab='project'">
                        📁 项目管理
                    </button>
                    <button class="at-tab" :class="{active: tab==='case'}" @click="tab='case'">
                        📋 用例管理
                    </button>
                    <button class="at-tab" :class="{active: tab==='exec'}" @click="tab='exec'">
                        🚀 执行中心
                    </button>
                    <button class="at-tab" :class="{active: tab==='report'}" @click="tab='report'">
                        📊 报告中心
                    </button>
                </div>
                <div style="flex:1;min-height:0;overflow:hidden;display:flex;flex-direction:column;">
                    <project-tab v-if="tab==='project'" :current-project-id="currentProjectId" @project-change="onProjectChange"></project-tab>
                    <case-tab v-if="tab==='case'" :current-project-id="currentProjectId" @project-change="onProjectChange"></case-tab>
                    <execute-tab v-if="tab==='exec'"></execute-tab>
                    <report-tab v-if="tab==='report'" :current-project-id="currentProjectId"></report-tab>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            tab: 'project',
            currentProjectId: null
        };
    },
    methods: {
        onProjectChange(id) {
            this.currentProjectId = id;
        }
    },
    style: `
        .at-tabs {
            display: flex; gap: 4px;
            padding: 8px 12px 0;
            border-bottom: 1px solid rgba(0,102,255,0.15);
            flex-shrink: 0;
        }
        .at-tab {
            padding: 8px 18px;
            background: transparent;
            border: none;
            border-bottom: 2px solid transparent;
            color: #64748b;
            font-size: 13px;
            cursor: pointer;
            font-family: inherit;
            border-radius: 8px 8px 0 0;
            transition: 0.15s;
        }
        .at-tab:hover { color: #0066ff; background: rgba(0,102,255,0.05); }
        .at-tab.active {
            color: #0066ff;
            border-bottom-color: #0066ff;
            background: rgba(0,102,255,0.08);
            font-weight: 600;
        }
    `
};