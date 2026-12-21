/**
 * CrudModule —— 功能完整的配置驱动 CRUD 组件工厂
 *
 * 相比 createListModule（只读表格），本工厂提供：
 *   - 真实 API 的 list/get/save/delete
 *   - 新增/编辑弹窗（按 fields 配置动态生成表单，v-for）
 *   - 删除确认
 *   - 搜索（前端过滤）
 *   - 自定义行操作（action 按钮 → api[actionKey](row)）
 *   - 结果/错误提示
 *
 * 配置：
 * {
 *   id, title, sub, icon,
 *   api: { list, get, save, delete, [action]: fn },   // 从 _api 引入
 *   columns: [{ key, label }],
 *   fields: [{ key, label, type:'text|password|textarea|number|select', options:[], required }],
 *   idKey: 'id',
 *   searchKeys: ['name','host'],
 *   rowActions: [{ key, label, apiKey }],
 *   emptyText, addLabel
 * }
 */
import { unwrap } from '../_api/index.js';

function pickList(data, key) {
    if (Array.isArray(data)) return data;
    if (!data || typeof data !== 'object') return [];
    if (key && Array.isArray(data[key])) return data[key];
    for (const k of ['data', 'items', 'list', 'records', 'rows', 'result', 'listObj']) {
        if (Array.isArray(data[k])) return data[k];
    }
    for (const k of Object.keys(data)) if (Array.isArray(data[k])) return data[k];
    return [];
}
function short(v, n) {
    v = v == null ? '' : (typeof v === 'object' ? JSON.stringify(v) : String(v));
    n = n || 120;
    return v.length > n ? v.substring(0, n) + '…' : v;
}

