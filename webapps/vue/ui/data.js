// Table / Pagination / Tree / List / Tabs / Collapse / Timeline / Card / Descriptions / Statistic / Avatar
export const UiTable = {
    props: { columns: { type: Array, default: () => [] }, data: { type: Array, default: () => [] }, stripe: Boolean, border: Boolean, emptyText: { type: String, default: '暂无数据' } },
    template: `<div class="sv-table-wrap" :class="{'sv-table-stripe':stripe,'sv-table-border':border}"><table class="sv-table"><thead><tr><th v-for="(c, i) in columns" :key="i" :style="{width:c.width||'auto'}">{{c.title || c.label}}</th></tr></thead><tbody><tr v-for="(row, ri) in data" :key="ri"><td v-for="(c, ci) in columns" :key="ci"><span v-if="c.slot">{{row[c.prop]}}</span><span v-else>{{row[c.prop] != null ? row[c.prop] : ''}}</span></td></tr><tr v-if="!data.length"><td :colspan="columns.length" class="sv-table-empty">{{emptyText}}</td></tr></tbody></table></div>`,
    style: `.sv-table-wrap { overflow-x:auto; border-radius:8px; }
.sv-table { width:100%; border-collapse:collapse; font-size:13px; }
.sv-table th { background:#f8fafc; color:#0066ff; padding:10px 12px; text-align:left; font-weight:600; }
.sv-table td { padding:8px 12px; border-bottom:1px solid #f1f5f9; }
.sv-table-stripe tbody tr:nth-child(even) td { background:#fafbfc; }
.sv-table-border th, .sv-table-border td { border:1px solid #e2e8f0; }
.sv-table-empty { text-align:center; color:#94a3b8; padding:40px 20px; }`
};

export const UiPagination = {
    props: { total: { type: Number, default: 0 }, pageSize: { type: Number, default: 10 }, currentPage: { type: Number, default: 1 }, pagerCount: { type: Number, default: 7 } },
    template: `<div class="sv-pager"><button @click="goto(currentPage-1)" :disabled="currentPage===1">上一页</button><span v-for="p in pages" :key="p" class="sv-pager-num" :class="{active: p===currentPage, dots: p==='...'}" @click="p!=='...'&&goto(p)">{{p}}</span><button @click="goto(currentPage+1)" :disabled="currentPage===totalPages">下一页</button><span class="sv-pager-total">共 {{total}} 条</span></div>`,
    computed: {
        totalPages() { return Math.max(1, Math.ceil(this.total / this.pageSize)); },
        pages() {
            const t = this.totalPages, c = this.currentPage, half = Math.floor((this.pagerCount - 2) / 2);
            const list = [];
            if (t <= this.pagerCount) { for (let i = 1; i <= t; i++) list.push(i); return list; }
            list.push(1);
            let start = Math.max(2, c - half), end = Math.min(t - 1, c + half);
            if (start > 2) list.push('...');
            for (let i = start; i <= end; i++) list.push(i);
            if (end < t - 1) list.push('...');
            list.push(t);
            return list;
        }
    },
    methods: { goto(p) { if (p < 1 || p > this.totalPages || p === this.currentPage) return; this.$emit('current-change', p); this.$emit('update:currentPage', p); } },
    style: `.sv-pager { display:flex; align-items:center; gap:4px; padding:8px 0; font-size:13px; }
.sv-pager button { padding:4px 10px; border:1px solid #e2e8f0; background:#fff; border-radius:4px; cursor:pointer; }
.sv-pager button:hover:not(:disabled) { border-color:#0066ff; color:#0066ff; }
.sv-pager button:disabled { opacity:0.5; cursor:not-allowed; }
.sv-pager-num { min-width:28px; height:28px; line-height:28px; text-align:center; border-radius:4px; cursor:pointer; }
.sv-pager-num:hover:not(.dots) { background:rgba(0,102,255,0.1); color:#0066ff; }
.sv-pager-num.active { background:#0066ff; color:#fff; }
.sv-pager-num.dots { cursor:default; }
.sv-pager-total { margin-left:12px; color:#64748b; }`
};

