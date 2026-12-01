/**
 * GenericModule —— 配置驱动的业务模块工厂
 *
 * 目的：让"列表 / 查询 / 执行"型模块只需提供一份配置即可生成完整 SimpleVue 组件，
 * 最大限度复用 ModulePage 外壳与统一的样式，避免每个模块重复造轮子。
 *
 * 配置格式：
 * {
 *   id, title, sub, icon,                    // 模块元信息
 *   api: { list, detail, action, ... },       // 从 _api 引入的 API 对象
 *   listKey: 'items',                         // 返回数据中列表字段名（可选，自动探测）
 *   columns: [{ key, label, width }],         // 表格列
 *   search: { placeholder, key: 'keyword' },  // 搜索框（可选）
 *   toolbar: [{ key, label, icon, primary }], // 工具栏按钮（可选）
 *   rowActions: [{ key, label, icon }],       // 行操作（可选）
 *   emptyText: '暂无数据'
 * }
 */
import { ModulePage } from './index.js';
import { get } from '../_api/index.js';

/** 从各种返回结构中探测列表数组 */
function pickList(data, key) {
    if (Array.isArray(data)) return data;
    if (!data || typeof data !== 'object') return [];
    if (key && Array.isArray(data[key])) return data[key];
    for (const k of ['data', 'items', 'list', 'records', 'rows', 'result']) {
        if (Array.isArray(data[k])) return data[k];
    }
    for (const k of Object.keys(data)) {
        if (Array.isArray(data[k])) return data[k];
    }
    return [];
}

