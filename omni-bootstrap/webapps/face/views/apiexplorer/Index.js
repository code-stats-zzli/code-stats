/**
 * API 探索器（SimpleVue 组件版）
 *
 * 从 codestats 原版 webapps/demo/apiexplorer 移植：
 *  - 加载所有 Controller 的 API 定义 (/apiexplorer/api/modules)
 *  - 按模块分组展示接口，支持按路径/方法/说明搜索
 *  - 点击接口展开详情：参数、请求体、响应示例，并可复制路径
 */
import { get, apiUrl } from '../../../vue/shared/http.js';

export const ApiExplorerModule = {
    name: 'apiexplorer-module',

    data() {
        return {
            modules: [],
            keyword: '',
            expanded: {},
            selectedApi: null,
            loading: true,
            error: '',
            totalApis: 0
        };
    },

    computed: {
        filteredModules() {
            const kw = (this.keyword || '').trim().toLowerCase();
            const out = [];
            (this.modules || []).forEach(m => {
                const apis = (m.apis || []).filter(a =>
                    !kw ||
                    (a.path || '').toLowerCase().includes(kw) ||
                    (a.method || '').toLowerCase().includes(kw) ||
                    (a.summary || '').toLowerCase().includes(kw) ||
                    (a.description || '').toLowerCase().includes(kw));
                if (apis.length || !kw) out.push({ moduleName: m.moduleName, moduleDescription: m.moduleDescription, apis });
            });
            return out;
        }
    },

    mounted() { this.load(); },

    methods: {
        async load() {
            this.loading = true;
            this.error = '';
            try {
                const data = await get('/apiexplorer/api/modules');
                if (!Array.isArray(data)) throw new Error('接口定义格式错误');
                this.modules = data;
                this.totalApis = data.reduce((n, m) => n + (m.apis || []).length, 0);
            } catch (e) {
                this.error = '加载接口定义失败：' + (e.message || e);
            } finally {
                this.loading = false;
            }
        },

        toggleModule(name) { this.expanded[name] = !this.expanded[name]; },

        selectApi(a, m) { this.selectedApi = { api: a, module: m.moduleName }; },

        methodClass(method) {
            const m = String(method || '').toUpperCase();
            if (m === 'GET') return 'get';
            if (m === 'POST') return 'post';
            if (m === 'PUT') return 'put';
            if (m === 'DELETE') return 'delete';
            return 'other';
        },

        copyPath() {
            if (!this.selectedApi) return;
            const full = apiUrl(this.selectedApi.api.path || '');
            if (navigator.clipboard) navigator.clipboard.writeText(full).catch(() => {});
        },

        paramRows(a) {
            const p = a && a.parameters;
            if (Array.isArray(p)) return p;
            if (p && Array.isArray(p.properties)) return Object.keys(p.properties).map(k => ({ name: k, ...p.properties[k] }));
            return [];
        },

        responseExample(a) {
            const ex = a && a.responseExample;
            if (ex == null) return '';
            if (typeof ex === 'string') {
                try { return JSON.stringify(JSON.parse(ex), null, 2); } catch (e) { return ex; }
            }
            return JSON.stringify(ex, null, 2);
        }
    },

    template: `
        <div class="ae-page">
            <div class="ae-toolbar">
                <input v-model="keyword" class="ae-search" placeholder="搜索接口路径 / 方法 / 说明...">
                <span class="ae-count">{{ filteredModules.length }} 个模块 · {{ totalApis }} 个接口</span>
                <button class="face-btn xs" @click="load">刷新</button>
            </div>
            <div class="ae-error" v-if="error">{{ error }}</div>
            <div class="ae-loading" v-if="loading">加载中...</div>
            <div class="ae-main" v-else>
                <div class="ae-modules">
                    <div class="ae-module" v-for="m in filteredModules" :key="m.moduleName">
                        <div class="ae-module-head" @click="toggleModule(m.moduleName)">
                            <span class="ae-toggle">{{ expanded[m.moduleName] ? '▼' : '▶' }}</span>
                            <span class="ae-module-name">{{ m.moduleName }}</span>
                            <span class="ae-module-count">{{ (m.apis||[]).length }} 接口</span>
                        </div>
                        <div class="ae-api-list" v-show="expanded[m.moduleName]">
                            <div class="ae-api" v-for="(a,i) in m.apis" :key="i"
                                 :class="{active: selectedApi && selectedApi.api===a}"
                                 @click="selectApi(a,m)">
                                <span class="ae-method" :class="methodClass(a.method)">{{ a.method }}</span>
                                <span class="ae-path">{{ a.path }}</span>
                                <span class="ae-summary">{{ a.summary || a.description }}</span>
                            </div>
                        </div>
                    </div>
                    <div class="ae-empty" v-if="!filteredModules.length">没有匹配的接口</div>
                </div>
                <div class="ae-detail">
                    <div v-if="selectedApi">
                        <div class="ae-detail-head">
                            <span class="ae-method" :class="methodClass(selectedApi.api.method)">{{ selectedApi.api.method }}</span>
                            <span class="ae-detail-path">{{ selectedApi.api.path }}</span>
                            <button class="face-btn xs" @click="copyPath">复制</button>
                        </div>
                        <div class="ae-detail-module">模块：{{ selectedApi.module }}</div>
                        <div class="ae-detail-section" v-if="selectedApi.api.summary || selectedApi.api.description">
                            <div class="ae-sec-title">说明</div>
                            <div class="ae-sec-body">{{ selectedApi.api.summary || selectedApi.api.description }}</div>
                        </div>
                        <div class="ae-detail-section">
                            <div class="ae-sec-title">请求参数</div>
                            <div class="ae-sec-body" v-if="paramRows(selectedApi.api).length">
                                <div class="ae-param" v-for="(p,i) in paramRows(selectedApi.api)" :key="i">
                                    <span class="ae-param-name">{{ p.name }}</span>
                                    <span class="ae-param-type">{{ p.type || p.in || '' }}</span>
                                    <span class="ae-param-desc">{{ p.description || '' }}</span>
                                </div>
                            </div>
                            <div class="ae-sec-body ae-muted" v-else>无查询参数{{ selectedApi.api.requestBody ? '（有请求体）' : '' }}</div>
                        </div>
                        <div class="ae-detail-section" v-if="selectedApi.api.responseContentType">
                            <div class="ae-sec-title">响应类型</div>
                            <div class="ae-sec-body">{{ selectedApi.api.responseContentType }}</div>
                        </div>
                        <div class="ae-detail-section" v-if="responseExample(selectedApi.api)">
                            <div class="ae-sec-title">响应示例</div>
                            <pre class="ae-example">{{ responseExample(selectedApi.api) }}</pre>
                        </div>
                    </div>
                    <div class="ae-empty" v-else>点击左侧接口查看详情</div>
                </div>
            </div>
        </div>
    `,

    style: `
        .ae-page { padding:4px; }
        .ae-toolbar { display:flex; align-items:center; gap:12px; margin-bottom:12px; }
        .ae-search { flex:1; max-width:400px; padding:8px 12px; background:var(--bg-input,#0f1420); border:1px solid var(--border,#2a3441); border-radius:8px; color:var(--text,#dbe4f0); }
        .ae-count { color:var(--text-dim,#8b9bb0); font-size:12px; }
        .face-btn.xs { padding:6px 12px; font-size:12px; border-radius:6px; border:1px solid var(--border,#2a3441); background:var(--bg-btn,#222c3a); color:var(--text,#dbe4f0); cursor:pointer; }
        .ae-error { padding:10px; margin-bottom:10px; border-radius:8px; background:rgba(248,113,113,.12); color:#f87171; }
        .ae-loading, .ae-empty { padding:40px; text-align:center; color:var(--text-dim,#8b9bb0); }
        .ae-main { display:grid; grid-template-columns:1fr 380px; gap:12px; }
        .ae-modules, .ae-detail { border:1px solid var(--border,#2a3441); border-radius:10px; background:var(--bg-card,#141922); max-height:620px; overflow:auto; }
        .ae-module { border-bottom:1px solid var(--border,#2a3441); }
        .ae-module-head { display:flex; align-items:center; gap:8px; padding:10px 12px; cursor:pointer; background:var(--bg-head,#1a2230); }
        .ae-module-name { flex:1; font-weight:600; }
        .ae-module-count { color:var(--text-dim,#8b9bb0); font-size:12px; }
        .ae-api-list { padding:4px 0; }
        .ae-api { display:flex; align-items:center; gap:10px; padding:7px 12px 7px 28px; cursor:pointer; font-size:12px; }
        .ae-api:hover { background:var(--bg-hover,#232f3e); }
        .ae-api.active { background:rgba(59,130,246,.15); border-left:2px solid var(--accent,#3b82f6); }
        .ae-method { display:inline-block; min-width:52px; text-align:center; padding:2px 6px; border-radius:4px; font-size:11px; font-weight:700; }
        .ae-method.get { background:rgba(74,222,128,.15); color:#4ade80; }
        .ae-method.post { background:rgba(59,130,246,.15); color:#60a5fa; }
        .ae-method.put { background:rgba(251,191,36,.15); color:#fbbf24; }
        .ae-method.delete { background:rgba(248,113,113,.15); color:#f87171; }
        .ae-method.other { background:rgba(148,163,184,.15); color:#94a3b8; }
        .ae-path { font-family:ui-monospace,Consolas,monospace; color:var(--text,#dbe4f0); min-width:180px; }
        .ae-summary { color:var(--text-dim,#8b9bb0); flex:1; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
        .ae-detail { padding:14px; }
        .ae-detail-head { display:flex; align-items:center; gap:10px; margin-bottom:10px; }
        .ae-detail-path { flex:1; font-family:ui-monospace,Consolas,monospace; word-break:break-all; }
        .ae-detail-module { color:var(--text-dim,#8b9bb0); font-size:12px; margin-bottom:14px; }
        .ae-detail-section { margin-bottom:14px; }
        .ae-sec-title { font-weight:600; font-size:13px; margin-bottom:6px; color:var(--accent,#3b82f6); }
        .ae-sec-body { font-size:12px; line-height:1.6; }
        .ae-muted { color:var(--text-dim,#8b9bb0); }
        .ae-param { display:flex; gap:10px; padding:4px 0; border-bottom:1px dashed var(--border,#2a3441); }
        .ae-param-name { min-width:90px; font-family:ui-monospace,Consolas,monospace; }
        .ae-param-type { min-width:60px; color:var(--accent-glow,#60a5fa); }
        .ae-param-desc { color:var(--text-dim,#8b9bb0); }
        .ae-example { background:var(--bg-input,#0f1420); border-radius:6px; padding:10px; overflow:auto; font:12px/1.5 ui-monospace,Consolas,monospace; }
        @media (max-width:1100px) { .ae-main { grid-template-columns:1fr; } }
    `
};
