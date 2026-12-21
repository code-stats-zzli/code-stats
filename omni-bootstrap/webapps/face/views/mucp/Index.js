/**
 * MUCP 统一接入协议（SimpleVue 标准组件版）
 *
 * 按 omni-dev demo/mucp 真实功能 1:1 重写四个板块：
 *   - 端口探测：本机/自定义IP/网段 + 端口策略 + 批量探测 + 进度/日志/结果表
 *   - 指纹识别：地址 → 系统/认证/依据（zprobe 流程）
 *   - 场景测试：WEB/DATABASE/SSH/MAIL 配置 → 探测 → 连接测试 → 能力调用
 *   - 在线试跑：直接请求 /mucp/api/* + 完整链路 probe→connect→invoke→close
 * 全部用 v-for/v-if/v-show + data/methods，标准组件实现。
 */
import { mucpApi, unwrap, apiUrl } from '../_api/index.js';
import demoCss from './demo.js';

function esc(s) {
    return String(s == null ? '' : s).replace(/&/g, '&amp;').replace(/</g, '&lt;')
        .replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}
function fmt(data) { return JSON.stringify(data, null, 2); }
function errText(err) {
    if (!err) return '未知错误';
    if (typeof err === 'string') return err;
    if (err.type || err.code) return (err.type || err.code) + ' · ' + (err.message || '');
    return err.message || fmt(err);
}

// zprobe 流程可视化（与 demo MucpZprobeView 一致）
function zprobeHtml(z) {
    if (!z) return '';
    const layerName = { L0: '守卫', L1: '照形', L2: '照性', L3: '补照', L4: '尽力照', L5: '归明' };
    const ok = z.success === true;
    let html = '<div class="mp-zp"><div class="mp-zp-head"><b>统一底层探测 · zprobe（照形→照性→补照→尽力照→归明）</b>' +
        '<span class="mp-zp-state ' + (ok ? 'ok' : 'err') + '">' + (ok ? '完成' : '失败') + '</span></div>';
    if (ok) {
        html += '<div class="mp-zp-sum">' +
            '<span>服务 <b>' + esc(z.serviceType || '-') + '</b></span>' +
            '<span>认证 <b>' + esc(z.authMode || '-') + '</b></span>' +
            '<span>授权策略 <b>' + esc(z.authStrategy || '-') + '</b></span>' +
            '<span>置信度 <b>' + (z.overallConfidence == null ? '-' : Math.round(z.overallConfidence * 100) + '%') + '</b></span>' +
            (z.bestEffort ? '<span>尽力探测</span>' : '') + '</div>';
    } else if (z.error) {
        html += '<div class="mp-zp-conclusion">' + esc(errText(z.error)) + '</div>';
    }
    if (z.conclusion) html += '<div class="mp-zp-conclusion"><b>结论</b>' + esc(z.conclusion) + '</div>';
    const flow = z.flow || z.trace || [];
    if (flow.length) {
        const misses = flow.filter(s => /^未命中/.test(s.summary || ''));
        const key = flow.filter(s => !/^未命中/.test(s.summary || ''));
        html += '<div class="mp-zp-steps">';
        key.forEach((s, i) => {
            const layer = s.layer || 'L?';
            const phase = s.phase === 'interactive' ? '交互' : (layerName[layer] || layer);
            html += '<div class="mp-zp-step ' + esc(s.status || 'info') + '">' +
                '<span class="mp-zp-idx">' + (i + 1) + '</span>' +
                '<span class="mp-zp-layer">' + esc(phase) + '</span>' +
                '<span class="mp-zp-src">' + esc(s.source || '') + '</span>' +
                '<span class="mp-zp-summary">' + esc(s.summary || '') + '</span>' +
                (s.raw ? '<span class="mp-zp-raw">' + esc(s.raw) + '</span>' : '') + '</div>';
        });
        if (misses.length) {
            html += '<div class="mp-zp-foot">另探测 ' + misses.length + ' 个协议探针未命中：' +
                esc(misses.map(s => (s.source || '').replace(/^probe:/, '')).join('、')) + '</div>';
        }
        html += '</div>';
    }
    if (z.elapsedMs != null) html += '<div class="mp-zp-foot">耗时 ' + z.elapsedMs + ' ms</div>';
    html += '</div>';
    return html;
}

