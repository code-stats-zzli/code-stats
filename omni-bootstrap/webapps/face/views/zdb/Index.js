/**
 * ZDB 嵌入式数据引擎（SimpleVue 标准组件版）
 *
 * 按 omni-dev demo/zdb 真实功能 1:1 重写：
 *   - 左侧库表树（分组折叠）+ 状态面板
 *   - 数据浏览：表格 / 过滤 / 分页 / 编辑 / 删除 / 新增行弹窗
 *   - 命令行：SQL 执行 / 多结果集 / 历史
 *   - 配置：扁平化配置展示
 *   - 立即持久化
 * 全部用 v-for / v-if / v-show + data/methods，未使用命令式 DOM 外壳。
 */
import { zdbApi, unwrap } from '../_api/index.js';
import demoCss from './demo.js';

function esc(s) {
    return String(s == null ? '' : s).replace(/&/g, '&amp;').replace(/</g, '&lt;')
        .replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}
function short(s) { s = String(s == null ? '' : s); return s.length > 300 ? s.substring(0, 300) + '…' : s; }
function display(v) {
    if (v == null) return '';
    if (typeof v === 'object') return JSON.stringify(v);
    return String(v);
}

export const ZdbModule = {
    name: 'zdb-module',
    data() {
        return {
            tables: [],
            groups: [],            // [{name, open, tables:[]}]
            status: {},
            enabled: true,
            group: '',
            table: '',
            idField: 'id',
            keys: [],
            rows: [],
            total: 0,
            offset: 0,
            limit: 500,
            filter: '',
            view: 'data',          // data | sql | config
            introOpen: false,
            // 编辑弹窗
            editing: false,
            editTitle: '',
            editFields: [],        // [{key, value}]
            editError: '',
            // SQL
            sql: '',
            sqlOutput: '',         // HTML
            sqlHistory: [],
            // 配置
            config: [],            // [{key, value}]
            toast: '',
            busy: false
        };
    },
    computed: {
        crumb() {
            return this.table ? (this.group + ' / ' + this.table + '  （主键：' + this.idField + '）') : '请选择一张表';
        },
        filteredRows() {
            if (!this.filter) return this.rows;
            const f = this.filter.toLowerCase();
            return this.rows.filter(row =>
                Object.keys(row).some(k =>
                    String(k).toLowerCase().indexOf(f) >= 0 ||
                    String(display(row[k])).toLowerCase().indexOf(f) >= 0));
        },
        rowSummary() {
            return '显示 ' + this.filteredRows.length + ' / ' + this.total + ' 行' + (this.filter ? '（已过滤）' : '');
        },
        canPrev() { return this.offset >= this.limit; },
        canNext() { return this.offset + this.limit < this.total; }
    },
    mounted() { this.loadOverview(); },
    methods: {
        esc, short, display,
        showToast(msg) {
            this.toast = msg;
            clearTimeout(this._toastTimer);
            this._toastTimer = setTimeout(() => { this.toast = ''; }, 2600);
        },
        async loadOverview() {
            this.busy = true;
            try {
                const data = await unwrap(zdbApi.overview());
                this.tables = data.tables || [];
                this.status = data.status || {};
                this.enabled = !!this.status.enabled;
                this.buildGroups();
                if (!this.table && this.tables.length) {
                    const t = this.tables[0];
                    this.selectTable(t.group, t.table, t.idField);
                }
            } catch (e) { this.showToast('错误：' + e.message); }
            finally { this.busy = false; }
        },
        buildGroups() {
            const g = {};
            this.tables.forEach(t => { (g[t.group] = g[t.group] || []).push(t); });
            const prev = {};
            this.groups.forEach(x => { prev[x.name] = x.open; });
            this.groups = Object.keys(g).map(name => ({
                name, open: prev[name] !== undefined ? prev[name] : true, tables: g[name]
            }));
        },
        toggleGroup(g) { g.open = !g.open; },
        selectTable(group, table, idField) {
            this.group = group;
            this.table = table;
            this.idField = idField || 'id';
            this.offset = 0;
            this.filter = '';
            this.loadRows();
        },
        async loadRows() {
            if (!this.group || !this.table) return;
            try {
                const data = await unwrap(zdbApi.rows({
                    group: this.group, table: this.table, limit: this.limit, offset: this.offset
                }));
                this.rows = data.rows || [];
                this.keys = data.keys || [];
                this.total = data.total || 0;
            } catch (e) { this.showToast('错误：' + e.message); }
        },
        prevPage() { if (this.canPrev) { this.offset -= this.limit; this.loadRows(); } },
        nextPage() { if (this.canNext) { this.offset += this.limit; this.loadRows(); } },
        setView(v) {
            this.view = v;
            if (v === 'config') this.loadConfig();
            if (v === 'sql') this.loadHistory();
        },
        toggleIntro() { this.introOpen = !this.introOpen; },
        // ---- 行编辑 ----
        openEditor(row) {
            const source = row || {};
            this.editTitle = row ? '编辑行' : '新增行';
            this.editError = '';
            let keys = this.keys.slice();
            Object.keys(source).forEach(k => { if (keys.indexOf(k) < 0) keys.push(k); });
            if (!row) keys = [this.idField];
            this.editFields = keys.map(k => ({ key: k, value: display(source[k]) }));
            this.editing = true;
        },
        closeEditor() { this.editing = false; },
        async saveRow() {
            const row = {};
            for (const f of this.editFields) {
                const raw = String(f.value || '').trim();
                if (raw === '') { row[f.key] = ''; continue; }
                try { row[f.key] = JSON.parse(raw); } catch (e) { row[f.key] = raw; }
            }
            const id = row[this.idField];
            if (id === undefined || id === '' || id === null) {
                this.editError = '必须填写主键：' + this.idField;
                return;
            }
            try {
                await unwrap(zdbApi.save({ group: this.group, table: this.table, idField: this.idField, row }));
                this.closeEditor();
                await this.loadRows();
                await this.loadOverview();
                this.showToast('已保存');
            } catch (e) { this.editError = e.message; }
        },
        async deleteRow(row) {
            const id = row[this.idField];
            if (id === undefined || id === null) { this.showToast('该行缺少主键字段 ' + this.idField); return; }
            if (!window.confirm('确认删除 ' + this.table + ' 中 id = ' + id + ' 的行？')) return;
            try {
                await unwrap(zdbApi.delete({ group: this.group, table: this.table, idField: this.idField, id }));
                await this.loadRows();
                await this.loadOverview();
                this.showToast('已删除');
            } catch (e) { this.showToast('错误：' + e.message); }
        },
        // ---- SQL ----
        async runSql() {
            if (!this.sql.trim()) return;
            this.sqlOutput = '<div class="zdb-empty">执行中…</div>';
            try {
                const data = await unwrap(zdbApi.sql({ sql: this.sql }));
                let html = '';
                (data.results || []).forEach((r, i) => {
                    const head = r.type === 'update'
                        ? (r.updateCount + ' 行受影响') : (r.rowCount + ' 行');
                    html += '<div class="zdb-sql-result"><div class="zdb-sql-result-head">结果 ' + (i + 1) + ' · ' + esc(r.type) + ' · ' + head + '</div>';
                    if (r.type === 'select' && (r.columns || []).length) {
                        html += '<table class="zdb-table"><thead><tr>' +
                            r.columns.map(c => '<th>' + esc(c) + '</th>').join('') + '</tr></thead><tbody>' +
                            (r.rows || []).map(cells => '<tr>' + cells.map(c =>
                                '<td>' + esc(short(String(c))) + '</td>').join('') + '</tr>').join('') + '</tbody></table>';
                    }
                    html += '</div>';
                });
                html += '<div class="zdb-sql-result-head">耗时 ' + esc(data.elapsedMs) + ' ms</div>';
                this.sqlOutput = html || '<div class="zdb-empty">无结果</div>';
                this.loadHistory();
                this.loadOverview();
            } catch (e) {
                this.sqlOutput = '<div class="zdb-sql-error">' + esc(e.message) + '</div>';
            }
        },
        sqlExamples() {
            this.sql = '-- 常用查询\nSELECT * FROM database__datasource_config;\nSELECT COUNT(*) FROM user__user;';
        },
        onSqlKey(e) {
            if (e.ctrlKey && e.key === 'Enter') { e.preventDefault(); this.runSql(); }
        },
        async loadHistory() {
            try {
                const data = await unwrap(zdbApi.overview());
                this.sqlHistory = data.history || [];
            } catch (e) { /* ignore */ }
        },
        pickHistory(h) { this.sql = h.sql; },
        // ---- 配置 ----
        async loadConfig() {
            try {
                const cfg = await unwrap(zdbApi.config());
                const rows = [];
                const walk = (obj, prefix) => {
                    Object.keys(obj || {}).forEach(k => {
                        const v = obj[k];
                        const key = prefix ? prefix + '.' + k : k;
                        if (v && typeof v === 'object' && !Array.isArray(v)) walk(v, key);
                        else rows.push({ key, value: JSON.stringify(v) });
                    });
                };
                walk(cfg, '');
                this.config = rows;
            } catch (e) { this.config = [{ key: '错误', value: e.message }]; }
        },
        async persist() {
            try {
                await unwrap(zdbApi.persist());
                this.showToast('已持久化到磁盘');
                this.loadOverview();
            } catch (e) { this.showToast('错误：' + e.message); }
        }
    },
    template: `
        <div class="zdb-app">
            <header class="zdb-header">
                <div class="zdb-title">
                    <span class="zdb-logo">Z</span>
                    <div><h1>ZDB 内存数据库</h1>
                        <p>com.omni.framework.zdb · 启动加载磁盘 JSON · 操作走内存 · 定时持久化回文件</p></div>
                </div>
                <div class="zdb-header-actions">
                    <span class="zdb-badge" :class="{ off: !enabled }">{{ enabled ? ('ZDB 内存库 · ' + (status.tableCount||0) + ' 表 / ' + (status.rowCount||0) + ' 行') : '磁盘模式（SQL/CRUD 不可用）' }}</span>
                    <button class="zdb-btn" :disabled="!enabled" @click="persist">立即持久化</button>
                    <button class="zdb-btn subtle" @click="loadOverview">刷新</button>
                </div>
            </header>

            <section class="zdb-intro">
                <div class="zdb-intro-head"><h2>功能与使用</h2>
                    <button class="zdb-link" @click="toggleIntro">{{ introOpen ? '收起' : '展开' }}</button></div>
                <div class="zdb-intro-body" :class="{ collapsed: !introOpen }">
                    <div class="zdb-intro-grid">
                        <div class="zdb-intro-card"><h3>它是什么</h3>
                            <p>ZDB 是内置嵌入式 SQL 数据库。启动时把 resources/分组/表.json 加载进内存，增删改查走内存，定时写回文件。业务代码仍调用 JsonTableStore，无需改动。</p></div>
                        <div class="zdb-intro-card"><h3>如何启用</h3>
                            <p>application.properties 设置 storage.backend=zdb（默认）启用；zdb.config 指向专属配置。建表语句在 resources/zdb/schema.sql，启动自动执行。</p></div>
                        <div class="zdb-intro-card"><h3>三步上手</h3>
                            <ol><li>左侧展开分组 → 选中表，右侧显示数据</li><li>点新增/编辑/删除做增删改，改动进内存</li><li>切到命令行执行 SQL，或点立即持久化写回文件</li></ol></div>
                        <div class="zdb-intro-card"><h3>SQL 提示</h3>
                            <p>表名格式为 分组__表名。0.1.0 支持 CREATE/INSERT/SELECT/UPDATE/DELETE 与事务，不支持 NULL、小数、LIKE、别名。</p></div>
                    </div>
                </div>
            </section>

            <div class="zdb-main">
                <aside class="zdb-sidebar">
                    <div class="zdb-sidebar-head"><span>数据库 / 表</span><span class="zdb-meta">{{ tables.length }} 张</span></div>
                    <div class="zdb-status-box">
                        <template v-if="enabled">
                            数据库：<b>{{ status.database }}</b><br>
                            版本：<b>{{ status.version }}</b><br>
                            持久化周期：<b>{{ status.persistIntervalSeconds }}s</b><br>
                            上次持久化：<b>{{ status.lastPersistAt ? new Date(status.lastPersistAt).toLocaleString() : '未执行' }}</b>
                        </template>
                        <template v-else>{{ status.hint || '未启用' }}</template>
                    </div>
                    <div class="zdb-tree">
                        <div class="zdb-group" v-for="g in groups" :key="g.name" :class="{ collapsed: !g.open }">
                            <div class="zdb-group-title" @click="toggleGroup(g)"><span>{{ g.open ? '▾' : '▸' }}</span><span>{{ g.name }}</span></div>
                            <div class="zdb-group-items">
                                <div class="zdb-table-item" v-for="t in g.tables" :key="t.table"
                                     :class="{ active: t.group===group && t.table===table }"
                                     @click="selectTable(t.group, t.table, t.idField)">
                                    <span>{{ t.table }}</span><span class="cnt">{{ t.rowCount }}</span>
                                </div>
                            </div>
                        </div>
                        <div class="zdb-empty" v-if="!groups.length">无表</div>
                    </div>
                </aside>

                <section class="zdb-work">
                    <div class="zdb-tabs">
                        <button class="zdb-tab" :class="{ active: view==='data' }" @click="setView('data')">数据浏览</button>
                        <button class="zdb-tab" :class="{ active: view==='sql' }" @click="setView('sql')">命令行</button>
                        <button class="zdb-tab" :class="{ active: view==='config' }" @click="setView('config')">配置</button>
                    </div>

                    <div class="zdb-view" :class="{ active: view==='data' }">
                        <div class="zdb-toolbar">
                            <div class="zdb-crumb">{{ crumb }}</div>
                            <div class="zdb-toolbar-right">
                                <input class="zdb-input" v-model="filter" placeholder="过滤（字段名或值）">
                                <button class="zdb-btn primary" @click="openEditor(null)">新增行</button>
                            </div>
                        </div>
                        <div class="zdb-table-wrap">
                            <table class="zdb-table">
                                <thead><tr><th v-for="k in keys" :key="k">{{ k }}</th><th>操作</th></tr></thead>
                                <tbody>
                                    <tr v-for="(row, idx) in filteredRows" :key="idx">
                                        <td v-for="k in keys" :key="k" :title="display(row[k])">{{ short(display(row[k])) }}</td>
                                        <td class="zdb-ops">
                                            <button class="zdb-btn small" @click="openEditor(row)">编辑</button>
                                            <button class="zdb-btn small" @click="deleteRow(row)">删除</button>
                                        </td>
                                    </tr>
                                </tbody>
                            </table>
                            <div class="zdb-empty" v-show="!keys.length">{{ table ? '该表暂无数据' : '左侧选择一张表查看数据' }}</div>
                        </div>
                        <div class="zdb-footer">
                            <span>{{ rowSummary }}</span>
                            <div>
                                <button class="zdb-btn small" :disabled="!canPrev" @click="prevPage">上一页</button>
                                <button class="zdb-btn small" :disabled="!canNext" @click="nextPage">下一页</button>
                            </div>
                        </div>
                    </div>

                    <div class="zdb-view" :class="{ active: view==='sql' }">
                        <div class="zdb-sql-bar">
                            <textarea class="zdb-sql-input" v-model="sql" rows="4" @keydown="onSqlKey"
                                      placeholder="输入 SQL，Ctrl+Enter 执行&#10;例如：SELECT * FROM database__datasource_config"></textarea>
                            <div class="zdb-sql-actions">
                                <button class="zdb-btn primary" @click="runSql">执行 (Ctrl+Enter)</button>
                                <button class="zdb-btn subtle" @click="sqlExamples">示例</button>
                            </div>
                        </div>
                        <div class="zdb-sql-output" v-html="sqlOutput || '<div class=&quot;zdb-empty&quot;>输入 SQL 并点击执行</div>'"></div>
                        <div class="zdb-history">
                            <div class="zdb-history-head">最近执行</div>
                            <div class="zdb-history-item" v-for="(h,i) in sqlHistory" :key="i" :title="h.sql" @click="pickHistory(h)">{{ h.sql }}</div>
                            <div class="zdb-history-item" v-if="!sqlHistory.length">暂无记录</div>
                        </div>
                    </div>

                    <div class="zdb-view" :class="{ active: view==='config' }">
                        <div class="zdb-config-box">
                            <div class="zdb-config-row" v-for="(c,i) in config" :key="i">
                                <span class="zdb-config-key">{{ c.key }}</span><span class="zdb-config-val">{{ c.value }}</span>
                            </div>
                            <div class="zdb-empty" v-if="!config.length">加载中…</div>
                        </div>
                    </div>
                </section>
            </div>

            <div class="zdb-modal" :class="{ show: editing }" v-show="editing">
                <div class="zdb-modal-card">
                    <div class="zdb-modal-head"><h3>{{ editTitle }}</h3><button class="zdb-link" @click="closeEditor">关闭</button></div>
                    <div class="zdb-modal-body">
                        <div class="zdb-field" v-for="(f,i) in editFields" :key="i">
                            <label>{{ f.key }}</label>
                            <textarea v-model="f.value" :rows="f.value && f.value.indexOf('{')===0 ? 4 : 1"></textarea>
                        </div>
                    </div>
                    <div class="zdb-modal-foot">
                        <span class="zdb-error">{{ editError }}</span>
                        <button class="zdb-btn" @click="closeEditor">取消</button>
                        <button class="zdb-btn primary" @click="saveRow">保存</button>
                    </div>
                </div>
            </div>

            <div class="zdb-toast" v-if="toast">{{ toast }}</div>
        </div>
    `,
    style: demoCss + `
        .zdb-toast { position:fixed; right:20px; bottom:20px; background:#1f2329; color:#fff; padding:10px 16px;
            border-radius:6px; z-index:3000; font-size:12px; }
    `
};
