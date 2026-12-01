/**
 * 自动化测试模块（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + ui-table 表格
 */
import { ModulePage } from '../_shared/index.js';
import { autotestApi } from '../_api/index.js';

export const AutotestModule = {
    name: 'face-autotest-module',
    components: { 'module-page': ModulePage },
    data() {
        return {
            loading: false,
            error: '',
            projects: [],
            currentProject: null,
            cases: [],
            activeTab: 'projects',
            running: false,
            runLog: ''
        };
    },
    computed: {
        actions() {
            return [
                { key: 'projects', label: '项目', icon: '📁', primary: this.activeTab === 'projects' },
                { key: 'cases', label: '用例', icon: '📝', primary: this.activeTab === 'cases', disabled: !this.currentProject },
                { key: 'run', label: '结果', icon: '📄', primary: this.activeTab === 'run', disabled: !this.runLog }
            ];
        },
        caseColumns() {
            return [
                { prop: 'name', title: '用例名称' },
                { prop: 'method', title: '方法' },
                { prop: 'url', title: '请求地址' },
                { prop: 'status', title: '状态' }
            ];
        }
    },
    mounted() { this.loadProjects(); },
    methods: {
        onAction(key) {
            if (key === 'projects') this.activeTab = 'projects';
            else if (key === 'cases' && this.currentProject) this.activeTab = 'cases';
            else if (key === 'run' && this.runLog) this.activeTab = 'run';
        },
        async loadProjects() {
            this.loading = true; this.error = '';
            try {
                const data = await autotestApi.list();
                this.projects = Array.isArray(data) ? data : (data.projects || data.rows || []);
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async openProject(p) {
            this.currentProject = p;
            this.activeTab = 'cases';
            this.loading = true; this.error = '';
            try {
                const data = await autotestApi.cases(p.id);
                this.cases = Array.isArray(data) ? data : (data.cases || data.rows || []);
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async runCase(c) {
            this.running = true; this.runLog = '正在执行: ' + (c.name || c.id) + '\n';
            try {
                const data = await autotestApi.execute({ caseId: c.id, projectId: this.currentProject && this.currentProject.id });
                this.runLog += typeof data === 'string' ? data : JSON.stringify(data, null, 2);
            } catch (e) { this.runLog += '失败: ' + (e.message || String(e)); }
            finally { this.running = false; }
        }
    },
    template: `
        <module-page title="自动化测试" sub="项目 / 用例 / 执行报告"
                     icon="🧪" :actions="actions" :loading="loading" :error="error"
                     @action="onAction" @retry="loadProjects">

            <div v-if="activeTab === 'projects'">
                <div class="at-grid" v-if="projects.length">
                    <div class="at-proj" v-for="p in projects" :key="p.id" @click="openProject(p)">
                        <div class="at-proj-icon">📦</div>
                        <div class="at-proj-name">{{ p.name || p.projectName || ('项目 ' + p.id) }}</div>
                        <div class="at-proj-desc">{{ p.description || p.desc || '点击查看测试用例' }}</div>
                    </div>
                </div>
                <div class="face-empty" v-else>暂无测试项目</div>
            </div>

            <div v-else-if="activeTab === 'cases'" style="display:flex;flex-direction:column;height:100%;min-height:0;">
                <div class="at-crumb">📦 {{ currentProject && (currentProject.name || currentProject.projectName) }} · {{ cases.length }} 个用例</div>
                <table class="face-table" v-if="cases.length">
                    <thead><tr><th v-for="c in caseColumns" :key="c.prop">{{ c.title }}</th><th>操作</th></tr></thead>
                    <tbody>
                    <tr v-for="c in cases" :key="c.id">
                        <td>{{ c.name || c.caseName }}</td>
                        <td>{{ c.method }}</td>
                        <td :title="c.url">{{ c.url }}</td>
                        <td>{{ c.status || '-' }}</td>
                        <td><button class="at-run" @click="runCase(c)" :disabled="running">▶ 执行</button></td>
                    </tr>
                    </tbody>
                </table>
                <div class="face-empty" v-else>该项目暂无用例</div>
            </div>

            <div v-else class="at-runlog">
                <div class="at-runlog-head">执行结果</div>
                <pre>{{ runLog }}</pre>
            </div>
        </module-page>
    `,
    style: `
        .at-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(220px,1fr));gap:14px}
        .at-proj{background:rgba(255,255,255,.85);border:1px solid rgba(0,102,255,.16);
            border-radius:14px;padding:18px;cursor:pointer;transition:.15s}
        .at-proj:hover{border-color:#0066ff;transform:translateY(-2px)}
        .at-proj-icon{font-size:28px;margin-bottom:8px}
        .at-proj-name{font-size:14px;font-weight:600;color:#1e293b}
        .at-proj-desc{font-size:12px;color:#94a3b8;margin-top:6px}
        .at-crumb{font-size:13px;color:#64748b;margin-bottom:10px}
        .at-crumb b{color:#0066ff}
        .at-run{border:0;background:transparent;color:#0066ff;cursor:pointer;font-size:12px}
        .at-run:disabled{color:#94a3b8;cursor:not-allowed}
        .at-runlog{display:flex;flex-direction:column;height:100%;min-height:0}
        .at-runlog-head{font-size:12px;font-weight:600;color:#64748b;margin-bottom:8px}
        .at-runlog pre{flex:1;min-height:0;overflow:auto;background:rgba(255,255,255,.85);
            border:1px solid rgba(0,102,255,.16);border-radius:12px;padding:14px;
            font-size:12px;line-height:1.6;color:#334155;white-space:pre-wrap}
    `
};
