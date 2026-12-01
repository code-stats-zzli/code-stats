/**
 * 数据库浏览器模块（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + ui-table 表格 + vue/shared/http
 */
import { ModulePage } from '../_shared/index.js';
import { dbApi } from '../_api/index.js';

export const DbModule = {
    name: 'face-db-module',
    components: { 'module-page': ModulePage },
    data() {
        return {
            loading: false,
            error: '',
            databases: [],
            currentDb: '',
            tables: [],
            currentTable: '',
            columns: [],
            rows: [],
            sql: 'SELECT * FROM ',
            sqlResult: null,
            page: 1,
            pageSize: 20,
            activeTab: 'browse'
        };
    },
    computed: {
        actions() {
            return [
                { key: 'browse', label: '浏览', icon: '📋', primary: this.activeTab === 'browse' },
                { key: 'sql', label: 'SQL', icon: '⌨️', primary: this.activeTab === 'sql' },
                { key: 'refresh', label: '刷新', icon: '🔄' }
            ];
        },
        tableColumns() {
            return this.columns.map(c => ({
                prop: c.name || c.columnName || c.field,
                title: c.name || c.columnName || c.field
            }));
        },
        pagedRows() {
            const start = (this.page - 1) * this.pageSize;
            return this.rows.slice(start, start + this.pageSize);
        },
        totalPages() { return Math.max(1, Math.ceil(this.rows.length / this.pageSize)); },
        sqlColumns() {
            if (!this.sqlResult || !this.sqlResult.columns) return [];
            return this.sqlResult.columns.map(c => ({ prop: c, title: c }));
        },
        sqlRows() { return (this.sqlResult && this.sqlResult.rows) || []; }
    },
    mounted() { this.loadDatabases(); },
    methods: {
        onAction(key) {
            if (key === 'browse') this.activeTab = 'browse';
            else if (key === 'sql') this.activeTab = 'sql';
            else if (key === 'refresh') this.loadDatabases();
        },
        async loadDatabases() {
            this.loading = true; this.error = '';
            try {
                const data = await dbApi.databases();
                this.databases = Array.isArray(data) ? data : (data.databases || []);
                if (this.databases.length && !this.currentDb) {
                    this.currentDb = typeof this.databases[0] === 'string'
                        ? this.databases[0] : (this.databases[0].name || this.databases[0].database);
                    await this.loadTables();
                }
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async loadTables() {
            if (!this.currentDb) return;
            this.loading = true; this.error = '';
            try {
                const data = await dbApi.tables({ database: this.currentDb });
                this.tables = Array.isArray(data) ? data : (data.tables || []);
                if (this.tables.length) {
                    const first = this.tables[0];
                    this.currentTable = typeof first === 'string' ? first : (first.name || first.tableName);
                    await this.loadTableData();
                }
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async loadTableData() {
            if (!this.currentDb || !this.currentTable) return;
            this.loading = true; this.error = '';
            try {
                const data = await dbApi.tableData({ database: this.currentDb, table: this.currentTable });
                this.rows = Array.isArray(data) ? data : (data.rows || []);
                this.columns = data.columns || (this.rows.length
                    ? Object.keys(this.rows[0]).map(k => ({ name: k })) : []);
                this.page = 1;
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async runSql() {
            if (!this.sql.trim()) return;
            this.loading = true; this.error = '';
            try {
                this.sqlResult = await dbApi.sqlQuery({ sql: this.sql, database: this.currentDb });
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        pickTable(t) {
            this.currentTable = typeof t === 'string' ? t : (t.name || t.tableName);
            this.loadTableData();
        },
        goPage(p) { if (p >= 1 && p <= this.totalPages) this.page = p; }
    },
    template: `
        <module-page title="数据库浏览器" sub="数据源 / 表结构 / 数据 / SQL 查询"
                     icon="🗄️" :actions="actions" :loading="loading" :error="error"
                     @action="onAction" @retry="loadDatabases">

            <div v-if="activeTab === 'browse'" style="display:flex;gap:14px;height:100%;min-height:0;">
                <aside class="db-side">
                    <div class="db-side-title">数据库 / 表</div>
                    <div class="db-group" v-for="db in databases" :key="db">
                        <div class="db-group-name" @click="currentDb = (typeof db==='string'?db:db.name); loadTables()">
                            🗃️ {{ typeof db === 'string' ? db : (db.name || db.database) }}
                        </div>
                        <div class="db-table" v-for="t in tables" :key="t"
                             :class="{active: currentTable === (typeof t==='string'?t:(t.name||t.tableName))}"
                             @click="pickTable(t)">
                            {{ typeof t === 'string' ? t : (t.name || t.tableName) }}
                        </div>
                    </div>
                    <div v-if="!databases.length" class="db-empty">暂无数据库</div>
                </aside>
                <main class="db-main">
                    <div class="db-crumb">{{ currentDb }} <span v-if="currentTable"> / {{ currentTable }}</span></div>
                    <div class="db-table-wrap">
                        <table class="face-table" v-if="pagedRows.length">
                            <thead><tr><th v-for="c in tableColumns" :key="c.prop">{{ c.title }}</th></tr></thead>
                            <tbody>
                            <tr v-for="(row,i) in pagedRows" :key="i">
                                <td v-for="c in tableColumns" :key="c.prop" :title="row[c.prop]">{{ row[c.prop] }}</td>
                            </tr>
                            </tbody>
                        </table>
                        <div class="face-empty" v-else>选择左侧数据表查看内容</div>
                    </div>
                    <div class="face-pagination" v-if="rows.length">
                        <button class="face-page-btn" @click="goPage(page-1)" :disabled="page<=1">上一页</button>
                        <span class="face-page-info">第 {{ page }} / {{ totalPages }} 页 · 共 {{ rows.length }} 行</span>
                        <button class="face-page-btn" @click="goPage(page+1)" :disabled="page>=totalPages">下一页</button>
                    </div>
                </main>
            </div>

            <div v-else style="display:flex;flex-direction:column;gap:12px;height:100%;min-height:0;">
                <div class="db-sql-bar">
                    <textarea v-model="sql" rows="4" placeholder="输入 SQL 查询语句"></textarea>
                    <button class="face-btn primary" @click="runSql">▶ 执行</button>
                </div>
                <div class="db-table-wrap" style="flex:1;">
                    <table class="face-table" v-if="sqlRows.length">
                        <thead><tr><th v-for="c in sqlColumns" :key="c.prop">{{ c.title }}</th></tr></thead>
                        <tbody>
                        <tr v-for="(row,i) in sqlRows" :key="i">
                            <td v-for="c in sqlColumns" :key="c.prop">{{ row[c.prop] }}</td>
                        </tr>
                        </tbody>
                    </table>
                    <div class="face-empty" v-else>执行 SQL 查询后显示结果</div>
                </div>
            </div>
        </module-page>
    `,
    style: `
        .db-side{width:220px;flex-shrink:0;background:rgba(255,255,255,.7);
            border:1px solid rgba(0,102,255,.16);border-radius:12px;padding:10px;overflow:auto}
        .db-side-title{font-size:12px;color:#64748b;font-weight:600;padding:4px 8px 10px}
        .db-group{margin-bottom:8px}
        .db-group-name{padding:7px 8px;font-size:13px;font-weight:500;color:#1e293b;
            border-radius:8px;cursor:pointer}
        .db-group-name:hover{background:rgba(0,102,255,.08)}
        .db-table{padding:6px 8px 6px 20px;font-size:12px;color:#475569;
            border-radius:8px;cursor:pointer}
        .db-table:hover{background:rgba(0,102,255,.06)}
        .db-table.active{background:#0066ff;color:#fff}
        .db-empty{padding:20px;text-align:center;color:#94a3b8;font-size:12px}
        .db-main{flex:1;min-width:0;display:flex;flex-direction:column;gap:10px}
        .db-crumb{font-size:13px;color:#64748b;font-family:monospace}
        .db-crumb span{color:var(--accent-primary,#0066ff)}
        .db-table-wrap{overflow:auto;flex:1;min-height:0}
        .db-sql-bar{display:flex;gap:10px;align-items:flex-start}
        .db-sql-bar textarea{flex:1;font-family:monospace;font-size:13px}
    `
};