export const UiTree = {
    props: { data: { type: Array, default: () => [] }, defaultExpandAll: Boolean, checkable: Boolean, selectedKeys: { type: Array, default: () => [] } },
    data() { return { expanded: {} }; },
    template: `<div class="sv-tree"><template v-for="(node, i) in data" :key="i"><div class="sv-tree-node" :class="{'sv-tree-active': selectedKeys.indexOf(node.id)>-1}" @click="onClick(node)"><span class="sv-tree-arrow" @click.stop="toggle(node)" v-if="node.children && node.children.length">{{expanded[node.id]?'▼':'▶'}}</span><span v-else class="sv-tree-arrow"></span><span v-if="checkable" class="sv-tree-check">☐</span><span class="sv-tree-label">{{node.label || node.name}}</span></div><div v-if="node.children && node.children.length && expanded[node.id]" class="sv-tree-children"><ui-tree :data="node.children" :checkable="checkable" :selected-keys="selectedKeys" @select="$emit('select', $event)"/></div></template></div>`,
    mounted() { if (this.defaultExpandAll) { const mark = (arr) => arr.forEach(n => { this.expanded[n.id] = true; if (n.children) mark(n.children); }); mark(this.data); } },
    methods: {
        toggle(n) { this.expanded[n.id] = !this.expanded[n.id]; },
        onClick(n) { this.$emit('select', n); }
    },
    style: `.sv-tree-node { padding:4px 8px; cursor:pointer; border-radius:4px; display:flex; align-items:center; gap:4px; font-size:13px; }
.sv-tree-node:hover { background:rgba(0,102,255,0.06); }
.sv-tree-active { background:rgba(0,102,255,0.12); color:#0066ff; }
.sv-tree-arrow { width:14px; text-align:center; font-size:10px; color:#94a3b8; }
.sv-tree-children { padding-left:16px; }`
};

export const UiList = {
    props: { data: { type: Array, default: () => [] }, bordered: Boolean },
    template: `<div class="sv-list" :class="{bordered}"><div v-for="(item, i) in data" :key="i" class="sv-list-item"><slot :item="item" :index="i">{{item}}</slot></div><div v-if="!data.length" class="sv-list-empty">暂无数据</div></div>`,
    style: `.sv-list { background:#fff; border-radius:8px; }
.sv-list.bordered { border:1px solid #e2e8f0; }
.sv-list-item { padding:10px 14px; border-bottom:1px solid #f1f5f9; }
.sv-list-item:last-child { border-bottom:none; }
.sv-list-empty { padding:30px; text-align:center; color:#94a3b8; }`
};

export const UiTabs = {
    props: { modelValue: [String, Number], tabs: { type: Array, default: () => [] } },
    template: `<div class="sv-tabs"><div class="sv-tabs-bar"><div v-for="(t, i) in tabs" :key="i" class="sv-tabs-tab" :class="{active: t.name===modelValue}" @click="$emit('update:modelValue', t.name); $emit('tab-click', t)">{{t.label || t.title}}</div></div><div class="sv-tabs-body"><slot :active="modelValue"></slot></div></div>`,
    style: `.sv-tabs-bar { display:flex; gap:4px; border-bottom:1px solid #e2e8f0; }
.sv-tabs-tab { padding:10px 18px; cursor:pointer; font-size:14px; color:#64748b; border-bottom:2px solid transparent; margin-bottom:-1px; }
.sv-tabs-tab:hover { color:#0066ff; }
.sv-tabs-tab.active { color:#0066ff; border-bottom-color:#0066ff; font-weight:600; }
.sv-tabs-body { padding:12px 0; }`
};

export const UiCollapse = {
    props: { modelValue: { type: Array, default: () => [] }, items: { type: Array, default: () => [] } },
    methods: { toggle(name) { const arr = this.modelValue.includes(name) ? this.modelValue.filter(x => x !== name) : [...this.modelValue, name]; this.$emit('update:modelValue', arr); } },
    template: `<div class="sv-collapse"><div v-for="(it, i) in items" :key="i" class="sv-collapse-item"><div class="sv-collapse-head" @click="toggle(it.name)">{{it.title}} <span class="sv-collapse-arrow">{{modelValue.includes(it.name)?'▼':'▶'}}</span></div><div v-if="modelValue.includes(it.name)" class="sv-collapse-body">{{it.content}}<slot :name="it.name"></slot></div></div></div>`,
    style: `.sv-collapse { border:1px solid #e2e8f0; border-radius:8px; overflow:hidden; }
.sv-collapse-item { border-bottom:1px solid #e2e8f0; }
.sv-collapse-item:last-child { border-bottom:none; }
.sv-collapse-head { padding:10px 14px; cursor:pointer; display:flex; justify-content:space-between; background:#f8fafc; font-weight:500; }
.sv-collapse-head:hover { background:#f1f5f9; }
.sv-collapse-body { padding:12px 14px; font-size:13px; color:#64748b; }`
};