export const MucpModule = {
    name: 'mucp-module',
    data() {
        return {
            page: 'portscan',
            runtime: '探测中…',
            // ---- 端口探测 ----
            psMode: 'local',           // local | ip | range
            localAddrs: [],
            localAddr: '',
            localListen: true,
            localInfo: '',
            ipText: '',
            cidr: '',
            startIp: '',
            endIp: '',
            policy: 'common',
            customPorts: '',
            authorized: false,
            psRunning: false,
            psStep: '就绪',
            psProgress: 0,
            psStats: '等待开始',
            psLogs: '探测日志会实时显示在这里。',
            psResults: [],
            psFilter: '',
            psSort: 'port',
            // ---- 指纹识别 ----
            fpExamples: ['127.0.0.1:22', '127.0.0.1:3306', '127.0.0.1:8080', 'github.com:443'],
            fpAddress: '127.0.0.1:22',
            fpSummary: '',
            fpBasis: '探测后逐条列出端口规则、原始横幅、服务规则、字段来源与置信度。',
            fpResp: '点「探测」查看系统、认证与依据。',
            fpZprobe: '',
            // ---- 场景测试 ----
            scType: 'WEB',
            scForm: [],                // [{key,label,value,placeholder}]
            scSummary: '',
            scSessionId: '',
            scCaps: [],
            scProbeResp: '点「只读探测」查看系统、认证与依据。',
            scTestResp: '点「连接测试」查看会话授权摘要与验证结果。',
            scZprobe: '',
            // ---- 在线试跑 ----
            runUrl: '/mucp/api/catalog',
            runBody: '',
            runResp: '点「发送请求」或「跑完整链路」查看实时返回。',
            busy: false
        };
    },
    computed: {
        pages() {
            return [
                { key: 'portscan', label: '端口探测' },
                { key: 'fingerprint', label: '指纹识别' },
                { key: 'scenario', label: '场景测试' },
                { key: 'runner', label: '在线试跑' }
            ];
        },
        psFilteredResults() {
            let list = this.psResults.slice();
            if (this.psFilter) {
                const f = this.psFilter.toLowerCase();
                list = list.filter(r => [r.host, r.port, r.system, r.protocol, r.evidence]
                    .some(v => String(v == null ? '' : v).toLowerCase().indexOf(f) >= 0));
            }
            const key = this.psSort;
            list.sort((a, b) => {
                const av = a[key], bv = b[key];
                if (av == null) return 1; if (bv == null) return -1;
                return String(av).localeCompare(String(bv), undefined, { numeric: true });
            });
            return list;
        }
    },
    mounted() {
        this.loadLocal();
        this.loadRuntime();
        this.buildScenarioForm();
    },
    methods: {
        esc, fmt, errText,
        setPage(p) { this.page = p; },
        async loadRuntime() {
            try {
                const d = await unwrap(mucpApi.catalog());
                this.runtime = '运行时就绪 · ' + (Array.isArray(d) ? d.length : (d && d.modules ? d.modules.length : 0)) + ' 项能力';
            } catch (e) { this.runtime = '运行时不可用'; }
        },
        // ---- 端口探测 ----
        setPsMode(m) { this.psMode = m; },
        async loadLocal() {
            try {
                const d = await unwrap(mucpApi.get('/discover/api/local'));
                this.localAddrs = d.addresses || d.addrs || (Array.isArray(d) ? d : []);
                if (this.localAddrs.length) this.localAddr = this.localAddrs[0];
                this.localInfo = '本机主机：' + (d.host || '-') + ' · 地址数：' + this.localAddrs.length;
            } catch (e) { this.localInfo = '读取本机信息失败：' + e.message; }
        },
        portsFromPolicy() {
            const map = {
                common: '22,80,443,3306,8080,8443,6379,5432',
                web: '80,443,8080,8443,8000-8100',
                all: '1-65535'
            };
            if (this.policy === 'custom') return this.customPorts;
            return map[this.policy] || map.common;
        },
        targets() {
            if (this.psMode === 'local') return this.localAddr ? [this.localAddr] : [];
            if (this.psMode === 'ip') return this.ipText.split(',').map(s => s.trim()).filter(Boolean);
            // range: CIDR 或起止 IP
            if (this.cidr.trim()) return [this.cidr.trim()];
            if (this.startIp.trim() && this.endIp.trim()) return [this.startIp.trim() + '-' + this.endIp.trim()];
            return [];
        },
        async startProbe() {
            const targets = this.targets();
            if (!targets.length) { this.psLogs = '请先填写探测目标。'; return; }
            if (!this.authorized) { this.psLogs = '请勾选「我确认仅对授权目标探测」。'; return; }
            this.psRunning = true;
            this.psResults = [];
            this.psStep = '批量探测中…';
            this.psProgress = 0;
            this.psStats = '目标 ' + targets.length + ' 个 · 端口策略 ' + this.policy;
            this.psLogs = '开始探测 ' + targets.join(', ') + '\n';
            try {
                const res = await unwrap(mucpApi.probeBatch({
                    targets, ports: this.portsFromPolicy(), authorized: true
                }));
                const list = Array.isArray(res) ? res : (res && (res.results || res.targets || res.data)) || [];
                this.psResults = this.normalizeProbeResults(list);
                this.psProgress = 100;
                this.psStep = '完成';
                this.psStats = '发现 ' + this.psResults.length + ' 个服务';
                this.psLogs += '\n探测完成，发现 ' + this.psResults.length + ' 个服务。';
            } catch (e) {
                this.psStep = '失败';
                this.psLogs += '\n探测失败：' + e.message;
            } finally { this.psRunning = false; }
        },
        normalizeProbeResults(list) {
            const out = [];
            const walk = (x) => {
                if (!x) return;
                if (Array.isArray(x)) { x.forEach(walk); return; }
                if (typeof x === 'object') {
                    if (x.port != null || x.service || x.system) {
                        out.push({
                            host: x.host || x.ip || x.address || '',
                            port: x.port,
                            system: x.system || x.serviceType || x.service || '',
                            protocol: x.protocol || '',
                            evidence: x.evidence || x.banner || x.conclusion || ''
                        });
                    }
                    Object.keys(x).forEach(k => { if (typeof x[k] === 'object') walk(x[k]); });
                }
            };
            walk(list);
            return out;
        },
        stopProbe() { this.psRunning = false; this.psStep = '已停止'; },
        // ---- 指纹识别 ----
        async fpProbe() {
            if (!this.fpAddress.trim()) return;
            this.busy = true;
            this.fpSummary = '探测中…';
            try {
                const res = await unwrap(mucpApi.probe({ url: this.fpAddress.trim(), props: {} }));
                const z = res && (res.zprobe || res.probe || res.result) || res;
                this.fpResp = fmt(res);
                this.fpSummary = '系统：' + (res.serviceType || z.serviceType || '-') +
                    ' · 认证：' + (res.authMode || z.authMode || '-');
                this.fpZprobe = zprobeHtml(z);
                const basis = res.basis || res.evidence || (z && z.flow) || [];
                this.fpBasis = Array.isArray(basis)
                    ? basis.map(b => typeof b === 'string' ? b : (b.summary || fmt(b))).join('\n')
                    : fmt(basis);
            } catch (e) { this.fpSummary = '探测失败：' + e.message; }
            finally { this.busy = false; }
        },
        fpReset() {
            this.fpSummary = ''; this.fpBasis = '探测后逐条列出端口规则、原始横幅、服务规则、字段来源与置信度。';
            this.fpResp = '点「探测」查看系统、认证与依据。'; this.fpZprobe = '';
        },
        pickFpExample(a) { this.fpAddress = a; },
        // ---- 场景测试 ----
        scenarioFields() {
            const common = [
                { key: 'url', label: '目标地址', placeholder: '127.0.0.1:22' }
            ];
            const byType = {
                WEB: [{ key: 'url', label: 'URL', placeholder: 'http://127.0.0.1:8080' }],
                DATABASE: [
                    { key: 'host', label: '主机', placeholder: '127.0.0.1' },
                    { key: 'port', label: '端口', placeholder: '3306' },
                    { key: 'database', label: '数据库', placeholder: 'test' },
                    { key: 'username', label: '用户名', placeholder: 'root' },
                    { key: 'password', label: '密码', placeholder: '' }
                ],
                SSH: [
                    { key: 'host', label: '主机', placeholder: '127.0.0.1' },
                    { key: 'port', label: '端口', placeholder: '22' },
                    { key: 'username', label: '用户名', placeholder: 'root' },
                    { key: 'password', label: '密码', placeholder: '' }
                ],
                MAIL: [
                    { key: 'host', label: '主机', placeholder: 'smtp.example.com' },
                    { key: 'port', label: '端口', placeholder: '465' },
                    { key: 'username', label: '用户名', placeholder: '' },
                    { key: 'password', label: '密码', placeholder: '' }
                ]
            };
            return byType[this.scType] || common;
        },
        buildScenarioForm() {
            this.scForm = this.scenarioFields().map(f => ({ ...f, value: '' }));
        },
        setScType(t) { this.scType = t; this.buildScenarioForm(); this.scSummary = ''; this.scCaps = []; },
        scTarget() {
            const t = {};
            this.scForm.forEach(f => { t[f.key] = f.value; });
            return t;
        },
        async scProbe() {
            this.busy = true; this.scSummary = '只读探测中…';
            try {
                const res = await unwrap(mucpApi.descriptor({ type: this.scType, target: this.scTarget() }));
                const z = res && (res.zprobe || res.probe) || res;
                this.scProbeResp = fmt(res);
                this.scZprobe = zprobeHtml(z);
                this.scSummary = '探测完成';
            } catch (e) { this.scSummary = '探测失败：' + e.message; }
            finally { this.busy = false; }
        },
        async scTest() {
            this.busy = true; this.scSummary = '连接测试中…';
            try {
                const res = await unwrap(mucpApi.testConnector({ type: this.scType, target: this.scTarget() }));
                this.scTestResp = fmt(res);
                this.scSessionId = (res && (res.sessionId || res.id)) || '';
                this.scCaps = (res && (res.capabilities || res.caps)) || [];
                this.scSummary = '连接测试' + (res && res.success === false ? '失败' : '完成');
            } catch (e) { this.scSummary = '连接测试失败：' + e.message; }
            finally { this.busy = false; }
        },
        async scClose() {
            if (!this.scSessionId) { this.scSummary = '无活跃会话'; return; }
            try {
                await unwrap(mucpApi.close({ sessionId: this.scSessionId }));
                this.scSessionId = ''; this.scCaps = [];
                this.scSummary = '会话已关闭';
            } catch (e) { this.scSummary = '关闭失败：' + e.message; }
        },
        // ---- 在线试跑 ----
        async runRequest() {
            let path = this.runUrl.trim();
            if (!path) { this.runResp = '请填写请求地址。'; return; }
            if (!path.startsWith('/')) path = '/' + path;
            const raw = this.runBody.trim();
            let body = null;
            if (raw) {
                try { body = JSON.parse(raw); }
                catch (e) { this.runResp = 'JSON 解析失败：' + e.message; return; }
            }
            const method = raw ? 'POST' : 'GET';
            this.busy = true;
            this.runResp = method + ' ' + path + ' 请求中…';
            try {
                const call = method === 'POST'
                    ? mucpApi.post(path, body) : mucpApi.get(path);
                const res = await call;
                this.runResp = '===== ' + method + ' ' + path + ' =====\n' + fmt(res);
            } catch (e) { this.runResp = '请求失败：' + e.message; }
            finally { this.busy = false; }
        },
        async runChain() {
            this.busy = true;
            let lines = '链路开始：probe → connect → invoke → close\n';
            const url = 'github.com:443';
            const append = async (title, p) => {
                try {
                    const r = await unwrap(p);
                    lines += '===== ' + title + ' =====\n' + fmt(r) + '\n\n';
                    this.runResp = lines + '链路执行中…';
                    return r;
                } catch (e) {
                    lines += '===== ' + title + ' 失败 =====\n' + e.message + '\n\n';
                    this.runResp = lines;
                    throw e;
                }
            };
            try {
                await append('① probe', mucpApi.probe({ url, props: { system: 'github' } }));
                const conn = await append('② connect', mucpApi.connect({ url, props: { system: 'github' } }));
                const sid = conn && (conn.sessionId || conn.id);
                if (!sid) {
                    lines += '连接未返回 sessionId，跳过 invoke / close。\n';
                    this.runResp = lines;
                } else {
                    await append('③ invoke', mucpApi.invoke({ sessionId: sid, capability: 'fetchPage', params: { url: 'https://github.com' } }));
                    await append('④ close', mucpApi.close({ sessionId: sid }));
                }
                this.runResp = lines + '链路结束。';
            } catch (e) { this.runResp = lines + '链路中断：' + e.message; }
            finally { this.busy = false; }
        }
    },
    template: `
        <div class="mp-app">
            <header class="mp-head">
                <div class="mp-head-left">
                    <div class="mp-logo">M</div>
                    <div><h1>MUCP 功能</h1><div class="mp-head-sub">Model Unified Connection Protocol · 探测 / 指纹 / 场景 / 试跑</div></div>
                </div>
                <div class="mp-head-right"><span class="mp-pill">{{ runtime }}</span></div>
            </header>
            <nav class="mp-page-tabs">
                <button type="button" class="mp-tab" v-for="p in pages" :key="p.key"
                        :class="{ active: page===p.key }" @click="setPage(p.key)">{{ p.label }}</button>
            </nav>
            <main class="mp-main">
                <!-- 端口探测 -->
                <section class="mp-panel" :class="{ active: page==='portscan' }">
                    <div class="dv-wrap">
                        <section class="dv-card">
                            <div class="dv-card-head"><b>端口探测</b>
                                <span class="dv-muted">本机 / 自定义 IP·域名 / 端口范围；复用 MUCP 只读指纹探测</span></div>
                            <div class="dv-modes">
                                <button class="dv-mode" :class="{ active: psMode==='local' }" @click="setPsMode('local')">本机扫描</button>
                                <button class="dv-mode" :class="{ active: psMode==='ip' }" @click="setPsMode('ip')">自定义目标</button>
                                <button class="dv-mode" :class="{ active: psMode==='range' }" @click="setPsMode('range')">网段</button>
                            </div>
                            <div v-show="psMode==='local'">
                                <div class="dv-inline">
                                    <select class="dv-input wide" v-model="localAddr">
                                        <option v-for="(a,i) in localAddrs" :key="i" :value="a">{{ a }}</option>
                                    </select>
                                    <button class="dv-btn" @click="loadLocal">刷新本机信息</button>
                                </div>
                                <label class="dv-check"><input type="checkbox" v-model="localListen"> 仅显示监听端口</label>
                                <div class="dv-local-info">{{ localInfo }}</div>
                            </div>
                            <div v-show="psMode==='ip'">
                                <input class="dv-input wide" v-model="ipText" placeholder="如 192.168.1.10, example.com, 10.0.0.1-10.0.0.20, 192.168.2.0/24">
                            </div>
                            <div v-show="psMode==='range'">
                                <input class="dv-input wide" v-model="cidr" placeholder="CIDR，例如 192.168.1.0/24">
                                <div class="dv-or">或按起止 IP</div>
                                <div class="dv-inline">
                                    <input class="dv-input" v-model="startIp" placeholder="起始 IP">
                                    <span class="dv-muted">至</span>
                                    <input class="dv-input" v-model="endIp" placeholder="结束 IP">
                                </div>
                            </div>
                            <div class="dv-row">
                                <label class="dv-label">端口策略</label>
                                <select class="dv-input" v-model="policy">
                                    <option value="common">常用端口</option>
                                    <option value="web">Web 端口</option>
                                    <option value="all">全端口 1-65535</option>
                                    <option value="custom">自定义</option>
                                </select>
                                <input class="dv-input" v-show="policy==='custom'" v-model="customPorts" placeholder="如 22,80,443,8000-8100">
                            </div>
                            <label class="dv-auth"><input type="checkbox" v-model="authorized"> 我确认仅对授权目标进行探测</label>
                            <div class="dv-row">
                                <button class="dv-btn primary" :disabled="psRunning" @click="startProbe">开始探测</button>
                                <button class="dv-btn" v-show="psRunning" @click="stopProbe">停止</button>
                                <span class="dv-muted">多主机 × 多端口会放大任务量，网段请优先用精简端口策略</span>
                            </div>
                        </section>
                        <section class="dv-card">
                            <div class="dv-card-head"><b>探测进度</b><span class="dv-muted">{{ psStep }}</span></div>
                            <div class="dv-bar"><div class="dv-bar-fill" :style="{ width: psProgress + '%' }"></div></div>
                            <div class="dv-stats">{{ psStats }}</div>
                            <pre class="dv-logs">{{ psLogs }}</pre>
                        </section>
                        <section class="dv-card">
                            <div class="dv-card-head"><b>探测成功的服务</b>
                                <span class="dv-muted">新增/修改/测试统一在「连接器」管理</span></div>
                            <div class="dv-port-tools">
                                <input class="dv-input" v-model="psFilter" placeholder="搜索端口 / 系统 / 协议 / 证据">
                                <select class="dv-input" v-model="psSort">
                                    <option value="port">按端口</option><option value="host">按主机</option><option value="system">按系统</option>
                                </select>
                            </div>
                            <div class="dv-table-wrap"><table class="dv-table">
                                <thead><tr><th>主机</th><th>端口</th><th>系统</th><th>协议</th><th>证据</th></tr></thead>
                                <tbody>
                                    <tr v-for="(r,i) in psFilteredResults" :key="i">
                                        <td>{{ r.host }}</td><td>{{ r.port }}</td><td>{{ r.system }}</td>
                                        <td>{{ r.protocol }}</td><td>{{ r.evidence }}</td>
                                    </tr>
                                    <tr v-if="!psFilteredResults.length"><td colspan="5" class="dv-muted">还没有探测成功的服务</td></tr>
                                </tbody>
                            </table></div>
                        </section>
                    </div>
                </section>

                <!-- 指纹识别 -->
                <section class="mp-panel" :class="{ active: page==='fingerprint' }">
                    <div class="mp-sec-head"><span class="mp-no">01</span><div>
                        <h2>指纹识别：给地址，反推系统、认证与依据</h2>
                        <p>只读取服务横幅，不修改目标。</p></div></div>
                    <div class="mp-grid">
                        <div class="mp-card">
                            <div class="mp-sub">常见地址</div>
                            <div class="mp-chips"><button class="mp-chip" v-for="(a,i) in fpExamples" :key="i" @click="pickFpExample(a)">{{ a }}</button></div>
                            <label class="mp-label">目标地址（URL 或 host:port）</label>
                            <input type="text" v-model="fpAddress" placeholder="127.0.0.1:22">
                            <div class="mp-actions">
                                <button class="mp-btn primary" :disabled="busy" @click="fpProbe">探测</button>
                                <button class="mp-btn ghost" @click="fpReset">清空结果</button>
                            </div>
                            <div class="mp-status">{{ fpSummary }}</div>
                            <p class="mp-hint">支持 host:port、http(s)://、jdbc: 与 mucp: 形式。</p>
                        </div>
                        <div class="mp-card">
                            <div class="mp-sub">完整流程与结论（zprobe）</div>
                            <div v-html="fpZprobe"></div>
                            <div class="mp-sub">判定依据 / 证据</div>
                            <pre class="mp-basis">{{ fpBasis }}</pre>
                            <div class="mp-sub">探测结果（原始 JSON）</div>
                            <pre class="mp-out">{{ fpResp }}</pre>
                        </div>
                    </div>
                </section>

                <!-- 场景测试 -->
                <section class="mp-panel" :class="{ active: page==='scenario' }">
                    <div class="mp-sec-head"><span class="mp-no">02</span><div>
                        <h2>四类场景测试：配置 → 探测 → 建连 → 能力调用</h2></div></div>
                    <div class="mp-card">
                        <div class="mp-tabs">
                            <button class="mp-tab" v-for="t in ['WEB','DATABASE','SSH','MAIL']" :key="t"
                                    :class="{ active: scType===t }" @click="setScType(t)">{{ t }}</button>
                        </div>
                        <div class="mp-grid">
                            <div>
                                <div class="mp-sub">{{ scType }} 连接配置</div>
                                <div class="mp-form">
                                    <div class="mp-field" v-for="(f,i) in scForm" :key="i">
                                        <label>{{ f.label }}</label>
                                        <input v-model="f.value" :placeholder="f.placeholder" :type="f.key==='password' ? 'password' : 'text'">
                                    </div>
                                </div>
                                <div class="mp-actions">
                                    <button class="mp-btn" :disabled="busy" @click="scProbe">只读探测</button>
                                    <button class="mp-btn primary" :disabled="busy" @click="scTest">连接测试</button>
                                    <button class="mp-btn ghost" @click="scClose">关闭会话</button>
                                </div>
                                <div class="mp-status">{{ scSummary }}</div>
                                <div class="mp-session" v-if="scSessionId">
                                    <div class="mp-sub">会话 · {{ scSessionId }}</div>
                                    <div class="mp-cap-list"><span class="mp-cap" v-for="(c,i) in scCaps" :key="i">{{ c.name || c }}</span></div>
                                </div>
                            </div>
                            <div>
                                <div class="mp-sub">① zprobe 流程</div>
                                <div v-html="scZprobe"></div>
                                <pre class="mp-out-half">{{ scProbeResp }}</pre>
                                <div class="mp-sub">② 连接 / 能力调用结果</div>
                                <pre class="mp-out-half">{{ scTestResp }}</pre>
                            </div>
                        </div>
                    </div>
                </section>

                <!-- 在线试跑 -->
                <section class="mp-panel" :class="{ active: page==='runner' }">
                    <div class="mp-sec-head"><span class="mp-no">03</span><div>
                        <h2>在线试跑：直接请求 MUCP HTTP 接口</h2></div></div>
                    <div class="mp-grid">
                        <div class="mp-card">
                            <label class="mp-label">请求地址</label>
                            <input type="text" v-model="runUrl">
                            <label class="mp-label">JSON 请求体（GET 可留空）</label>
                            <textarea v-model="runBody" rows="4" placeholder='{"url":"127.0.0.1:22"}'></textarea>
                            <div class="mp-actions">
                                <button class="mp-btn primary" :disabled="busy" @click="runRequest">发送请求</button>
                                <button class="mp-btn" :disabled="busy" @click="runChain">跑完整链路</button>
                            </div>
                            <p class="mp-hint">链路：probe → connect → invoke → close。</p>
                        </div>
                        <div class="mp-card">
                            <div class="mp-sub">响应</div>
                            <pre class="mp-out">{{ runResp }}</pre>
                        </div>
                    </div>
                </section>
            </main>
            <footer class="mp-foot"><span>MUCP · Model Unified Connection Protocol</span><span>本页请求均指向本机 CodeStats 服务</span></footer>
        </div>
    `,
    style: demoCss + `
        .mp-panel { display:none; } .mp-panel.active { display:block; }
        .mp-chip { padding:4px 10px; margin:0 6px 6px 0; border:1px solid var(--ui-border,#444);
            border-radius:14px; background:var(--ui-surface-2,transparent); color:var(--ui-ink,#ddd); cursor:pointer; font-size:12px; }
        .mp-field { margin-bottom:8px; } .mp-field label { display:block; font-size:12px; opacity:.75; margin-bottom:3px; }
        .mp-field input { width:100%; box-sizing:border-box; padding:7px 9px; border:1px solid var(--ui-border,#444);
            border-radius:5px; background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); }
        .mp-cap { display:inline-block; padding:3px 8px; margin:0 6px 6px 0; background:var(--ui-brand-soft,rgba(60,120,220,.15));
            border-radius:4px; font-size:12px; }
        .mp-session { margin-top:10px; }
        .dv-bar-fill { transition: width .3s; }
    `
};