/** 创建通用列表模块组件 */
export function createListModule(cfg) {
    return {
        name: 'face-' + cfg.id + '-module',
        components: { 'module-page': ModulePage },
        data() {
            return {
                title: cfg.title,
                sub: cfg.sub || '',
                icon: cfg.icon || '📄',
                columns: cfg.columns || [],
                search: !!cfg.search,
                searchPlaceholder: (cfg.search && cfg.search.placeholder) || '输入关键词搜索...',
                emptyText: cfg.emptyText || '暂无数据',
                loading: true,
                error: '',
                rows: [],
                keyword: '',
                selected: null,
                detail: null,
                actionResult: ''
            };
        },
        computed: {
            actions() {
                const acts = [
                    { key: 'refresh', label: '刷新', icon: '🔄' }
                ];
                (cfg.toolbar || []).forEach(t => acts.push(t));
                if (cfg.search) acts.push({ key: '__search', label: '搜索', icon: '🔍', primary: true });
                return acts;
            },
            filteredRows() {
                if (!this.keyword || !cfg.search) return this.rows;
                const kw = this.keyword.toLowerCase();
                return this.rows.filter(r =>
                    Object.values(r || {}).some(v => String(v).toLowerCase().indexOf(kw) >= 0)
                );
            }
        },
        mounted() { this.load(); },
        methods: {
            onAction(key) {
                if (key === 'refresh') return this.load();
                if (key === '__search') return this.load();
                if (cfg.onAction) return cfg.onAction.call(this, key, this);
                if (cfg.api && typeof cfg.api[key] === 'function') return this.runAction(key);
            },
            async load() {
                this.loading = true; this.error = '';
                try {
                    const params = cfg.search ? { [cfg.search.key || 'keyword']: this.keyword } : {};
                    const data = cfg.api && typeof cfg.api.list === 'function'
                        ? await cfg.api.list(params)
                        : await get(cfg.endpoint || '/');
                    this.rows = pickList(data, cfg.listKey);
                } catch (e) { this.error = e.message || String(e); }
                finally { this.loading = false; }
            },
            async runAction(key) {
                try {
                    const data = await cfg.api[key]();
                    this.actionResult = typeof data === 'string' ? data : JSON.stringify(data, null, 2);
                } catch (e) { this.error = e.message || String(e); }
            },
            async openDetail(row) {
                this.selected = row;
                this.detail = null;
                if (cfg.api && typeof cfg.api.detail === 'function') {
                    try {
                        const id = row.id != null ? row.id : (row.name || row.key || '');
                        const data = await cfg.api.detail({ id });
                        this.detail = typeof data === 'string' ? data : JSON.stringify(data, null, 2);
                    } catch (e) { this.detail = '加载详情失败：' + (e.message || e); }
                }
            },
            closeDetail() { this.selected = null; this.detail = null; },
            cell(row, col) {
                const v = row[col.key];
                return v == null || v === '' ? '-' : String(v);
            }
        },
        template: `
            <module-page :title="title" :sub="sub" :icon="icon"
                         :actions="actions" :loading="loading" :error="error"
                         @action="onAction" @retry="load">
                <div class="gm-wrap">
                    <div class="gm-search" v-if="search">
                        <input type="text" v-model="keyword" :placeholder="searchPlaceholder"
                               @keyup.enter="load">
                    </div>
                    <div class="gm-table" v-if="filteredRows.length">
                        <table>
                            <thead>
                                <tr>
                                    <th v-for="col in columns" :key="col.key" :style="col.width ? 'width:'+col.width : ''">{{ col.label }}</th>
                                </tr>
                            </thead>
                            <tbody>
                                <tr v-for="(row, idx) in filteredRows" :key="idx" @click="openDetail(row)">
                                    <td v-for="col in columns" :key="col.key">{{ cell(row, col) }}</td>
                                </tr>
                            </tbody>
                        </table>
                    </div>
                    <div class="gm-empty" v-else>{{ emptyText }}</div>
                    <div class="gm-detail" v-if="selected">
                        <div class="gm-detail-head">
                            <span>详情</span>
                            <button class="face-btn" @click="closeDetail">✕ 关闭</button>
                        </div>
                        <pre class="gm-detail-body" v-if="detail">{{ detail }}</pre>
                        <div class="gm-empty" v-else>该条记录无详情数据</div>
                    </div>
                    <div class="gm-result" v-if="actionResult">
                        <div class="gm-detail-head"><span>执行结果</span>
                            <button class="face-btn" @click="actionResult=''">✕ 关闭</button></div>
                        <pre class="gm-detail-body">{{ actionResult }}</pre>
                    </div>
                </div>
            </module-page>
        `,
        style: `
            .gm-wrap{display:flex;flex-direction:column;gap:12px;flex:1;min-height:0}
            .gm-search input{width:100%;max-width:360px;padding:8px 12px;
                border:1px solid rgba(0,102,255,.2);border-radius:8px;font-size:13px;font-family:inherit}
            .gm-table{flex:1;min-height:0;overflow:auto;border:1px solid rgba(0,102,255,.14);
                border-radius:12px;background:rgba(255,255,255,.8)}
            .gm-table table{width:100%;border-collapse:collapse;font-size:12.5px}
            .gm-table th{position:sticky;top:0;background:rgba(0,102,255,.06);color:#475569;
                font-weight:600;text-align:left;padding:10px 12px;border-bottom:1px solid #eef2f7;white-space:nowrap}
            .gm-table td{padding:9px 12px;border-bottom:1px solid #f1f5f9;color:#334155;
                cursor:pointer;max-width:360px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
            .gm-table tr:hover td{background:rgba(0,102,255,.04)}
            .gm-empty{padding:40px;text-align:center;color:#94a3b8;font-size:13px}
            .gm-detail,.gm-result{border:1px solid rgba(0,102,255,.16);border-radius:12px;
                background:rgba(255,255,255,.9);overflow:hidden;max-height:300px;display:flex;flex-direction:column}
            .gm-detail-head{display:flex;align-items:center;justify-content:space-between;
                padding:8px 14px;background:rgba(0,102,255,.05);font-size:12px;font-weight:600;color:#475569}
            .gm-detail-body{flex:1;min-height:0;overflow:auto;margin:0;padding:12px 14px;
                font-family:monospace;font-size:12px;line-height:1.6;color:#334155;white-space:pre-wrap}
        `
    };
}
