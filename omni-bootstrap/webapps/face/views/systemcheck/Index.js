/**
 * 系统自检（SimpleVue 组件版）
 *
 * 从 codestats 原版 webapps/demo/systemcheck 完整移植：
 *  - 加载检查项配置 (/systemcheck/api/config)，可勾选模块、配置参数、线程数
 *  - 启动检查 (/systemcheck/api/run)
 *  - 轮询进度 (/systemcheck/api/status?taskId=)，显示每个模块状态
 *  - 取消 (/systemcheck/api/cancel)、导出 (html/csv/json)
 *  - 结果汇总 + 发现项表格
 */
import { get, post, apiUrl } from '../../../vue/shared/http.js';

const API = '/systemcheck/api';

export const SystemCheckModule = {
    name: 'systemcheck-module',

    data() {
        return {
            checks: [],
            threadCount: 4,
            selected: {},
            moduleConfig: {},
            loadingConfig: true,
            error: '',
            running: false,
            taskId: '',
            status: null,
            timer: null,
            startTime: 0,
            elapsed: 0,
            elapsedTimer: null,
            activeView: 'config'
        };
    },

    computed: {
        selectedCount() { return Object.values(this.selected).filter(Boolean).length; },
        estimatedSeconds() {
            let s = 0;
            this.checks.forEach(m => { if (this.selected[m.id]) s += (m.estimatedSeconds || 0); });
            return s;
        },
        progressPct() {
            if (!this.status || !this.status.totalModules) return 0;
            return Math.round((this.status.completedModules || 0) / this.status.totalModules * 100);
        }
    },

    mounted() { this.loadConfig(); },

    beforeDestroy() { this.stopPolling(); },

    methods: {
        async loadConfig() {
            this.loadingConfig = true;
            this.error = '';
            try {
                const cfg = await get(API + '/config');
                if (!cfg || !Array.isArray(cfg.checks)) throw new Error('配置格式错误');
                this.checks = cfg.checks;
                this.threadCount = cfg.threadCount || 4;
                const sel = {};
                const mc = {};
                cfg.checks.forEach(m => {
                    sel[m.id] = m.enabled !== false;
                    if (m.configFields) {
                        mc[m.id] = {};
                        (m.configFields || []).forEach(f => { mc[m.id][f.key] = f.value; });
                    }
                });
                this.selected = sel;
                this.moduleConfig = mc;
            } catch (e) {
                this.error = '加载配置失败：' + (e.message || e);
            } finally {
                this.loadingConfig = false;
            }
        },

        toggleAll(on) {
            const sel = {};
            this.checks.forEach(m => { sel[m.id] = on; });
            this.selected = sel;
        },

        fieldValue(moduleId, key) {
            const m = this.moduleConfig[moduleId];
            return m ? m[key] : '';
        },

        setField(moduleId, key, value, type) {
            if (!this.moduleConfig[moduleId]) this.moduleConfig[moduleId] = {};
            this.moduleConfig[moduleId][key] = type === 'list'
                ? String(value || '').split(',').map(s => s.trim()).filter(Boolean)
                : value;
        },

        fieldStr(moduleId, key) {
            const v = this.fieldValue(moduleId, key);
            return Array.isArray(v) ? v.join(', ') : (v == null ? '' : String(v));
        },

        async startCheck() {
            if (this.selectedCount === 0) { this.error = '请至少选择一个检查模块'; return; }
            this.error = '';
            this.running = true;
            this.activeView = 'running';
            this.status = null;
            this.elapsed = 0;
            this.startTime = Date.now();
            this.startElapsedTimer();
            const checks = this.checks.filter(m => this.selected[m.id]).map(m => m.id);
            try {
                const res = await post(API + '/run', {
                    checks,
                    threadCount: Number(this.threadCount) || 4,
                    moduleConfig: this.moduleConfig
                });
                if (!res || !res.success || !res.taskId) throw new Error((res && res.error) || '启动失败');
                this.taskId = res.taskId;
                this.startPolling();
            } catch (e) {
                this.error = '启动失败：' + (e.message || e);
                this.running = false;
                this.stopElapsedTimer();
            }
        },

        startElapsedTimer() {
            this.stopElapsedTimer();
            this.elapsedTimer = setInterval(() => {
                this.elapsed = Math.floor((Date.now() - this.startTime) / 1000);
            }, 1000);
        },

        stopElapsedTimer() {
            if (this.elapsedTimer) { clearInterval(this.elapsedTimer); this.elapsedTimer = null; }
        },

        startPolling() {
            this.stopPolling();
            const tick = async () => {
                try {
                    const s = await get(API + '/status', { taskId: this.taskId });
                    if (!s || !s.success) throw new Error((s && s.error) || '状态查询失败');
                    this.status = s;
                    const state = String(s.state || '').toLowerCase();
                    if (state === 'completed' || state === 'finished' || state === 'done' ||
                        state === 'cancelled' || state === 'canceled' || state === 'failed' ||
                        (s.totalModules && s.completedModules >= s.totalModules && state !== 'running')) {
                        this.running = false;
                        this.stopPolling();
                        this.stopElapsedTimer();
                        this.activeView = 'result';
                        return;
                    }
                } catch (e) {
                    this.error = '状态查询失败：' + (e.message || e);
                }
                if (this.running) this.timer = setTimeout(tick, 1200);
            };
            tick();
        },

        stopPolling() {
            if (this.timer) { clearTimeout(this.timer); this.timer = null; }
        },

        async cancel() {
            if (!this.taskId) return;
            try {
                await get(API + '/cancel', { taskId: this.taskId });
                this.running = false;
                this.stopPolling();
                this.stopElapsedTimer();
            } catch (e) {
                this.error = '取消失败：' + (e.message || e);
            }
        },

        fmtTime(ms) {
            if (ms == null) return '-';
            const s = Math.floor(ms / 1000);
            const m = Math.floor(s / 60);
            return (m > 0 ? m + '分' : '') + (s % 60) + '秒';
        },

        fmtClock(sec) {
            const m = Math.floor(sec / 60), s = sec % 60;
            return String(m).padStart(2, '0') + ':' + String(s).padStart(2, '0');
        },

        stateLabel(state) {
            const map = { running: '运行中', completed: '完成', finished: '完成', done: '完成',
                cancelled: '已取消', canceled: '已取消', failed: '失败', pending: '等待', success: '成功' };
            return map[String(state || '').toLowerCase()] || state || '-';
        },

        findingStatus(f) {
            const s = String((f && f.status) || '');
            if (s.includes('合规') || s.includes('信息')) return 'ok';
            if (s.includes('严重') || s.includes('高危') || s.includes('高风险')) return 'bad';
            return 'warn';
        },

        exportReport(type) {
            window.open(apiUrl(API + '/export/' + type), '_blank');
        },

        backToConfig() {
            this.activeView = 'config';
            this.status = null;
        }
    },

    template: `
        <div class="sc-page">
            <div class="sc-toolbar">
                <div class="sc-tabs">
                    <button class="sc-tab" :class="{active: activeView==='config'}" @click="activeView='config'">检测配置</button>
                    <button class="sc-tab" :class="{active: activeView==='running'}" :disabled="!running && !status" @click="activeView='running'">运行进度</button>
                    <button class="sc-tab" :class="{active: activeView==='result'}" :disabled="!status" @click="activeView='result'">检查结果</button>
                </div>
                <div class="sc-toolbar-right">
                    <span v-if="running" class="sc-running-badge">● 运行中 {{ fmtClock(elapsed) }}</span>
                    <button v-if="running" class="face-btn xs" @click="cancel">取消</button>
                    <button class="face-btn xs primary" :disabled="running || selectedCount===0" @click="startCheck">▶ 开始检测</button>
                </div>
            </div>

            <div class="sc-error" v-if="error">{{ error }}</div>

            <!-- 配置视图 -->
            <div class="sc-view" v-if="activeView==='config'">
                <div class="sc-loading" v-if="loadingConfig">加载配置中...</div>
                <div v-else>
                    <div class="sc-config-head">
                        <label><input type="checkbox" :checked="selectedCount===checks.length" @change="toggleAll($event.target.checked)"> 全选</label>
                        <span class="sc-muted">已选 {{ selectedCount }} 项 · 预计 {{ estimatedSeconds }} 秒</span>
                        <label class="sc-thread">线程数 <input type="number" min="1" max="32" v-model.number="threadCount"></label>
                    </div>
                    <div class="sc-modules">
                        <div class="sc-module" v-for="m in checks" :key="m.id" :class="{off: !selected[m.id]}">
                            <div class="sc-module-head">
                                <label class="sc-module-title">
                                    <input type="checkbox" v-model="selected[m.id]">
                                    <span class="sc-module-icon">{{ m.icon }}</span>
                                    <span>{{ m.name }}</span>
                                </label>
                                <span class="sc-muted">约 {{ m.estimatedSeconds }}s</span>
                            </div>
                            <div class="sc-fields" v-if="m.configFields && m.configFields.length && selected[m.id]">
                                <div class="sc-field" v-for="f in m.configFields" :key="f.key">
                                    <label :title="f.hint">{{ f.label }}</label>
                                    <input :value="fieldStr(m.id, f.key)"
                                           @change="setField(m.id, f.key, $event.target.value, f.type)"
                                           :placeholder="f.hint || ''">
                                </div>
                            </div>
                        </div>
                    </div>
                </div>
            </div>

            <!-- 运行进度视图 -->
            <div class="sc-view" v-else-if="activeView==='running'">
                <div class="sc-progress-card" v-if="status">
                    <div class="sc-progress-top">
                        <span>任务 {{ status.taskId }}</span>
                        <span class="sc-state">{{ stateLabel(status.state) }}</span>
                    </div>
                    <div class="sc-progress-bar"><div class="sc-progress-fill" :style="{width: progressPct + '%'}"></div></div>
                    <div class="sc-progress-meta">
                        已完成 {{ status.completedModules || 0 }} / {{ status.totalModules || 0 }} · {{ fmtClock(elapsed) }}
                    </div>
                    <div class="sc-run-modules">
                        <div class="sc-run-module" v-for="m in status.modules" :key="m.checkId">
                            <span class="sc-run-dot" :class="m.state"></span>
                            <span class="sc-run-name">{{ m.checkName }}</span>
                            <span class="sc-run-state">{{ stateLabel(m.state) }}</span>
                            <span class="sc-run-time" v-if="m.durationMs != null">{{ fmtTime(m.durationMs) }}</span>
                            <span class="sc-run-find" v-if="m.findingCount">{{ m.findingCount }} 项</span>
                            <span class="sc-run-file sc-muted" v-if="m.currentFile">{{ m.currentFile }}</span>
                        </div>
                    </div>
                </div>
                <div class="sc-loading" v-else>等待任务启动...</div>
            </div>

            <!-- 结果视图 -->
            <div class="sc-view" v-else-if="activeView==='result'">
                <div v-if="status">
                    <div class="sc-summary" v-if="status.summary">
                        <div class="sc-stat"><span class="sc-stat-num ok">{{ status.summary.ok || 0 }}</span><span>合规</span></div>
                        <div class="sc-stat"><span class="sc-stat-num warn">{{ status.summary.warn || 0 }}</span><span>警告</span></div>
                        <div class="sc-stat"><span class="sc-stat-num bad">{{ status.summary.bad || 0 }}</span><span>严重</span></div>
                        <div class="sc-stat"><span class="sc-stat-num info">{{ status.summary.info || 0 }}</span><span>信息</span></div>
                        <button class="face-btn xs" @click="exportReport('html')">导出HTML</button>
                        <button class="face-btn xs" @click="exportReport('csv')">导出CSV</button>
                        <button class="face-btn xs" @click="exportReport('json')">导出JSON</button>
                    </div>
                    <div class="sc-results">
                        <div class="sc-result-module" v-for="m in status.modules" :key="m.checkId">
                            <div class="sc-result-title">{{ m.checkName }} <span class="sc-muted">({{ m.findingCount || 0 }} 项)</span></div>
                            <div class="sc-findings" v-if="m.findings && m.findings.length">
                                <div class="sc-finding" v-for="(f, fi) in m.findings" :key="fi" :class="findingStatus(f)">
                                    <span class="sc-finding-status">{{ f.status }}</span>
                                    <span class="sc-finding-title">{{ f.title || f.message || f.name }}</span>
                                    <span class="sc-finding-detail sc-muted" v-if="f.detail || f.description">{{ f.detail || f.description }}</span>
                                </div>
                            </div>
                            <div class="sc-muted sc-no-find" v-else>未发现问题</div>
                        </div>
                    </div>
                </div>
                <div class="sc-loading" v-else>暂无检查结果</div>
            </div>
        </div>
    `,

    style: `
        .sc-page { padding: 4px; }
        .sc-toolbar { display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px; border-bottom: 1px solid var(--border, #2a3441); padding-bottom: 10px; }
        .sc-tabs { display: flex; gap: 6px; }
        .sc-tab { padding: 7px 14px; border: none; background: transparent; color: var(--text-dim, #8b9bb0); cursor: pointer; border-radius: 6px; font-size: 13px; }
        .sc-tab.active { background: var(--accent, #3b82f6); color: #fff; }
        .sc-tab:disabled { opacity: .4; cursor: not-allowed; }
        .sc-toolbar-right { display: flex; align-items: center; gap: 8px; }
        .face-btn.xs { padding: 6px 12px; font-size: 12px; border-radius: 6px; border: 1px solid var(--border, #2a3441); background: var(--bg-btn, #222c3a); color: var(--text, #dbe4f0); cursor: pointer; }
        .face-btn.xs.primary { background: var(--accent, #3b82f6); border-color: var(--accent, #3b82f6); color: #fff; }
        .face-btn.xs:disabled { opacity: .5; cursor: not-allowed; }
        .sc-running-badge { color: #4ade80; font-size: 12px; }
        .sc-error { padding: 10px 12px; margin-bottom: 10px; border-radius: 8px; background: rgba(248,113,113,.12); color: #f87171; font-size: 13px; }
        .sc-loading { padding: 40px; text-align: center; color: var(--text-dim, #8b9bb0); }
        .sc-muted { color: var(--text-dim, #8b9bb0); font-size: 12px; }
        .sc-config-head { display: flex; align-items: center; gap: 16px; padding: 10px 12px; background: var(--bg-head, #1a2230); border-radius: 8px; margin-bottom: 12px; font-size: 13px; }
        .sc-thread { margin-left: auto; }
        .sc-thread input { width: 60px; padding: 4px 8px; background: var(--bg-input, #0f1420); border: 1px solid var(--border, #2a3441); border-radius: 5px; color: var(--text, #dbe4f0); }
        .sc-modules { display: grid; grid-template-columns: repeat(auto-fill, minmax(320px, 1fr)); gap: 10px; }
        .sc-module { border: 1px solid var(--border, #2a3441); border-radius: 10px; padding: 12px; background: var(--bg-card, #141922); opacity: 1; }
        .sc-module.off { opacity: .55; }
        .sc-module-head { display: flex; align-items: center; justify-content: space-between; }
        .sc-module-title { display: flex; align-items: center; gap: 8px; font-weight: 600; cursor: pointer; }
        .sc-module-icon { font-size: 18px; }
        .sc-fields { margin-top: 10px; padding-top: 10px; border-top: 1px dashed var(--border, #2a3441); display: flex; flex-direction: column; gap: 8px; }
        .sc-field { display: flex; align-items: center; gap: 8px; font-size: 12px; }
        .sc-field label { min-width: 120px; color: var(--text-dim, #8b9bb0); }
        .sc-field input { flex: 1; padding: 5px 8px; background: var(--bg-input, #0f1420); border: 1px solid var(--border, #2a3441); border-radius: 5px; color: var(--text, #dbe4f0); }
        .sc-progress-card { border: 1px solid var(--border, #2a3441); border-radius: 10px; padding: 16px; background: var(--bg-card, #141922); }
        .sc-progress-top { display: flex; justify-content: space-between; margin-bottom: 10px; font-size: 13px; }
        .sc-state { color: var(--accent, #3b82f6); font-weight: 600; }
        .sc-progress-bar { height: 8px; background: var(--bg-input, #0f1420); border-radius: 4px; overflow: hidden; }
        .sc-progress-fill { height: 100%; background: var(--accent, #3b82f6); transition: width .3s; }
        .sc-progress-meta { margin: 8px 0 14px; color: var(--text-dim, #8b9bb0); font-size: 12px; }
        .sc-run-modules { display: flex; flex-direction: column; gap: 6px; }
        .sc-run-module { display: flex; align-items: center; gap: 10px; padding: 8px 10px; border-radius: 6px; background: var(--bg-head, #1a2230); font-size: 12px; }
        .sc-run-dot { width: 8px; height: 8px; border-radius: 50%; background: var(--text-dim, #8b9bb0); }
        .sc-run-dot.running { background: #3b82f6; animation: sc-pulse 1s infinite; }
        .sc-run-dot.completed, .sc-run-dot.success, .sc-run-dot.finished { background: #4ade80; }
        .sc-run-dot.failed, .sc-run-dot.error { background: #f87171; }
        @keyframes sc-pulse { 50% { opacity: .3; } }
        .sc-run-name { flex: 1; font-weight: 600; }
        .sc-run-state { color: var(--accent, #3b82f6); }
        .sc-run-time, .sc-run-find { color: var(--text-dim, #8b9bb0); }
        .sc-run-file { max-width: 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
        .sc-summary { display: flex; align-items: center; gap: 16px; padding: 12px; background: var(--bg-head, #1a2230); border-radius: 8px; margin-bottom: 12px; }
        .sc-stat { display: flex; flex-direction: column; align-items: center; font-size: 12px; color: var(--text-dim, #8b9bb0); }
        .sc-stat-num { font-size: 20px; font-weight: 700; }
        .sc-stat-num.ok { color: #4ade80; } .sc-stat-num.warn { color: #fbbf24; }
        .sc-stat-num.bad { color: #f87171; } .sc-stat-num.info { color: #60a5fa; }
        .sc-results { display: flex; flex-direction: column; gap: 10px; }
        .sc-result-module { border: 1px solid var(--border, #2a3441); border-radius: 8px; padding: 12px; }
        .sc-result-title { font-weight: 600; margin-bottom: 8px; }
        .sc-findings { display: flex; flex-direction: column; gap: 4px; }
        .sc-finding { display: flex; align-items: center; gap: 10px; padding: 6px 8px; border-radius: 5px; font-size: 12px; background: var(--bg-head, #1a2230); }
        .sc-finding.ok { border-left: 3px solid #4ade80; }
        .sc-finding.warn { border-left: 3px solid #fbbf24; }
        .sc-finding.bad { border-left: 3px solid #f87171; }
        .sc-finding-status { min-width: 48px; color: var(--text-dim, #8b9bb0); }
        .sc-finding-title { flex: 1; }
        .sc-finding-detail { max-width: 50%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
        .sc-no-find { padding: 8px; }
    `
};
