/**
 * 统一数据表格：分页 + 搜索 + 操作列 + 加载态 + 空状态
 *
 * 列配置：
 *   { title, prop, width, align, format: (v, row) => string, slot: 'actions' }
 *
 * 具名 slot：
 *   #actions  —— 操作列（row/index）
 *   #toolbar  —— 表格工具栏右侧额外按钮
 *   #empty-actions —— 空状态下的操作按钮
 *
 * 用法：
 *   <data-table :columns="cols" :data="rows" :loading="loading"
 *               :pagination="{ page: 1, pageSize: 20, total: 100 }"
 *               searchable
 *               @page-change="onPage"
 *               @search="onSearch">
 *       <template #actions="{ row }">
 *           <button @click="edit(row)">编辑</button>
 *       </template>
 *   </data-table>
 */
export const DataTable = {
    name: 'data-table',
    props: {
        columns: { type: Array, default: () => [] },
        data: { type: Array, default: () => [] },
        loading: { type: Boolean, default: false },
        emptyText: { type: String, default: '暂无数据' },
        emptyIcon: { type: String, default: '📭' },
        pagination: { type: Object, default: null },
        searchable: { type: Boolean, default: false },
        searchPlaceholder: { type: String, default: '搜索...' },
        searchDebounce: { type: Number, default: 300 },
        rowKey: { type: String, default: 'id' },
        stripe: { type: Boolean, default: true },
        border: { type: Boolean, default: false },
        size: { type: String, default: 'normal' },
        localFilter: { type: Boolean, default: false }
    },
    data() {
        return {
            keyword: '',
            _timer: null,
            currentPage: this.pagination ? (this.pagination.page || 1) : 1
        };
    },
    computed: {
        totalPages() {
            if (!this.pagination) return 1;
            const ps = this.pagination.pageSize || 20;
            return Math.max(1, Math.ceil((this.pagination.total || 0) / ps));
        },
        pageList() {
            const total = this.totalPages;
            const cur = this.currentPage;
            const list = [];
            if (total <= 7) {
                for (let i = 1; i <= total; i++) list.push(i);
                return list;
            }
            list.push(1);
            const half = 2;
            const s = Math.max(2, cur - half);
            const e = Math.min(total - 1, cur + half);
            if (s > 2) list.push('...');
            for (let i = s; i <= e; i++) list.push(i);
            if (e < total - 1) list.push('...');
            list.push(total);
            return list;
        },
        filteredData() {
            if (!this.localFilter || !this.keyword) return this.data;
            const kw = this.keyword.toLowerCase();
            return this.data.filter(row => {
                return this.columns.some(col => {
                    const v = row[col.prop];
                    return v != null && String(v).toLowerCase().includes(kw);
                });
            });
        }
    },
    watch: {
        'pagination.page'(v) {
            this.currentPage = v || 1;
        },
        keyword(v) {
            if (this.localFilter) return;
            if (this._timer) clearTimeout(this._timer);
            this._timer = setTimeout(() => {
                this.$emit('search', v);
            }, this.searchDebounce);
        }
    },
    methods: {
        getCellValue(row, col) {
            const v = row[col.prop];
            if (typeof col.format === 'function') {
                return col.format(v, row);
            }
            return v == null ? '' : v;
        },
        onRowClick(row, idx) {
            this.$emit('row-click', row, idx);
        },
        onSearchInput(e) {
            this.keyword = e.target.value;
        },
        onClearSearch() {
            this.keyword = '';
        },
        gotoPage(p) {
            if (p === '...' || p === this.currentPage) return;
            if (p < 1 || p > this.totalPages) return;
            this.currentPage = p;
            this.$emit('page-change', p);
        }
    },
    template: `
        <div class="face-dt" :class="'face-dt-' + size">
            <div class="face-dt-toolbar" v-if="searchable">
                <div class="face-dt-search">
                    <input type="text"
                           class="face-dt-search-input"
                           :placeholder="searchPlaceholder"
                           :value="keyword"
                           @input="onSearchInput" />
                    <span class="face-dt-search-clear" v-if="keyword" @click="onClearSearch">×</span>
                </div>
                <div class="face-dt-toolbar-extra">
                    <slot name="toolbar"></slot>
                </div>
            </div>

            <div class="face-dt-body">
                <div v-if="loading" class="face-dt-loading">
                    <div class="face-dt-spinner"></div>
                    <span>加载中...</span>
                </div>

                <table class="face-dt-table" :class="{ stripe: stripe, bordered: border }" v-else-if="filteredData.length">
                    <thead>
                        <tr>
                            <th v-for="(col, i) in columns"
                                :key="i"
                                :style="{ width: col.width || 'auto', textAlign: col.align || 'left' }">
                                {{ col.title || col.label || col.prop }}
                            </th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-for="(row, ri) in filteredData"
                            :key="row[rowKey] != null ? row[rowKey] : ri"
                            @click="onRowClick(row, ri)">
                            <td v-for="(col, ci) in columns"
                                :key="ci"
                                :style="{ textAlign: col.align || 'left' }">
                                <template v-if="col.slot === 'actions'">
                                    <slot name="actions" :row="row" :index="ri"></slot>
                                </template>
                                <template v-else>{{ getCellValue(row, col) }}</template>
                            </td>
                        </tr>
                    </tbody>
                </table>

                <div v-else class="face-dt-empty">
                    <div class="face-dt-empty-icon">{{ emptyIcon }}</div>
                    <div class="face-dt-empty-title">{{ emptyText }}</div>
                    <div class="face-dt-empty-actions">
                        <slot name="empty-actions"></slot>
                    </div>
                </div>
            </div>

            <div class="face-dt-footer" v-if="pagination && totalPages > 1">
                <div class="face-dt-total">
                    共 {{ pagination.total || 0 }} 条
                </div>
                <div class="face-dt-pager">
                    <button class="face-pager-btn" :disabled="currentPage <= 1" @click="gotoPage(currentPage - 1)">上一页</button>
                    <button v-for="(p, i) in pageList"
                            :key="i"
                            class="face-pager-btn"
                            :class="{ active: p === currentPage, dots: p === '...' }"
                            @click="gotoPage(p)">
                        {{ p }}
                    </button>
                    <button class="face-pager-btn" :disabled="currentPage >= totalPages" @click="gotoPage(currentPage + 1)">下一页</button>
                </div>
            </div>
        </div>
    `,
    style: `
        .face-dt {
            display: flex;
            flex-direction: column;
            flex: 1;
            min-height: 0;
            background: #fff;
            border-radius: 12px;
            overflow: hidden;
        }
        .face-dt-toolbar {
            padding: 10px 12px;
            display: flex;
            justify-content: space-between;
            gap: 12px;
            flex-wrap: wrap;
            border-bottom: 1px solid #f1f5f9;
        }
        .face-dt-search {
            position: relative;
            flex: 1;
            max-width: 320px;
            min-width: 160px;
        }
        .face-dt-search-input {
            width: 100%;
            padding: 6px 28px 6px 12px;
            border: 1px solid rgba(0, 102, 255, 0.2);
            border-radius: 20px;
            font-size: 13px;
            outline: none;
            box-sizing: border-box;
            background: #f8fafc;
            font-family: inherit;
            transition: 0.15s;
        }
        .face-dt-search-input:focus {
            border-color: #0066ff;
            background: #fff;
            box-shadow: 0 0 0 3px rgba(0, 102, 255, 0.1);
        }
        .face-dt-search-clear {
            position: absolute;
            right: 10px;
            top: 50%;
            transform: translateY(-50%);
            cursor: pointer;
            color: #94a3b8;
            font-size: 14px;
        }
        .face-dt-toolbar-extra {
            display: flex;
            gap: 8px;
            align-items: center;
            flex-wrap: wrap;
        }
        .face-dt-body {
            flex: 1;
            min-height: 0;
            overflow: auto;
            position: relative;
        }
        .face-dt-loading {
            display: flex;
            flex-direction: column;
            align-items: center;
            justify-content: center;
            padding: 60px 20px;
            color: #64748b;
            font-size: 13px;
            gap: 12px;
        }
        .face-dt-spinner {
            width: 32px; height: 32px;
            border: 3px solid rgba(0, 102, 255, 0.2);
            border-top-color: #0066ff;
            border-radius: 50%;
            animation: face-dt-spin 1s linear infinite;
        }
        @keyframes face-dt-spin { to { transform: rotate(360deg); } }
        .face-dt-table {
            width: 100%;
            border-collapse: collapse;
            font-size: 13px;
        }
        .face-dt-table th {
            background: #f8fafc;
            color: #0066ff;
            padding: 10px 12px;
            font-weight: 600;
            text-align: left;
            position: sticky;
            top: 0;
            z-index: 1;
            white-space: nowrap;
        }
        .face-dt-table td {
            padding: 9px 12px;
            border-bottom: 1px solid #f1f5f9;
            color: #1e293b;
            vertical-align: middle;
        }
        .face-dt-table.stripe tbody tr:nth-child(even) td {
            background: #fafbfc;
        }
        .face-dt-table tbody tr:hover td {
            background: rgba(0, 102, 255, 0.04);
        }
        .face-dt-table.bordered th,
        .face-dt-table.bordered td {
            border: 1px solid #e2e8f0;
        }
        .face-dt-small .face-dt-table th { padding: 6px 10px; font-size: 12px; }
        .face-dt-small .face-dt-table td { padding: 5px 10px; font-size: 12px; }
        .face-dt-empty {
            display: flex;
            flex-direction: column;
            align-items: center;
            justify-content: center;
            padding: 50px 20px;
            gap: 10px;
        }
        .face-dt-empty-icon { font-size: 48px; opacity: 0.8; }
        .face-dt-empty-title { font-size: 14px; color: #64748b; }
        .face-dt-empty-actions { margin-top: 4px; display: flex; gap: 8px; }
        .face-dt-footer {
            display: flex;
            justify-content: space-between;
            align-items: center;
            padding: 10px 12px;
            border-top: 1px solid #f1f5f9;
            gap: 12px;
            flex-wrap: wrap;
        }
        .face-dt-total {
            font-size: 12px;
            color: #64748b;
            font-family: monospace;
        }
        .face-dt-pager {
            display: flex;
            gap: 4px;
            flex-wrap: wrap;
        }
        .face-pager-btn {
            min-width: 30px;
            padding: 4px 10px;
            border: 1px solid #e2e8f0;
            background: #fff;
            border-radius: 6px;
            cursor: pointer;
            font-size: 12.5px;
            color: #475569;
            transition: 0.15s;
            font-family: inherit;
        }
        .face-pager-btn:hover:not(:disabled):not(.dots) {
            border-color: #0066ff;
            color: #0066ff;
        }
        .face-pager-btn.active {
            background: #0066ff;
            color: #fff;
            border-color: #0066ff;
        }
        .face-pager-btn:disabled {
            opacity: 0.5;
            cursor: not-allowed;
        }
        .face-pager-btn.dots {
            cursor: default;
            border: none;
            background: transparent;
        }
    `
};