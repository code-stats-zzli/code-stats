/**
 * 系统检查
 * 配置 → 运行（实时进度 + 当前文件）→ 结果（分组 + 导出）
 */
import { get, post } from '../utils/http.js';
import { PageShell } from './common/PageShell.js';
import { Message } from '../../vue/ui/feedback.js';

export const SystemCheck = {
    components: { PageShell },
    template: `
        <page-shell title="🛡️ 系统检查" sub="模块化检查 / 实时进度 / 结果导出">
            <template #actions>
                <button v-if="phase==='config'" class="cs-btn primary" @click="startCheck">🚀 开始检查</button>
                <button v-if="phase==='running'" class="cs-btn" style="color:#ef4444;" @click="cancelCheck">⏹ 停止</button>
                <button v-if="phase==='result'" class="cs-btn" @click="backToConfig">↩ 返回配置</button>
            </template>

            <div style="flex:1;display:flex;flex-direction:column;min-height:0;padding:12px 16px;gap:12px;">
                <!-- 配置区 -->
                <div v-if="phase==='config'" class="sc-scroll">
                    <div class="sc-section">
                        <div class="sc-section-title">⚙️ 全局参数</div>
                        <div class="sc-form-row">
                            <label>并发线程数</label>
                            <input class="cs-input" type="number" style="width:100px;"
                                   v-model.number="threadCount" min="1" max="16" />
                        </div>
                    </div>
                    <div class="sc-section">
                        <div class="sc-section-title">
                            📋 检查模块
                            <span style="font-size:12px;color:#64748b;font-weight:normal;">
                                勾选模块，展开可调整详细参数
                            </span>
                        </div>
                        <div v-for="m in modules" :key="m.id" class="sc-module" :class="{disabled: !m.enabled}">
                            <div class="sc-module-head" @click="toggleModule(m.id)">
                                <input type="checkbox" :checked="m.enabled"
                                       @click.stop
                                       @change="onToggleEnabled(m, $event)" />
                                <span class="sc-module-icon">{{m.icon || '📦'}}</span>
                                <span class="sc-module-name">{{m.name || m.id}}</span>
                                <span class="sc-module-time">⏱ ~{{m.estimatedSeconds || 5}}s</span>
                                <span class="sc-module-arrow">{{expandedModule === m.id ? '▼' : '▶'}}</span>
                            </div>
                            <div v-if="expandedModule === m.id" class="sc-module-body">
                                <div v-if="!m.configFields || !m.configFields.length" class="sc-empty-small">
                                    该模块无额外配置项
                                </div>
                                <div v-for="f in m.configFields" :key="f.key" class="sc-field">
                                    <label>{{f.label}}</label>
                                    <input class="cs-input" :value="getConfigValue(m.id, f)"
                                           @input="onConfigInput(m.id, f, $event)" />
                                    <div v-if="f.hint" class="sc-field-hint">{{f.hint}}</div>
                                </div>
                            </div>
                        </div>
                    </div>
                </div>

                <!-- 运行区 -->
                <div v-if="phase==='running'" style="flex:1;display:flex;flex-direction:column;min-height:0;">
                    <div class="sc-run-bar">
                        <div>
                            <div class="sc-run-timer">{{elapsedText}}</div>
                            <div style="font-size:12px;color:#64748b;margin-top:4px;">
                                已完成 {{completed}} / {{modules.length}} 个模块
                            </div>
                        </div>
                        <div class="sc-run-progress">
                            <div class="sc-run-progress-fill" :style="{width: progressPct + '%'}"></div>
                        </div>
                    </div>
                    <div class="sc-run-list">
                        <div v-for="m in modules" :key="m.id" class="sc-run-item">
                            <div class="sc-run-item-head">
                                <span class="sc-run-icon">{{statusIcon(m._status)}}</span>
                                <span class="sc-run-name">{{m.name || m.id}}</span>
                                <span class="sc-run-time">{{m._durationText || ''}}</span>
                            </div>
                            <div v-if="m._status === 'RUNNING' && m._currentFile" class="sc-run-file">
                                📄 {{m._currentFile}}
                            </div>
                        </div>
                    </div>
                </div>

                <!-- 结果区 -->
                <div v-if="phase==='result'" class="sc-scroll">
                    <div class="sc-summary">
                        <div class="sc-sum-item sc-sum-ok"><span>合规</span><span class="num">{{summary.ok || 0}}</span></div>
                        <div class="sc-sum-item sc-sum-bad"><span>不合规</span><span class="num">{{summary.bad || 0}}</span></div>
                        <div class="sc-sum-item sc-sum-warn"><span>警告</span><span class="num">{{summary.warn || 0}}</span></div>
                        <div class="sc-sum-item sc-sum-info"><span>信息</span><span class="num">{{summary.info || 0}}</span></div>
                        <div class="sc-sum-item"><span>耗时</span><span class="num">{{elapsedText}}</span></div>
                    </div>
                    <div class="sc-export-bar">
                        <button class="cs-btn" @click="exportResult('html')">📄 HTML</button>
                        <button class="cs-btn" @click="exportResult('csv')">📊 CSV</button>
                        <button class="cs-btn" @click="exportResult('json')">📋 JSON</button>
                    </div>
                    <div v-for="(r, ri) in results" :key="ri" class="sc-result-group">
                        <div class="sc-result-head" @click="toggleGroup(r.checkId)">
                            <span class="arrow">{{collapsedGroups.has(r.checkId) ? '▶' : '▼'}}</span>
                            <span class="title">{{r.checkName || r.checkId}}</span>
                            <span class="meta">✅ {{(r.durationMs/1000).toFixed(2)}}s · {{(r.findings || []).length}} 条</span>
                        </div>
                        <div v-if="!collapsedGroups.has(r.checkId)" class="sc-result-body">
                            <div v-if="!r.success" style="color:#ef4444;padding:8px;">
                                ❌ {{r.errorMessage || '执行失败'}}
                            </div>
                            <div v-else-if="!r.findings || !r.findings.length" style="color:#94a3b8;padding:8px;">
                                无数据
                            </div>
                            <div v-else v-for="(f, fi) in r.findings" :key="fi" class="sc-finding">
                                <span :class="'sc-finding-status sc-status-' + (f.status || '信息')">{{f.status}}</span>
                                <div class="sc-finding-body">
                                    <div class="sc-finding-item">{{f.item}}</div>
                                    <div class="sc-finding-detail">{{f.detail}}</div>
                                    <div v-if="f.suggestion" class="sc-finding-suggest">💡 {{f.suggestion}}</div>
                                </div>
                            </div>
                        </div>
                    </div>
                </div>
            </div>
        </page-shell>
    `,
    data() {
        return {
            phase: 'config',
            threadCount: 4,
            modules: [],
            expandedModule: null,
            configValues: {},
            // 运行
            taskId: null,
            completed: 0,
            elapsedSec: 0,
            _poll: null,
            _timer: null,
            // 结果
            results: [],
            summary: {},
            collapsedGroups: new Set()
        };
    },
    computed: {
        elapsedText() {
            const s = this.elapsedSec;
            if (s < 60) return s.toFixed(1) + 's';
            const m = Math.floor(s / 60);
            return m + 'm ' + (s % 60).toFixed(0) + 's';
        },
        progressPct() {
            if (!this.modules.length) return 0;
            return Math.round(this.completed / this.modules.length * 100);
        }
    },
    methods: {
        statusIcon(s) {
            return { PENDING: '⚪', RUNNING: '🔄', SUCCESS: '✅', FAILED: '❌', CANCELLED: '⏹' }[s] || '⚪';
        },
        async loadConfig() {
            try {
                const cfg = await get('/systemcheck/api/config');
                if (cfg && cfg.checks) {
                    this.modules = cfg.checks.map(m => ({
                        ...m,
                        enabled: m.enabled !== false,
                        _status: 'PENDING',
                        _durationText: '',
                        _currentFile: ''
                    }));
                    this.threadCount = cfg.threadCount || 4;
                    // 初始化 configValues
                    this.modules.forEach(m => {
                        const fields = m.configFields || [];
                        fields.forEach(f => {
                            const k = m.id + '::' + f.key;
                            this.configValues[k] = f.value;
                        });
                    });
                } else {
                    Message.error('加载配置失败');
                }
            } catch (e) {
                Message.error('加载配置失败：' + e.message);
            }
        },
        toggleModule(id) {
            this.expandedModule = this.expandedModule === id ? null : id;
        },
        onToggleEnabled(m, e) {
            m.enabled = e.target.checked;
        },
        getConfigValue(mid, f) {
            const k = mid + '::' + f.key;
            const v = this.configValues[k];
            if (v == null) return '';
            if (Array.isArray(v)) return v.join(', ');
            return v;
        },
        onConfigInput(mid, f, e) {
            const k = mid + '::' + f.key;
            this.configValues[k] = e.target.value;
        },
        async startCheck() {
            const enabled = this.modules.filter(m => m.enabled).map(m => m.id);
            if (!enabled.length) {
                Message.warning('请勾选至少一个模块');
                return;
            }
            // 收集 moduleConfig
            const moduleConfig = {};
            this.modules.forEach(m => {
                if (!m.enabled) return;
                const fields = m.configFields || [];
                const obj = {};
                let has = false;
                fields.forEach(f => {
                    const k = m.id + '::' + f.key;
                    let v = this.configValues[k];
                    if (v == null || v === '') return;
                    if (Array.isArray(v)) v = v;
                    else if (f.type === 'number') v = Number(v);
                    else if (f.type === 'list') v = String(v).split(',').map(s => s.trim()).filter(Boolean);
                    obj[f.key] = v;
                    has = true;
                });
                if (has) moduleConfig[m.id] = obj;
            });

            try {
                const d = await post('/systemcheck/api/run', {
                    checks: enabled, threadCount: this.threadCount, moduleConfig
                });
                if (d && d.success) {
                    this.taskId = d.taskId;
                    this.phase = 'running';
                    this.completed = 0;
                    this.elapsedSec = 0;
                    this.modules.forEach(m => {
                        m._status = m.enabled ? 'PENDING' : 'SKIP';
                        m._durationText = '';
                        m._currentFile = '';
                    });
                    this.startTimers();
                } else {
                    Message.error('启动失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('启动失败：' + e.message);
            }
        },
        startTimers() {
            this.stopTimers();
            const t0 = Date.now();
            this._timer = setInterval(() => {
                this.elapsedSec = (Date.now() - t0) / 1000;
            }, 200);
            this._poll = setInterval(() => this.pollStatus(), 1000);
        },
        stopTimers() {
            if (this._poll) { clearInterval(this._poll); this._poll = null; }
            if (this._timer) { clearInterval(this._timer); this._timer = null; }
        },
        async pollStatus() {
            if (!this.taskId) return;
            try {
                const s = await get('/systemcheck/api/status', { taskId: this.taskId });
                if (!s || !s.success) return;
                this.completed = s.completedModules || 0;
                (s.modules || []).forEach(sm => {
                    const m = this.modules.find(x => x.id === sm.checkId);
                    if (!m) return;
                    m._status = sm.state;
                    m._durationText = sm.durationMs ? (sm.durationMs / 1000).toFixed(2) + 's' : '';
                    m._currentFile = sm.currentFile || '';
                });
                if (s.state !== 'RUNNING') {
                    this.stopTimers();
                    if (s.state === 'CANCELLED') {
                        Message.warning('检查已取消');
                        this.phase = 'config';
                    } else if (s.state === 'ERROR') {
                        Message.error('检查失败：' + (s.errorMessage || '未知'));
                        this.phase = 'config';
                    } else {
                        this.results = s.results || [];
                        this.summary = s.summary || {};
                        this.elapsedSec = s.elapsedSeconds || this.elapsedSec;
                        this.phase = 'result';
                    }
                }
            } catch (e) {
                console.warn('[SystemCheck] 轮询失败', e);
            }
        },
        async cancelCheck() {
            if (!this.taskId) return;
            try {
                await post('/systemcheck/api/cancel?taskId=' + encodeURIComponent(this.taskId));
            } catch (e) {
                console.warn(e);
            }
        },
        toggleGroup(id) {
            if (this.collapsedGroups.has(id)) this.collapsedGroups.delete(id);
            else this.collapsedGroups.add(id);
        },
        backToConfig() {
            this.phase = 'config';
            this.results = [];
            this.summary = {};
            this.collapsedGroups.clear();
        },
        exportResult(fmt) {
            const url = window.apiUrl('/systemcheck/api/export/' + fmt);
            window.open(url, '_blank');
        }
    },
    mounted() { this.loadConfig(); },
    beforeDestroy() { this.stopTimers(); },
    style: `
        .sc-scroll { flex: 1; min-height: 0; overflow-y: auto; }
        .sc-section {
            background: rgba(255,255,255,0.6);
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 12px;
            padding: 14px 18px;
            margin-bottom: 14px;
        }
        .sc-section-title {
            font-size: 14px; font-weight: 600;
            color: #0066ff; margin-bottom: 10px;
        }
        .sc-form-row {
            display: flex; gap: 10px; align-items: center;
        }
        .sc-form-row label { font-size: 13px; }
        .sc-module {
            background: #fff;
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 10px;
            margin-bottom: 8px;
            overflow: hidden;
        }
        .sc-module.disabled { opacity: 0.6; }
        .sc-module-head {
            display: flex; align-items: center; gap: 10px;
            padding: 10px 14px;
            cursor: pointer;
            user-select: none;
        }
        .sc-module-head:hover { background: rgba(0,102,255,0.03); }
        .sc-module-head input[type="checkbox"] {
            width: 16px; height: 16px; accent-color: #0066ff;
        }
        .sc-module-icon { font-size: 18px; }
        .sc-module-name { flex: 1; font-weight: 600; font-size: 13px; }
        .sc-module-time { font-size: 11px; color: #f59e0b; }
        .sc-module-arrow { font-size: 10px; color: #94a3b8; }
        .sc-module-body {
            padding: 8px 14px 14px 44px;
            border-top: 1px dashed rgba(0,102,255,0.15);
            background: #fafbff;
        }
        .sc-field { margin-bottom: 10px; }
        .sc-field label {
            display: block; font-size: 12px;
            font-weight: 600; margin-bottom: 4px;
        }
        .sc-field-hint {
            font-size: 11px; color: #94a3b8;
            margin-top: 3px; font-style: italic;
        }
        .sc-empty-small {
            font-size: 12px; color: #94a3b8;
            padding: 6px 0;
        }

        /* 运行区 */
        .sc-run-bar {
            display: flex; gap: 20px; align-items: center;
            padding: 16px 20px;
            background: rgba(255,255,255,0.6);
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 12px;
            margin-bottom: 14px;
        }
        .sc-run-timer {
            font-size: 26px; font-weight: 700;
            color: #0066ff; font-family: monospace;
        }
        .sc-run-progress {
            flex: 1; height: 8px;
            background: #e2e8f0; border-radius: 4px;
            overflow: hidden;
        }
        .sc-run-progress-fill {
            height: 100%;
            background: linear-gradient(90deg, #0066ff, #7c3aed);
            transition: width 0.3s;
        }
        .sc-run-list {
            flex: 1; min-height: 0; overflow-y: auto;
            display: flex; flex-direction: column; gap: 6px;
        }
        .sc-run-item {
            background: #fff;
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 8px;
            padding: 8px 12px;
        }
        .sc-run-item-head {
            display: flex; align-items: center; gap: 10px;
        }
        .sc-run-icon { font-size: 14px; }
        .sc-run-name { flex: 1; font-size: 13px; }
        .sc-run-time { font-size: 11px; color: #64748b; font-family: monospace; }
        .sc-run-file {
            font-size: 11.5px; color: #64748b;
            font-family: monospace;
            padding: 3px 0 0 24px;
            overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
        }

        /* 结果区 */
        .sc-summary {
            display: flex; gap: 12px; flex-wrap: wrap;
            margin-bottom: 12px;
        }
        .sc-sum-item {
            background: #fff;
            border: 1px solid #e2e8f0;
            border-radius: 10px;
            padding: 10px 16px;
            min-width: 100px;
            font-size: 12px; color: #64748b;
        }
        .sc-sum-item .num {
            display: block; font-size: 22px; font-weight: 700;
            color: #0066ff; margin-top: 4px;
        }
        .sc-sum-ok .num { color: #22c55e; }
        .sc-sum-bad .num { color: #ef4444; }
        .sc-sum-warn .num { color: #f59e0b; }
        .sc-sum-info .num { color: #64748b; }
        .sc-export-bar { display: flex; gap: 8px; margin-bottom: 12px; }
        .sc-result-group {
            background: #fff;
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 10px;
            margin-bottom: 8px;
            overflow: hidden;
        }
        .sc-result-head {
            display: flex; align-items: center; gap: 10px;
            padding: 10px 14px;
            cursor: pointer;
            user-select: none;
        }
        .sc-result-head:hover { background: rgba(0,102,255,0.04); }
        .sc-result-head .arrow { font-size: 10px; color: #64748b; }
        .sc-result-head .title { flex: 1; font-weight: 600; color: #0066ff; font-size: 13.5px; }
        .sc-result-head .meta { font-size: 11.5px; color: #64748b; font-family: monospace; }
        .sc-result-body {
            border-top: 1px solid #f1f5f9;
            padding: 8px 14px;
        }
        .sc-finding {
            display: flex; gap: 10px; padding: 8px 0;
            border-bottom: 1px solid #f8fafc;
            align-items: flex-start;
        }
        .sc-finding:last-child { border-bottom: none; }
        .sc-finding-status {
            display: inline-block;
            padding: 1px 8px; border-radius: 10px;
            font-size: 11px; font-weight: 600;
            min-width: 56px; text-align: center;
            flex-shrink: 0;
        }
        .sc-status-合规 { background: #d4f4dd; color: #1a7f37; }
        .sc-status-不合规 { background: #fee2e2; color: #c62828; }
        .sc-status-警告 { background: #fef3c7; color: #b45309; }
        .sc-status-信息 { background: #e2e8f0; color: #57606a; }
        .sc-finding-body { flex: 1; min-width: 0; }
        .sc-finding-item { font-weight: 600; font-size: 13px; }
        .sc-finding-detail {
            font-family: monospace; font-size: 12px;
            color: #475569; margin-top: 3px;
            word-break: break-all;
        }
        .sc-finding-suggest {
            font-size: 12px; color: #0969da;
            margin-top: 4px;
        }
    `
};