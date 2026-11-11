/**
 * 数据库：整合「数据源 + 驱动 + 连接管理 + 表浏览 + SQL」
 * 采用左侧资源树 + 右侧 Tab 布局，复用 ui-table / ui-code-editor
 */
import { get, post } from '../utils/http.js';
import { PageHeader } from './_PageHeader.js';
import { StatusBadge } from './_StatusBadge.js';

export const Database = {
    components: { PageHeader, StatusBadge },
    template: `
        <div class="cs-page">
            <page-header title="⚡ 数据库" sub="数据源 / 驱动 / 表浏览 / SQL 查询">
                <button class="cs-btn" @click="openTab('datasource')">📋 数据源管理</button>
                <button class="cs-btn" @click="openTab('driver')">🔌 驱动管理</button>
                <button class="cs-btn" @click="reload">🔄 刷新</button>
            </page-header>

            <div class="cs-page-body" style="flex-direction:row;gap:16px">
                <!-- 左侧树 -->
                <aside class="cs-panel" style="width:260px;flex-shrink:0;overflow:auto">
                    <div class="cs-muted" style="margin-bottom:8px;font-size:12px">数据源</div>
                    <div v-for="ds in datasources" :key="ds.id"
                         class="db-ds-item"
                         :class="{active: currentDsId === ds.id}"
                         @click="selectDataSource(ds)">
                        <span>{{ds.name}}</span>
                        <span class="db-ds-type">{{ds.dbType}}</span>
                    </div>
                    <div v-if="!datasources.length" class="cs-empty">暂无数据源</div>

                    <div v-if="currentDsId" class="cs-muted" style="margin:12px 0 8px;font-size:12px">
                        表 · {{currentDb || '—'}}
                    </div>
                    <div v-for="t in tables" :key="t.name"
                         class="db-table-item"
                         :class="{active: currentTable === t.name}"
                         @click="selectTable(t.name)">
                        📄 {{t.name}}
                    </div>
                </aside>

                <!-- 右侧内容 -->
                <main class="cs-panel" style="flex:1;min-width:0;padding:0">
                    <div class="db-tabs">
                        <button class="db-tab" :class="{active: tab==='props'}" @click="tab='props'">属性</button>
                        <button class="db-tab" :class="{active: tab==='data'}"  @click="tab='data'; loadData()">数据</button>
                        <button class="db-tab" :class="{active: tab==='sql'}"   @click="tab='sql'">SQL 查询</button>
                    </div>

                    <div class="db-tab-body">
                        <div v-if="tab==='props'" class="cs-scroll">
                            <div v-if="!currentTable" class="cs-empty">请从左侧选择一张表</div>
                            <template v-else>
                                <h3 style="margin:0 0 12px;color:var(--cs-accent)">{{currentDb}}.{{currentTable}}</h3>
                                <ui-table :columns="propColumns" :data="propRows" border></ui-table>
                            </template>
                        </div>

                        <div v-if="tab==='data'" class="cs-scroll">
                            <div v-if="!currentTable" class="cs-empty">请从左侧选择一张表</div>
                            <template v-else>
                                <div v-if="loading" class="cs-loading">加载中...</div>
                                <ui-table v-else :columns="dataColumns" :data="dataRows"></ui-table>
                            </template>
                        </div>

                        <div v-if="tab==='sql'" class="db-sql-pane">
                            <ui-code-editor ref="sqlEditor" v-model="sqlText" language="sql"
                                            height="180px" @execute="execSql"></ui-code-editor>
                            <div style="display:flex;gap:8px;margin:10px 0">
                                <button class="cs-btn primary" @click="execSql">▶️ 执行</button>
                                <button class="cs-btn" @click="sqlText=''">🗑 清空</button>
                                <button class="cs-btn" @click="fillExample">📋 示例</button>
                            </div>
                            <div class="cs-scroll" style="flex:1;min-height:0">
                                <div v-if="sqlError" class="cs-error">{{sqlError}}</div>
                                <ui-table v-else-if="sqlResult.length"
                                          :columns="sqlColumns" :data="sqlResult"></ui-table>
                            </div>
                        </div>
                    </div>
                </main>
            </div>
        </div>
    `,
    data() {
        return {
            tab: 'props',
            datasources: [],
            currentDsId: null,
            currentDb: '',
            tables: [],
            currentTable: null,
            loading: false,
            propColumns: [
                { title: '列名', prop: 'columnName' },
                { title: '类型', prop: 'typeName' },
                { title: '可空', prop: 'nullable' },
                { title: '备注', prop: 'remarks' }
            ],
            propRows: [],
            dataColumns: [],
            dataRows: [],
            sqlText: 'SELECT 1 AS test;',
            sqlError: '',
            sqlResult: [],
            sqlColumns: []
        };
    },
    methods: {
        async reload() {
            try {
                const list = await get('/datasource/api/list');
                this.datasources = Array.isArray(list) ? list : [];
            } catch (e) {
                console.warn('[DB] 加载数据源失败', e);
            }
        },
        async selectDataSource(ds) {
            this.currentDsId = ds.id;
            this.currentDb = ds.databaseName || '';
            this.currentTable = null;
            this.propRows = [];
            this.dataRows = [];
            this.sqlResult = [];
            try {
                const list = await get('/dbclient/api/tables', {
                    db: this.currentDb, dsId: ds.id
                });
                this.tables = Array.isArray(list) ? list : [];
            } catch (e) {
                console.warn('[DB] 加载表失败', e);
                this.tables = [];
            }
        },
        async selectTable(name) {
            this.currentTable = name;
            this.tab = 'props';
            try {
                const cols = await get('/dbclient/api/columns', {
                    db: this.currentDb, table: name, dsId: this.currentDsId
                });
                this.propRows = (Array.isArray(cols) ? cols : []).map(c => ({
                    columnName: c.columnName,
                    typeName: c.typeName,
                    nullable: c.nullable === 'YES' ? '是' : '否',
                    remarks: c.remarks || '-'
                }));
            } catch (e) {
                this.propRows = [];
            }
        },
        async loadData() {
            if (!this.currentTable) return;
            this.loading = true;
            try {
                const r = await get('/dbclient/api/tableData', {
                    db: this.currentDb, table: this.currentTable,
                    page: 1, pageSize: 20, dsId: this.currentDsId
                });
                const records = r.records || [];
                this.dataRows = records;
                this.dataColumns = records.length
                    ? Object.keys(records[0]).map(k => ({ title: k, prop: k }))
                    : [];
            } catch (e) {
                this.dataRows = [];
            } finally { this.loading = false; }
        },
        async execSql() {
            if (!this.currentDb) { this.sqlError = '请先选择数据源'; return; }
            this.sqlError = '';
            this.sqlResult = [];
            try {
                const data = await post('/dbclient/api/sqlQuery', {
                    db: this.currentDb, sql: this.sqlText, dsId: this.currentDsId
                });
                if (data.error) throw new Error(data.error);
                if (Array.isArray(data) && data.length) {
                    this.sqlResult = data;
                    this.sqlColumns = Object.keys(data[0]).map(k => ({ title: k, prop: k }));
                } else {
                    this.sqlResult = [];
                    this.sqlColumns = [];
                }
            } catch (e) {
                this.sqlError = e.message;
            }
        },
        fillExample() {
            this.sqlText = this.currentTable
                ? 'SELECT * FROM `' + this.currentTable + '` LIMIT 20;'
                : 'SELECT 1 AS test;';
        },
        openTab(which) {
            const url = which === 'datasource'
                ? '../db/datasource-manager.html'
                : '../db/driver/driver-manager.html';
            window.open(url, '_blank', 'width=1200,height=800');
        }
    },
    mounted() { this.reload(); },
    style: `
    .db-ds-item{padding:8px 12px;border-radius:10px;cursor:pointer;font-size:13px;display:flex;justify-content:space-between;margin-bottom:2px}
    .db-ds-item:hover{background:rgba(0,102,255,.08)}
    .db-ds-item.active{background:var(--cs-accent);color:#fff}
    .db-ds-type{font-size:11px;opacity:.7}
    .db-table-item{padding:6px 12px;border-radius:8px;cursor:pointer;font-size:12.5px;color:var(--cs-text-dark)}
    .db-table-item:hover{background:rgba(0,102,255,.08)}
    .db-table-item.active{background:rgba(0,102,255,.15);color:var(--cs-accent);font-weight:600}
    .db-tabs{display:flex;gap:4px;padding:10px 12px 0;border-bottom:1px solid rgba(0,102,255,.15)}
    .db-tab{padding:8px 18px;background:transparent;border:none;border-bottom:2px solid transparent;color:var(--cs-text-muted);font-size:13px;cursor:pointer;font-family:inherit}
    .db-tab:hover{color:var(--cs-accent)}
    .db-tab.active{color:var(--cs-accent);border-bottom-color:var(--cs-accent);font-weight:600}
    .db-tab-body{flex:1;min-height:0;padding:14px;overflow:hidden;display:flex;flex-direction:column}
    .db-sql-pane{flex:1;display:flex;flex-direction:column;min-height:0}
    `
};