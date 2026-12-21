/**
 * MUCP 统一接入协议（SimpleVue 组件版）
 *
 * 提供：能力目录、连接器列表、端点探测（JSON 输入）、会话列表。
 * 复用统一 _api 层（/mucp/api/*）；API 路径对齐后端 Controller。
 */
import { mucpApi } from '../_api/index.js';

const SAMPLE_TARGET = JSON.stringify({
    url: "http://127.0.0.1:28080/omni/face/index.html"
}, null, 2);

export const MucpModule = {
    name: 'mucp-module',
    data() {
        return {
            catalog: [],
            connectors: [],
            sessions: [],
            probeTarget: SAMPLE_TARGET,
            result: '',
            error: '',
            busy: false,
            activePanel: 'catalog'
        };
    },
    computed: {
        panels() {
            return [
                { key: 'catalog', label: '能力目录' },
                { key: 'connectors', label: '连接器' },
                { key: 'probe', label: '端点探测' },
                { key: 'sessions', label: '会话' }
            ];
        }
    },
    mounted() { this.loadAll(); },
    methods: {
        fmt(obj) { return obj == null ? '-' : (typeof obj === 'string' ? obj : JSON.stringify(obj, null, 2)); },
        async loadAll() {
            this.error = '';
            try {
                const [catalog, connectors, sessions] = await Promise.all([
                    mucpApi.catalog(), mucpApi.connectors(), mucpApi.sessions()
                ]);
                this.catalog = this.asArray(catalog);
                this.connectors = this.asArray(connectors);
                this.sessions = this.asArray(sessions);
            } catch (e) { this.error = '加载失败：' + (e.message || e); }
        },
        asArray(data) {
            if (Array.isArray(data)) return data;
            if (!data || typeof data !== 'object') return [];
            for (const k of ['data', 'items', 'list', 'connectors', 'sessions', 'modules', 'capabilities']) {
                if (Array.isArray(data[k])) return data[k];
            }
            return [];
        },
        async probe() {
            this.busy = true; this.error = ''; this.result = '';
            try {
                let body;
                try { body = JSON.parse(this.probeTarget); }
                catch (e) { this.error = '目标 JSON 格式错误：' + e.message; this.busy = false; return; }
                const res = await mucpApi.probe(body);
                this.result = JSON.stringify(res, null, 2);
            } catch (e) { this.error = '探测失败：' + (e.message || e); }
            finally { this.busy = false; }
        },
        setPanel(key) { this.activePanel = key; }
    },
    template: `
        <section class="mp-page">
            <header class="mp-head">
                <div class="mp-head-info">
                    <h2 class="mp-title">🔗 MUCP 统一接入</h2>
                    <div class="mp-sub">能力目录 / 连接器 / 端点探测 / 会话托管</div>
                </div>
                <div class="mp-actions">
                    <button class="face-btn primary" @click="loadAll">🔄 刷新</button>
                </div>
            </header>
            <div class="mp-body">
                <div class="mp-error" v-if="error">{{ error }}</div>
                <div class="mucp-tabs">
                    <button v-for="p in panels" :key="p.key" class="face-btn"
                            :class="{ primary: activePanel === p.key }" @click="setPanel(p.key)">{{ p.label }}</button>
                </div>

                <div v-if="activePanel === 'catalog'">
                    <table class="gm-table"><thead><tr><th>名称</th><th>类型</th><th>描述</th></tr></thead>
                        <tbody><tr v-for="(r,i) in catalog" :key="i">
                            <td>{{ r.name || r.id || '-' }}</td><td>{{ r.type || '-' }}</td><td>{{ r.description || '-' }}</td>
                        </tr></tbody></table>
                    <div v-if="!catalog.length" class="gm-empty">暂无能力目录数据</div>
                </div>

                <div v-else-if="activePanel === 'connectors'">
                    <table class="gm-table"><thead><tr><th>ID</th><th>类型</th><th>名称</th><th>状态</th></tr></thead>
                        <tbody><tr v-for="(r,i) in connectors" :key="i">
                            <td>{{ r.id || '-' }}</td><td>{{ r.type || '-' }}</td><td>{{ r.name || '-' }}</td><td>{{ r.status || '-' }}</td>
                        </tr></tbody></table>
                    <div v-if="!connectors.length" class="gm-empty">暂无连接器</div>
                </div>

                <div v-else-if="activePanel === 'probe'">
                    <div class="mucp-editor-label">探测目标 (JSON，含 url 字段)</div>
                    <textarea class="mucp-editor" v-model="probeTarget" rows="6"></textarea>
                    <div style="margin-top:8px">
                        <button class="face-btn primary" @click="probe" :disabled="busy">{{ busy ? '探测中...' : '🚀 开始探测' }}</button>
                    </div>
                    <pre class="mucp-result" v-if="result">{{ result }}</pre>
                </div>

                <div v-else-if="activePanel === 'sessions'">
                    <table class="gm-table"><thead><tr><th>会话ID</th><th>端点</th><th>状态</th></tr></thead>
                        <tbody><tr v-for="(r,i) in sessions" :key="i">
                            <td>{{ r.sessionId || r.id || '-' }}</td><td>{{ r.url || r.endpoint || '-' }}</td><td>{{ r.state || r.status || '-' }}</td>
                        </tr></tbody></table>
                    <div v-if="!sessions.length" class="gm-empty">当前无活跃会话</div>
                </div>
            </div>
        </section>
    `,
    style: `
        .mucp-tabs { display:flex; gap:8px; margin-bottom:12px; flex-wrap:wrap; }
        .mucp-editor-label { font-size:12px; opacity:.7; margin-bottom:4px; }
        .mucp-editor { width:100%; box-sizing:border-box; font-family:monospace; font-size:13px;
            padding:10px; border:1px solid var(--ui-border, #444); border-radius:6px;
            background:var(--ui-bg-2, #1e1e1e); color:var(--ui-text, #ddd); }
        .mucp-result { margin-top:12px; padding:12px; font-size:12px; white-space:pre-wrap; word-break:break-all;
            background:var(--ui-bg-2, #1e1e1e); border-radius:6px; max-height:360px; overflow:auto; }
        .gm-empty { padding:16px; opacity:.6; text-align:center; }
    `
};
