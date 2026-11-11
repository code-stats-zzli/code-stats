/**
 * 系统检查：配置 + 运行 + 结果
 * 与 demo/systemcheck 保持 API 兼容
 */
import { get, post } from '../utils/http.js';
import { PageHeader } from './_PageHeader.js';

export const SystemCheck = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="🛡️ 系统检查" sub="模块化检查 / 结果导出">
                <button class="cs-btn primary" @click="start" :disabled="running">🚀 开始检查</button>
                <button class="cs-btn" @click="cancel" :disabled="!running">⏹ 停止</button>
            </page-header>

            <div class="cs-page-body">
                <div v-if="!running && !results.length" class="cs-panel cs-scroll" style="flex:1">
                    <h3 style="color:var(--cs-accent);margin-top:0">📋 检查模块</h3>
                    <div v-for="m in modules" :key="m.id" class="sc-module" :class="{disabled: !m.enabled}">
                        <ui-checkbox v-model="m.enabled" :label="m.icon + ' ' + m.name"></ui-checkbox>
                        <span class="sc-time">⏱ ~{{m.estimatedSeconds || 5}}s</span>
                    </div>
                </div>

                <div v-if="running" class="cs-panel" style="flex:1;display:flex;flex-direction:column">
                    <div style="display:flex;justify-content:space-between;margin-bottom:12px">
                        <span class="cs-muted">已完成 {{completed}} / {{modules.length}}</span>
                        <span class="cs-accent">{{elapsed.toFixed(1)}}s</span>
                    </div>
                    <ui-progress :percentage="progressPct"></ui-progress>
                    <div class="cs-scroll" style="flex:1;margin-top:12px">
                        <div v-for="m in modules" :key="m.id" class="sc-progress-item">
                            <span>{{m.icon}} {{m.name}}</span>
                            <span :class="'sc-status-' + (m.status || 'pending')">{{statusText(m.status)}}</span>
                        </div>
                    </div>
                </div>

                <div v-if="results.length && !running" class="cs-panel cs-scroll" style="flex:1">
                    <div style="display:flex;gap:8px;margin-bottom:12px">
                        <button class="cs-btn" @click="exportResult('html')">📄 HTML</button>
                        <button class="cs-btn" @click="exportResult('csv')">📊 CSV</button>
                        <button class="cs-btn" @click="exportResult('json')">📋 JSON</button>
                    </div>
                    <div v-for="(r, i) in results" :key="i" class="sc-result-group">
                        <h4>{{r.checkName}}</h4>
                        <div v-for="(f, j) in r.findings || []" :key="j" class="sc-finding" :class="'sc-status-' + f.status">
                            <strong>{{f.item}}</strong> · {{f.detail}}
                            <div v-if="f.suggestion" class="cs-muted" style="font-size:12px;margin-top:4px">💡 {{f.suggestion}}</div>
                        </div>
                    </div>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            modules: [],
            running: false,
            taskId: null,
            completed: 0,
            elapsed: 0,
            results: [],
            pollTimer: null,
            timerHandle: null
        };
    },
    computed: {
        progressPct() {
            return this.modules.length
                ? Math.round(this.completed / this.modules.length * 100)
                : 0;
        }
    },
    methods: {
        statusText(s) {
            return { pending:'等待', running:'执行中', success:'✅ 完成', failed:'❌ 失败' }[s] || '等待';
        },
        async loadConfig() {
            try {
                const cfg = await get('/systemcheck/api/config');
                this.modules = (cfg.checks || []).map(m => ({
                    ...m, enabled: true, status: 'pending'
                }));
            } catch (e) { console.warn(e); }
        },
        async start() {
            const enabled = this.modules.filter(m => m.enabled).map(m => m.id);
            if (!enabled.length) { alert('请勾选至少一个模块'); return; }
            this.running = true;
            this.results = [];
            this.completed = 0;
            this.elapsed = 0;
            this.modules.forEach(m => m.status = 'pending');
            try {
                const d = await post('/systemcheck/api/run', {
                    checks: enabled, threadCount: 4, moduleConfig: {}
                });
                if (!d.success) throw new Error(d.error || '启动失败');
                this.taskId = d.taskId;
                this.startTimer();
                this.pollTimer = setInterval(this.poll, 1000);
            } catch (e) {
                alert('启动失败：' + e.message);
                this.running = false;
            }
        },
        startTimer() {
            const t0 = Date.now();
            this.timerHandle = setInterval(() => {
                this.elapsed = (Date.now() - t0) / 1000;
            }, 200);
        },
        async poll() {
            if (!this.taskId) return;
            try {
                const s = await get('/systemcheck/api/status', { taskId: this.taskId });
                if (!s.success) return;
                this.completed = s.completedModules || 0;
                (s.modules || []).forEach(sm => {
                    const m = this.modules.find(x => x.id === sm.checkId);
                    if (m) m.status = sm.state === 'RUNNING' ? 'running'
                        : sm.state === 'SUCCESS' ? 'success'
                        : sm.state === 'FAILED' ? 'failed' : 'pending';
                });
                if (s.state !== 'RUNNING') {
                    clearInterval(this.pollTimer);
                    clearInterval(this.timerHandle);
                    this.running = false;
                    this.results = s.results || [];
                }
            } catch (e) { /* ignore */ }
        },
        async cancel() {
            if (!this.taskId) return;
            try { await post('/systemcheck/api/cancel?taskId=' + this.taskId); } catch (e) {}
            clearInterval(this.pollTimer);
            clearInterval(this.timerHandle);
            this.running = false;
        },
        exportResult(fmt) {
            window.open('/systemcheck/api/export/' + fmt, '_blank');
        }
    },
    mounted() { this.loadConfig(); },
    style: `
    .sc-module{display:flex;justify-content:space-between;align-items:center;padding:10px 14px;border-bottom:1px solid #f1f5f9}
    .sc-module.disabled{opacity:.55}
    .sc-time{font-size:12px;color:#f59e0b}
    .sc-progress-item{display:flex;justify-content:space-between;padding:8px 12px;font-size:13px;border-bottom:1px solid #f1f5f9}
    .sc-status-pending{color:#94a3b8}
    .sc-status-running{color:#f59e0b}
    .sc-status-success{color:#22c55e}
    .sc-status-failed{color:#ef4444}
    .sc-result-group{margin-bottom:16px}
    .sc-result-group h4{margin:0 0 8px;color:var(--cs-accent)}
    .sc-finding{padding:8px 12px;border-left:3px solid #e2e8f0;margin:4px 0;font-size:13px}
    .sc-finding.sc-status-合规,.sc-finding.sc-status-success{border-left-color:#22c55e}
    .sc-finding.sc-status-不合规,.sc-finding.sc-status-failed{border-left-color:#ef4444}
    .sc-finding.sc-status-警告{border-left-color:#f59e0b}
    `
};