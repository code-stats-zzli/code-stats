/**
 * 自动化测试：项目 / 用例 / 执行 / 报告 子 Tab
 */
import { get, post } from '../utils/http.js';
import { PageHeader } from './_PageHeader.js';
import { StatusBadge } from './_StatusBadge.js';

export const AutoTest = {
    components: { PageHeader, StatusBadge },
    template: `
        <div class="cs-page">
            <page-header title="🧪 自动化测试" sub="项目 / 用例 / 执行 / 报告">
                <button v-for="t in subTabs" :key="t.key"
                        class="cs-btn" :class="{active: tab===t.key}"
                        @click="tab=t.key">
                    {{t.icon}} {{t.label}}
                </button>
            </page-header>

            <div class="cs-page-body">
                <!-- 项目 -->
                <div v-if="tab==='project'" class="cs-panel cs-scroll" style="flex:1">
                    <div style="display:flex;gap:8px;margin-bottom:12px">
                        <button class="cs-btn primary" @click="projectForm={id:null,projectName:'',projectCode:'',description:'',status:1}">+ 新建项目</button>
                        <button class="cs-btn" @click="loadProjects">🔄 刷新</button>
                    </div>
                    <ui-table :columns="projectCols" :data="projects"></ui-table>

                    <div v-if="projectForm" class="at-form-mask" @click.self="projectForm=null">
                        <div class="at-form">
                            <h3>{{projectForm.id?'编辑':'新建'}} 项目</h3>
                            <ui-form-item label="名称"><ui-input v-model="projectForm.projectName"></ui-input></ui-form-item>
                            <ui-form-item label="编码"><ui-input v-model="projectForm.projectCode"></ui-input></ui-form-item>
                            <ui-form-item label="描述"><ui-textarea v-model="projectForm.description"></ui-textarea></ui-form-item>
                            <div style="display:flex;gap:8px;justify-content:flex-end;margin-top:12px">
                                <button class="cs-btn" @click="projectForm=null">取消</button>
                                <button class="cs-btn primary" @click="saveProject">保存</button>
                            </div>
                        </div>
                    </div>
                </div>

                <!-- 用例 -->
                <div v-if="tab==='case'" class="cs-panel cs-scroll" style="flex:1">
                    <div style="display:flex;gap:8px;margin-bottom:12px">
                        <ui-input v-model="caseFilterProjectId" placeholder="项目ID"></ui-input>
                        <button class="cs-btn" @click="loadCases">查询</button>
                        <button class="cs-btn" @click="executeCase(currentCaseId)">▶️ 执行选中</button>
                    </div>
                    <ui-table :columns="caseCols" :data="cases"
                              @row-click="selectCase"></ui-table>
                </div>

                <!-- 执行 -->
                <div v-if="tab==='exec'" class="cs-panel cs-scroll" style="flex:1">
                    <div class="exec-control">
                        <ui-input v-model="execCaseId" placeholder="用例ID"></ui-input>
                        <button class="cs-btn primary" @click="executeCase(execCaseId)">🚀 执行</button>
                        <StatusBadge :status="execStatus" :text="execStatusText"></StatusBadge>
                    </div>
                    <pre class="at-log">{{execLog}}</pre>
                </div>

                <!-- 报告 -->
                <div v-if="tab==='report'" class="cs-panel cs-scroll" style="flex:1">
                    <div style="display:flex;gap:8px;margin-bottom:12px">
                        <ui-input v-model="reportCaseId" placeholder="用例ID"></ui-input>
                        <button class="cs-btn" @click="loadReports">查询</button>
                    </div>
                    <ui-table :columns="reportCols" :data="reports"></ui-table>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            tab: 'project',
            subTabs: [
                { key:'project', icon:'📁', label:'项目' },
                { key:'case',    icon:'📋', label:'用例' },
                { key:'exec',    icon:'🚀', label:'执行' },
                { key:'report',  icon:'📊', label:'报告' }
            ],
            projects: [], projectForm: null,
            projectCols: [
                { title:'名称', prop:'projectName' },
                { title:'编码', prop:'projectCode' },
                { title:'描述', prop:'description' },
                { title:'状态', prop:'status' }
            ],
            cases: [], currentCaseId: null, caseFilterProjectId: '',
            caseCols: [
                { title:'用例名', prop:'caseName' },
                { title:'编号', prop:'caseCode' },
                { title:'模块', prop:'modulePath' },
                { title:'优先级', prop:'priorityLabel' }
            ],
            execCaseId: '', execStatus: 'info', execStatusText: '就绪', execLog: '等待执行...',
            reportCaseId: '', reports: [],
            reportCols: [
                { title:'执行编号', prop:'executionCode' },
                { title:'开始时间', prop:'startTimeLabel' },
                { title:'通过率', prop:'passRate' },
                { title:'状态', prop:'statusLabel' }
            ]
        };
    },
    methods: {
        async loadProjects() {
            try {
                const list = await get('/autotest/api/project/projects');
                this.projects = (list || []).map(p => ({ ...p, status: p.status === 1 ? '启用' : '禁用' }));
            } catch (e) { this.projects = []; }
        },
        async saveProject() {
            try {
                await post('/autotest/api/project/save', this.projectForm);
                this.projectForm = null;
                await this.loadProjects();
            } catch (e) { alert('保存失败：' + e.message); }
        },
        async loadCases() {
            try {
                const list = await get('/autotest/api/case/cases', { projectId: this.caseFilterProjectId });
                this.cases = (list || []).map(c => ({
                    ...c,
                    priorityLabel: c.priority === 1 ? '高' : c.priority === 2 ? '中' : '低'
                }));
            } catch (e) { this.cases = []; }
        },
        selectCase(row) { this.currentCaseId = row.id; },
        async executeCase(caseId) {
            if (!caseId) { alert('请先选择用例'); return; }
            this.execStatus = 'running';
            this.execStatusText = '执行中';
            this.execLog = '⏳ 正在执行用例 ' + caseId + '...\n';
            try {
                const r = await post('/autotest/api/execute/execute', {
                    caseId, triggerUser: 'admin'
                });
                if (r.status === 1) {
                    this.execStatus = 'success';
                    this.execStatusText = '通过';
                } else {
                    this.execStatus = 'error';
                    this.execStatusText = '失败';
                }
                this.execLog += `✅ 执行完成\n状态：${r.status === 1 ? '通过' : '失败'}\n` +
                    `通过率：${r.passRate}%\n执行ID：${r.executionId || 'N/A'}`;
            } catch (e) {
                this.execStatus = 'error';
                this.execStatusText = '异常';
                this.execLog += '❌ ' + e.message;
            }
        },
        async loadReports() {
            try {
                const list = await get('/autotest/api/execute/executions', { caseId: this.reportCaseId });
                this.reports = (list || []).map(r => ({
                    ...r,
                    startTimeLabel: new Date(r.startTime).toLocaleString(),
                    passRate: (r.passRate || 0) + '%',
                    statusLabel: r.status === 1 ? '通过' : r.status === 2 ? '失败' : '执行中'
                }));
            } catch (e) { this.reports = []; }
        }
    },
    mounted() { this.loadProjects(); },
    style: `
    .at-form-mask{position:fixed;inset:0;background:rgba(0,0,0,.5);display:flex;align-items:center;justify-content:center;z-index:9999}
    .at-form{background:#fff;padding:24px;border-radius:16px;width:480px;max-width:92%}
    .at-form h3{margin:0 0 16px;color:var(--cs-accent)}
    .exec-control{display:flex;gap:8px;align-items:center;margin-bottom:12px}
    .at-log{background:#0a0f1a;color:#a5d6ff;padding:12px 16px;border-radius:10px;font-family:var(--cs-font-mono);font-size:12.5px;max-height:400px;overflow:auto;white-space:pre-wrap}
    `
};