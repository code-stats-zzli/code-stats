import { apiUrl } from '../api.js';

export const Database = {
    template: `
        <div style="display:flex; gap:16px; height:600px;">
            <aside class="card" style="width:280px; overflow-y:auto;">
                <div style="font-weight:600; color:#0066ff; margin-bottom:12px;">🗄️ 数据库</div>
                <div v-for="(db, i) in databases" :key="i">
                    <div @click="toggleDb(db)" style="padding:8px 12px; cursor:pointer; border-radius:8px; display:flex; gap:6px; align-items:center;">
                        <span>{{expanded[db] ? '▼' : '▶'}}</span>
                        <span style="font-weight:500;">{{db}}</span>
                    </div>
                    <div v-if="expanded[db]" style="padding-left:24px;">
                        <div v-for="(t, j) in tables[db] || []" :key="j"
                             @click="selectTable(db, t.name)"
                             :style="{padding:'6px 10px', borderRadius:'6px', cursor:'pointer', fontSize:'13px', background: currentDb===db && currentTable===t.name ? 'rgba(0,102,255,0.12)' : 'transparent'}">
                            📄 {{t.name}}
                        </div>
                    </div>
                </div>
            </aside>
            <main class="card" style="flex:1; display:flex; flex-direction:column; overflow:hidden;">
                <div style="display:flex; gap:8px; border-bottom:1px solid #e2e8f0; padding-bottom:8px; margin-bottom:12px;">
                    <button class="tab-btn" :class="{active: tab==='props'}" @click="tab='props'">属性</button>
                    <button class="tab-btn" :class="{active: tab==='data'}" @click="tab='data'">数据</button>
                </div>
                <div v-if="tab==='props'" style="overflow-y:auto; flex:1;">
                    <div v-if="!currentTable" style="text-align:center; padding:40px; color:#94a3b8;">请从左侧选择表</div>
                    <div v-else>
                        <h3 style="margin-bottom:12px; color:#0066ff;">{{currentDb}}.{{currentTable}}</h3>
                        <ui-table :columns="columns" :data="tableProps"></ui-table>
                    </div>
                </div>
                <div v-if="tab==='data'" style="overflow-y:auto; flex:1;">
                    <div v-if="!currentTable" style="text-align:center; padding:40px; color:#94a3b8;">请从左侧选择表</div>
                    <div v-else>
                        <ui-table :columns="dataColumns" :data="tableData"></ui-table>
                    </div>
                </div>
            </main>
        </div>
    `,
    data() {
        return {
            databases: [], expanded: {}, tables: {},
            currentDb: null, currentTable: null, tab: 'props',
            columns: [
                { title: '列名', prop: 'columnName' },
                { title: '类型', prop: 'typeName' },
                { title: '可空', prop: 'nullable' },
                { title: '备注', prop: 'remarks' }
            ],
            tableProps: [],
            dataColumns: [],
            tableData: []
        };
    },
    methods: {
        async reload() {
            try {
                const r = await fetch(apiUrl('/dbclient/api/databases'));
                this.databases = await r.json();
            } catch (e) { Message.error('加载数据库失败: ' + e.message); }
        },
        async toggleDb(db) {
            this.expanded[db] = !this.expanded[db];
            if (this.expanded[db] && !this.tables[db]) {
                try {
                    const r = await fetch(apiUrl(`/dbclient/api/tables?db=${encodeURIComponent(db)}`));
                    this.tables[db] = await r.json();
                } catch (e) { Message.error('加载表失败: ' + e.message); }
            }
        },
        async selectTable(db, table) {
            this.currentDb = db;
            this.currentTable = table;
            try {
                const r = await fetch(apiUrl(`/dbclient/api/columns?db=${encodeURIComponent(db)}&table=${encodeURIComponent(table)}`));
                const cols = await r.json();
                this.tableProps = cols.map(c => ({
                    columnName: c.columnName, typeName: c.typeName,
                    nullable: c.nullable === 'YES' ? '是' : '否',
                    remarks: c.remarks || '-'
                }));
            } catch (e) { Message.error('加载列信息失败: ' + e.message); }
        }
    },
    mounted() { this.reload(); }
};