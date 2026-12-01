/**
 * 数据源发现（SimpleVue 组件版）
 *
 * 从 codestats 原版 webapps/demo 发现功能移植：
 *  - 本机信息 + 监听端口 (/discover/api/local)
 *  - 连接类型 (/discover/api/types)
 *  - 预设数据源分组树 (/discover/api/presets/tree)
 *  - 按类型过滤预设
 */
import { get } from '../../../vue/shared/http.js';

const API = '/discover/api';

export const DiscoverModule = {
    name: 'discover-module',

    data() {
        return {
            local: null,
            types: [],
            groups: [],
            keyword: '',
            activeType: '',
            loading: true,
            error: ''
        };
    },

    computed: {
        filteredGroups() {
            const kw = (this.keyword || '').trim().toLowerCase();
            const out = [];
            (this.groups || []).forEach(g => {
                const items = (g.items || []).filter(it => {
                    const okType = !this.activeType || it.serviceType === this.activeType;
                    const okKw = !kw ||
                        (it.name || '').toLowerCase().includes(kw) ||
                        (it.host || '').toLowerCase().includes(kw) ||
                        String(it.port || '').includes(kw) ||
                        (it.product || '').toLowerCase().includes(kw);
                    return okType && okKw;
                });
                if (items.length || !kw) out.push(Object.assign({}, g, { items }));
            });
            return out;
        }
    },

    mounted() { this.loadAll(); },

    methods: {
        async loadAll() {
            this.loading = true;
            this.error = '';
            await Promise.all([this.loadLocal(), this.loadTypes(), this.loadPresets()]);
            this.loading = false;
        },

        async loadLocal() {
            try { const r = await get(API + '/local'); if (r && r.success) this.local = r; }
            catch (e) { this.error = '本机信息加载失败：' + (e.message || e); }
        },

        async loadTypes() {
            try { const r = await get(API + '/types'); if (r && Array.isArray(r.types)) this.types = r.types; }
            catch (e) { /* ignore */ }
        },

        async loadPresets() {
            try { const r = await get(API + '/presets/tree'); if (r && Array.isArray(r.groups)) this.groups = r.groups; }
            catch (e) { /* ignore */ }
        },

        typeLabel(serviceType) {
            const t = this.types.find(x => x.type === serviceType);
            return t ? t.name : serviceType;
        },

        addr(it) { return (it.host || '') + ':' + (it.port || ''); }
    },

    template: `
        <div class="dv-page">
            <div class="dv-toolbar">
                <input v-model="keyword" class="dv-search" placeholder="搜索预设（名称/主机/端口/产品）...">
                <select v-model="activeType" class="dv-type-sel">
                    <option value="">全部类型</option>
                    <option v-for="t in types" :key="t.type" :value="t.type">{{ t.name }}</option>
                </select>
                <button class="face-btn xs" @click="loadAll">刷新</button>
            </div>
            <div class="dv-error" v-if="error">{{ error }}</div>
            <div class="dv-loading" v-if="loading">加载中...</div>
            <div class="dv-main" v-else>
                <div class="dv-local" v-if="local">
                    <div class="dv-card-title">🖥️ 本机信息</div>
                    <div class="dv-info-row"><span>主机名</span><span>{{ local.hostname }}</span></div>
                    <div class="dv-info-row"><span>系统</span><span>{{ local.os }}</span></div>
                    <div class="dv-info-row"><span>网卡</span><span>{{ (local.addresses||[]).length }} 个地址</span></div>
                    <div class="dv-info-row"><span>监听端口</span><span>{{ (local.listening||[]).length }} 个</span></div>
                    <div class="dv-ports" v-if="local.listening && local.listening.length">
                        <span class="dv-port" v-for="(p,i) in local.listening.slice(0,30)" :key="i" :title="p.process">
                            {{ p.port }}<small v-if="p.process"> {{ p.process }}</small>
                        </span>
                    </div>
                </div>
                <div class="dv-presets">
                    <div class="dv-card-title">📦 预设数据源（{{ filteredGroups.length }} 组）</div>
                    <div class="dv-group" v-for="g in filteredGroups" :key="g.id">
                        <div class="dv-group-head"><span>{{ g.icon }}</span><span>{{ g.name }}</span><span class="dv-muted">{{ g.items.length }} 项</span></div>
                        <div class="dv-items">
                            <div class="dv-item" v-for="it in g.items" :key="it.id">
                                <span class="dv-item-name">{{ it.name }}</span>
                                <span class="dv-item-type">{{ typeLabel(it.serviceType) }}</span>
                                <span class="dv-item-addr">{{ addr(it) }}</span>
                                <span class="dv-item-product" v-if="it.product">{{ it.product }}</span>
                                <span class="dv-item-note dv-muted" v-if="it.note">{{ it.note }}</span>
                            </div>
                        </div>
                    </div>
                    <div class="dv-empty" v-if="!filteredGroups.length">没有匹配的预设</div>
                </div>
            </div>
        </div>
    `,

    style: `
        .dv-page { padding:4px; }
        .dv-toolbar { display:flex; gap:10px; align-items:center; margin-bottom:12px; }
        .dv-search { flex:1; max-width:420px; padding:8px 12px; background:var(--bg-input,#0f1420); border:1px solid var(--border,#2a3441); border-radius:8px; color:var(--text,#dbe4f0); }
        .dv-type-sel { padding:8px 12px; background:var(--bg-input,#0f1420); border:1px solid var(--border,#2a3441); border-radius:8px; color:var(--text,#dbe4f0); }
        .face-btn.xs { padding:7px 14px; font-size:12px; border-radius:6px; border:1px solid var(--border,#2a3441); background:var(--bg-btn,#222c3a); color:var(--text,#dbe4f0); cursor:pointer; }
        .dv-error { padding:10px; margin-bottom:10px; border-radius:8px; background:rgba(248,113,113,.12); color:#f87171; }
        .dv-loading, .dv-empty { padding:40px; text-align:center; color:var(--text-dim,#8b9bb0); }
        .dv-main { display:grid; grid-template-columns:340px 1fr; gap:12px; align-items:start; }
        .dv-local, .dv-presets { border:1px solid var(--border,#2a3441); border-radius:10px; padding:14px; background:var(--bg-card,#141922); }
        .dv-card-title { font-weight:600; font-size:15px; margin-bottom:12px; }
        .dv-info-row { display:flex; justify-content:space-between; padding:5px 0; font-size:12px; border-bottom:1px dashed var(--border,#2a3441); }
        .dv-info-row span:first-child { color:var(--text-dim,#8b9bb0); }
        .dv-ports { display:flex; flex-wrap:wrap; gap:5px; margin-top:10px; }
        .dv-port { padding:3px 7px; border-radius:4px; background:var(--bg-head,#1a2230); font-size:11px; color:var(--accent,#3b82f6); }
        .dv-port small { color:var(--text-dim,#8b9bb0); }
        .dv-group { margin-bottom:14px; }
        .dv-group-head { display:flex; align-items:center; gap:8px; padding:8px 10px; background:var(--bg-head,#1a2230); border-radius:6px; font-weight:600; }
        .dv-muted { color:var(--text-dim,#8b9bb0); font-size:11px; font-weight:400; margin-left:auto; }
        .dv-items { padding-left:6px; }
        .dv-item { display:flex; align-items:center; gap:12px; padding:7px 10px; border-bottom:1px solid var(--border,#2a3441); font-size:12px; flex-wrap:wrap; }
        .dv-item:last-child { border-bottom:none; }
        .dv-item-name { min-width:150px; font-weight:600; }
        .dv-item-type { color:var(--accent-glow,#60a5fa); min-width:90px; }
        .dv-item-addr { font-family:ui-monospace,Consolas,monospace; color:var(--text,#dbe4f0); }
        .dv-item-product { color:#fbbf24; }
        @media (max-width:1000px) { .dv-main { grid-template-columns:1fr; } }
    `
};
