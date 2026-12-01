/**
 * 网页分析模块（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + Poller 轮询 + ui-progress
 */
import { ModulePage } from '../_shared/index.js';
import { webAnalysisApi, Poller } from '../_api/index.js';

export const WebAnalysisModule = {
    name: 'face-webanalysis-module',
    components: { 'module-page': ModulePage },
    data() {
        return {
            loading: false,
            error: '',
            tasks: [],
            url: '',
            maxPages: 30,
            currentTaskId: '',
            result: null,
            progress: 0,
            statusText: '',
            activeTab: 'tasks'
        };
    },
    computed: {
        actions() {
            return [
                { key: 'tasks', label: '任务', icon: '📋', primary: this.activeTab === 'tasks' },
                { key: 'new', label: '新建', icon: '➕', primary: this.activeTab === 'new' },
                { key: 'result', label: '结果', icon: '📄', primary: this.activeTab === 'result', disabled: !this.result }
            ];
        }
    },
    mounted() { this.loadTasks(); },
    beforeDestroy() { if (this.poller) this.poller.stop(); },
    methods: {
        onAction(key) {
            if (key === 'tasks') this.activeTab = 'tasks';
            else if (key === 'new') this.activeTab = 'new';
            else if (key === 'result' && this.result) this.activeTab = 'result';
        },
        async loadTasks() {
            this.loading = true; this.error = '';
            try {
                const data = await webAnalysisApi.tasks();
                this.tasks = Array.isArray(data) ? data : (data.tasks || data.rows || []);
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async start() {
            if (!this.url.trim()) return;
            this.loading = true; this.error = '';
            try {
                const data = await webAnalysisApi.start({ url: this.url, maxPages: Number(this.maxPages) });
                this.currentTaskId = data.taskId || data.id || (data.task && data.task.id) || '';
                this.activeTab = 'progress';
                this.progress = 0; this.statusText = '任务已启动'; this.result = null;
                if (!this.poller) this.poller = new Poller(() => this.poll(), 1500);
                this.poller.start();
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async poll() {
            if (!this.currentTaskId) return;
            try {
                const s = await webAnalysisApi.status(this.currentTaskId);
                this.statusText = s.status || s.state || '运行中';
                const total = s.total || s.maxPages || this.maxPages;
                const done = s.fetched || s.pages || s.progress || 0;
                this.progress = total > 0 ? Math.min(100, Math.round(done / total * 100)) : this.progress;
                if (this.statusText === 'COMPLETED' || this.statusText === 'completed' || s.done) {
                    this.poller.stop();
                    this.result = await webAnalysisApi.result(this.currentTaskId);
                    this.loadTasks();
                } else if (this.statusText === 'FAILED' || this.statusText === 'failed') {
                    this.poller.stop();
                    this.error = '任务执行失败';
                }
            } catch (e) { this.poller.stop(); this.error = e.message || String(e); }
        },
        async viewTask(t) {
            this.currentTaskId = t.id || t.taskId;
            this.result = null;
            try { this.result = await webAnalysisApi.result(this.currentTaskId); }
            catch (e) { this.error = e.message || String(e); }
            this.activeTab = 'result';
        },
        exportData(format) {
            if (!this.currentTaskId) return;
            window.open(webAnalysisApi.exportUrl(this.currentTaskId, format), '_blank');
        }
    },
    template: `
        <module-page title="网页分析" sub="站点接口发现 / 任务管理 / 结果导出"
                     icon="🌐" :actions="actions" :loading="loading" :error="error"
                     @action="onAction" @retry="loadTasks">

            <div v-if="activeTab === 'new'" class="wa-new">
                <div class="face-card">
                    <div class="face-card-title">⚙️ 分析配置</div>
                    <div class="face-form-grid">
                        <div class="face-form-row" style="grid-column:1/-1;">
                            <label>起始地址</label>
                            <input type="text" v-model="url" placeholder="https://example.com">
                        </div>
                        <div class="face-form-row">
                            <label>页面上限</label>
                            <input type="number" v-model="maxPages" min="1" max="500">
                        </div>
                    </div>
                    <div class="face-actions">
                        <button class="face-btn primary" @click="start" :disabled="!url.trim() || loading">🚀 开始分析</button>
                    </div>
                </div>
            </div>

            <div v-else-if="activeTab === 'tasks'">
                <table class="face-table" v-if="tasks.length">
                    <thead><tr><th>任务 ID</th><th>起始地址</th><th>状态</th><th>操作</th></tr></thead>
                    <tbody>
                    <tr v-for="t in tasks" :key="t.id || t.taskId">
                        <td>{{ t.id || t.taskId }}</td>
                        <td :title="t.url || t.startUrl">{{ t.url || t.startUrl }}</td>
                        <td>{{ t.status || t.state }}</td>
                        <td><button class="wa-op" @click="viewTask(t)">查看</button></td>
                    </tr>
                    </tbody>
                </table>
                <div class="face-empty" v-else>暂无分析任务，点击「新建」开始</div>
            </div>

            <div v-else-if="activeTab === 'progress'" class="wa-progress">
                <div class="wa-progress-text">{{ statusText }}</div>
                <div class="wa-progress-track"><div class="wa-progress-fill" :style="{width:progress+'%'}"></div></div>
                <div class="wa-progress-num">{{ progress }}%</div>
            </div>

            <div v-else class="wa-result">
                <div class="wa-result-bar">
                    <button class="face-btn" @click="exportData('json')">⤓ JSON</button>
                    <button class="face-btn" @click="exportData('md')">⤓ Markdown</button>
                    <button class="face-btn" @click="exportData('csv')">⤓ CSV</button>
                </div>
                <pre class="wa-result-body">{{ JSON.stringify(result, null, 2) }}</pre>
            </div>
        </module-page>
    `,
    style: `
        .wa-new{max-width:640px}
        .wa-op{border:0;background:transparent;color:#0066ff;cursor:pointer;font-size:12px}
        .wa-progress{padding:40px 20px;text-align:center}
        .wa-progress-text{font-size:14px;color:#475569;margin-bottom:14px}
        .wa-progress-track{height:10px;background:#eef2f7;border-radius:5px;overflow:hidden;max-width:520px;margin:0 auto}
        .wa-progress-fill{height:100%;background:linear-gradient(90deg,#0066ff,#38bdf8);transition:width .3s}
        .wa-progress-num{font-size:12px;color:#94a3b8;margin-top:8px}
        .wa-result{display:flex;flex-direction:column;height:100%;min-height:0}
        .wa-result-bar{display:flex;gap:8px;margin-bottom:10px}
        .wa-result-body{flex:1;min-height:0;overflow:auto;background:rgba(255,255,255,.85);
            border:1px solid rgba(0,102,255,.16);border-radius:12px;padding:14px;
            font-size:12px;line-height:1.6;color:#334155;white-space:pre-wrap}
    `
};