export function createCrudModule(cfg) {
    return {
        name: 'face-crud-' + cfg.id,
        data() {
            return {
                title: cfg.title, sub: cfg.sub || '', icon: cfg.icon || '📄',
                columns: cfg.columns || [], fields: cfg.fields || [],
                idKey: cfg.idKey || 'id',
                rowActions: cfg.rowActions || [],
                cfgCanDelete: cfg.api && typeof (cfg.api[cfg.deleteKey || 'delete'] || cfg.api.delete) === 'function',
                emptyText: cfg.emptyText || '暂无数据',
                addLabel: cfg.addLabel || '新增',
                rows: [], keyword: '', loading: false, error: '', toast: '',
                editing: false, editMode: 'add', editRow: {}, editError: '',
                actionResult: '', busy: false
            };
        },
        computed: {
            filteredRows() {
                if (!this.keyword) return this.rows;
                const kw = this.keyword.toLowerCase();
                const keys = cfg.searchKeys || Object.keys(this.rows[0] || {});
                return this.rows.filter(r => keys.some(k => String(r[k] == null ? '' : r[k]).toLowerCase().indexOf(kw) >= 0));
            }
        },
        mounted() { this.load(); },
        methods: {
            short,
            showToast(msg) { this.toast = msg; clearTimeout(this._tt); this._tt = setTimeout(() => { this.toast = ''; }, 2600); },
            async load() {
                this.loading = true; this.error = '';
                try {
                    const listFn = cfg.api && (cfg.api[cfg.listKey2 || 'list'] || cfg.api.list);
                    const data = listFn ? await unwrap(listFn()) : [];
                    this.rows = pickList(data, cfg.listKey);
                } catch (e) { this.error = e.message || String(e); this.rows = []; }
                finally { this.loading = false; }
            },
            cell(row, col) { return row[col.key] == null || row[col.key] === '' ? '-' : short(row[col.key]); },
            openAdd() {
                this.editMode = 'add'; this.editError = '';
                this.editRow = {};
                this.fields.forEach(f => { this.editRow[f.key] = f.default != null ? f.default : ''; });
                this.editing = true;
            },
            async openEdit(row) {
                this.editMode = 'edit'; this.editError = '';
                this.editRow = Object.assign({}, row);
                if (cfg.api && cfg.api.get) {
                    try {
                        const id = row[this.idKey];
                        const d = await unwrap(cfg.api.get({ [this.idKey]: id, id }));
                        if (d && typeof d === 'object') this.editRow = Object.assign({}, row, d);
                    } catch (e) { /* 用行数据兜底 */ }
                }
                this.editing = true;
            },
            closeEdit() { this.editing = false; },
            async save() {
                for (const f of this.fields) {
                    if (f.required && (this.editRow[f.key] === '' || this.editRow[f.key] == null)) {
                        this.editError = '请填写：' + f.label; return;
                    }
                }
                const saveFn = cfg.api && (cfg.api[cfg.saveKey || 'save'] || cfg.api.save);
                if (!saveFn) { this.editError = '后端暂不支持保存'; return; }
                this.busy = true; this.editError = '';
                try {
                    await unwrap(saveFn(Object.assign({}, this.editRow)));
                    this.closeEdit(); this.showToast('已保存'); this.load();
                } catch (e) { this.editError = e.message || String(e); }
                finally { this.busy = false; }
            },
            async remove(row) {
                if (!window.confirm('确认删除 ' + (row[this.idKey] || '该记录') + ' ？')) return;
                const delFn = cfg.api && (cfg.api[cfg.deleteKey || 'delete'] || cfg.api.delete);
                if (!delFn) { this.showToast('后端暂不支持删除'); return; }
                try {
                    await unwrap(delFn({ [this.idKey]: row[this.idKey], id: row[this.idKey], row }));
                    this.showToast('已删除'); this.load();
                } catch (e) { this.showToast('删除失败：' + e.message); }
            },
            async rowAction(act, row) {
                const fn = cfg.api && cfg.api[act.apiKey];
                if (!fn) { this.showToast('后端暂不支持：' + act.label); return; }
                this.busy = true;
                try {
                    const d = await unwrap(fn(row));
                    this.actionResult = '===== ' + act.label + ' =====\n' +
                        (typeof d === 'string' ? d : JSON.stringify(d, null, 2));
                } catch (e) { this.actionResult = '===== ' + act.label + ' 失败 =====\n' + e.message; }
                finally { this.busy = false; }
            },
            fieldInputType(f) { return f.type === 'password' ? 'password' : (f.type === 'number' ? 'number' : 'text'); }
        },
        template: `
            <div class="crud-page">
                <header class="crud-head">
                    <div><h2>{{ icon }} {{ title }}</h2><div class="crud-sub">{{ sub }}</div></div>
                    <div class="crud-actions">
                        <input type="text" v-model="keyword" placeholder="搜索..." class="crud-search">
                        <button class="face-btn" @click="load">🔄 刷新</button>
                        <button class="face-btn primary" @click="openAdd" v-if="fields.length">＋ {{ addLabel }}</button>
                    </div>
                </header>
                <div class="crud-error" v-if="error">{{ error }}</div>
                <div class="crud-table-wrap">
                    <table class="crud-table">
                        <thead><tr><th v-for="c in columns" :key="c.key">{{ c.label }}</th><th>操作</th></tr></thead>
                        <tbody>
                            <tr v-for="(row,i) in filteredRows" :key="i">
                                <td v-for="c in columns" :key="c.key" :title="row[c.key]">{{ cell(row, c) }}</td>
                                <td class="crud-ops">
                                    <button class="face-btn small" v-if="fields.length" @click="openEdit(row)">编辑</button>
                                    <button class="face-btn small danger" v-if="cfgCanDelete" @click="remove(row)">删除</button>
                                    <button class="face-btn small" v-for="a in rowActions" :key="a.key" @click="rowAction(a, row)">{{ a.label }}</button>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                    <div class="crud-empty" v-if="!filteredRows.length">{{ loading ? '加载中…' : emptyText }}</div>
                </div>
                <div class="crud-modal-mask" v-if="editing" @click.self="closeEdit">
                    <div class="crud-modal">
                        <div class="crud-modal-head"><h3>{{ editMode === 'add' ? addLabel : '编辑' }}</h3>
                            <button class="face-btn" @click="closeEdit">✕</button></div>
                        <div class="crud-modal-body">
                            <div class="crud-field" v-for="f in fields" :key="f.key">
                                <label>{{ f.label }}</label>
                                <select v-if="f.type === 'select'" v-model="editRow[f.key]">
                                    <option v-for="(o,i) in f.options" :key="i" :value="o.value != null ? o.value : o">{{ o.label != null ? o.label : o }}</option>
                                </select>
                                <textarea v-else-if="f.type === 'textarea'" v-model="editRow[f.key]" :rows="f.rows || 3"></textarea>
                                <input v-else :type="fieldInputType(f)" v-model="editRow[f.key]" :placeholder="f.placeholder || ''">
                            </div>
                            <div class="crud-edit-error" v-if="editError">{{ editError }}</div>
                        </div>
                        <div class="crud-modal-foot">
                            <button class="face-btn" @click="closeEdit">取消</button>
                            <button class="face-btn primary" :disabled="busy" @click="save">{{ busy ? '保存中…' : '保存' }}</button>
                        </div>
                    </div>
                </div>
                <div class="crud-result" v-if="actionResult">
                    <div class="crud-modal-head"><h3>执行结果</h3><button class="face-btn" @click="actionResult=''">✕</button></div>
                    <pre>{{ actionResult }}</pre>
                </div>
                <div class="crud-toast" v-if="toast">{{ toast }}</div>
            </div>
        `,
        style: `
            .crud-page { padding:16px; height:100%; box-sizing:border-box; overflow:auto; }
            .crud-head { display:flex; justify-content:space-between; align-items:center; margin-bottom:14px; flex-wrap:wrap; gap:10px; }
            .crud-head h2 { margin:0 0 4px; font-size:18px; }
            .crud-sub { font-size:12px; opacity:.65; }
            .crud-actions { display:flex; gap:8px; align-items:center; }
            .crud-search { padding:7px 10px; border:1px solid var(--ui-border,#444); border-radius:5px;
                background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); }
            .crud-error { padding:10px; color:#d94848; background:rgba(217,72,72,.1); border-radius:5px; margin-bottom:10px; }
            .crud-table-wrap { overflow:auto; }
            .crud-table { width:100%; border-collapse:collapse; font-size:13px; }
            .crud-table th, .crud-table td { padding:8px 10px; border:1px solid var(--ui-border,#383838); text-align:left; }
            .crud-table th { background:var(--ui-surface-2,#252525); position:sticky; top:0; }
            .crud-table tr:hover td { background:var(--ui-surface-2,#222); }
            .crud-ops { white-space:nowrap; }
            .crud-ops .face-btn { margin-right:4px; }
            .face-btn.small { padding:4px 9px; font-size:12px; }
            .face-btn.danger { color:#d94848; }
            .crud-empty { padding:30px; text-align:center; opacity:.6; }
            .crud-modal-mask { position:fixed; inset:0; background:rgba(0,0,0,.5); z-index:2000; display:flex; align-items:center; justify-content:center; }
            .crud-modal { width:min(560px,92vw); max-height:86vh; overflow:auto; background:var(--ui-surface,#fff);
                border-radius:10px; box-shadow:0 12px 40px rgba(0,0,0,.3); }
            .crud-modal-head { display:flex; justify-content:space-between; align-items:center; padding:14px 18px;
                border-bottom:1px solid var(--ui-border,#333); }
            .crud-modal-head h3 { margin:0; font-size:16px; }
            .crud-modal-body { padding:18px; }
            .crud-field { margin-bottom:12px; }
            .crud-field label { display:block; font-size:12px; opacity:.75; margin-bottom:4px; }
            .crud-field input, .crud-field select, .crud-field textarea { width:100%; box-sizing:border-box;
                padding:8px 10px; border:1px solid var(--ui-border,#444); border-radius:5px;
                background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); font-family:inherit; }
            .crud-edit-error { color:#d94848; font-size:12px; margin-top:8px; }
            .crud-modal-foot { display:flex; justify-content:flex-end; gap:8px; padding:14px 18px;
                border-top:1px solid var(--ui-border,#333); }
            .crud-result { margin-top:16px; background:var(--ui-surface,#fff); border:1px solid var(--ui-border,#333); border-radius:8px; }
            .crud-result pre { padding:14px; margin:0; max-height:300px; overflow:auto; font-size:12px; white-space:pre-wrap; }
            .crud-toast { position:fixed; right:20px; bottom:20px; background:#1f2329; color:#fff; padding:10px 16px;
                border-radius:6px; z-index:3000; font-size:12px; }
        `
    };
}