export const UiTimeline = {
    props: { items: { type: Array, default: () => [] } },
    template: `<ul class="sv-timeline"><li v-for="(it, i) in items" :key="i" class="sv-timeline-item"><span class="sv-timeline-dot" :style="{background: it.color||'#0066ff'}"></span><div class="sv-timeline-content"><div class="sv-timeline-time" v-if="it.time">{{it.time}}</div><div class="sv-timeline-title">{{it.title || it.content}}</div><div class="sv-timeline-desc" v-if="it.desc">{{it.desc}}</div></div></li></ul>`,
    style: `.sv-timeline { list-style:none; padding:0; position:relative; }
.sv-timeline-item { padding-left:24px; padding-bottom:16px; position:relative; }
.sv-timeline-item::before { content:''; position:absolute; left:6px; top:16px; bottom:0; width:1px; background:#e2e8f0; }
.sv-timeline-item:last-child::before { display:none; }
.sv-timeline-dot { position:absolute; left:0; top:4px; width:12px; height:12px; border-radius:50%; }
.sv-timeline-time { font-size:12px; color:#94a3b8; }
.sv-timeline-title { font-weight:500; font-size:13px; }
.sv-timeline-desc { font-size:12px; color:#64748b; }`
};

export const UiCard = {
    props: { title: String, shadow: { type: String, default: 'always' } },
    template: `<div class="sv-card" :class="'sv-card-'+shadow"><div class="sv-card-head" v-if="title || $slots.header"><slot name="header">{{title}}</slot></div><div class="sv-card-body"><slot></slot></div></div>`,
    style: `.sv-card { background:#fff; border-radius:10px; border:1px solid #e2e8f0; }
.sv-card-always { box-shadow:0 2px 12px rgba(0,0,0,0.06); }
.sv-card-head { padding:12px 16px; border-bottom:1px solid #f1f5f9; font-weight:600; color:#1e293b; }
.sv-card-body { padding:16px; }`
};

export const UiDescriptions = {
    props: { items: { type: Array, default: () => [] }, column: { type: Number, default: 2 }, border: Boolean },
    template: `<table class="sv-desc" :class="{bordered: border}"><tbody><tr v-for="(row, i) in rows" :key="i"><template v-for="(it, j) in row" :key="j"><td class="sv-desc-label">{{it.label}}</td><td class="sv-desc-val">{{it.value}}</td></template></tr></tbody></table>`,
    computed: { rows() { const r = []; for (let i = 0; i < this.items.length; i += this.column) r.push(this.items.slice(i, i + this.column)); return r; } },
    style: `.sv-desc { width:100%; font-size:13px; }
.sv-desc-label { padding:8px 14px; color:#64748b; background:#f8fafc; font-weight:500; }
.sv-desc-val { padding:8px 14px; }
.sv-desc.bordered td { border:1px solid #e2e8f0; }`
};

export const UiStatistic = {
    props: { title: String, value: [Number, String], prefix: String, suffix: String, precision: Number },
    template: `<div class="sv-stat"><div class="sv-stat-title">{{title}}</div><div class="sv-stat-value"><span class="sv-stat-prefix">{{prefix}}</span>{{formatValue}}<span class="sv-stat-suffix">{{suffix}}</span></div></div>`,
    computed: {
        formatValue() {
            if (typeof this.value === 'number' && this.precision != null) return this.value.toFixed(this.precision);
            return this.value;
        }
    },
    style: `.sv-stat { text-align:center; padding:12px; }
.sv-stat-title { font-size:12px; color:#64748b; margin-bottom:6px; }
.sv-stat-value { font-size:24px; font-weight:700; color:#0066ff; }
.sv-stat-prefix, .sv-stat-suffix { font-size:14px; color:#94a3b8; margin:0 4px; }`
};

export const UiAvatar = {
    props: { src: String, size: { type: Number, default: 40 }, shape: { type: String, default: 'circle' } },
    template: `<div class="sv-avatar" :style="{width:size+'px', height:size+'px', borderRadius: shape==='circle'?'50%':shape==='square'?'6px':shape}"><img v-if="src" :src="src" style="width:100%;height:100%;object-fit:cover"/><slot v-else></slot></div>`,
    style: `.sv-avatar { display:inline-flex; align-items:center; justify-content:center; background:#e2e8f0; color:#64748b; overflow:hidden; font-size:14px; }`
};