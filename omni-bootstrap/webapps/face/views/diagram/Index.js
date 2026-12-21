/**
 * 架构图编辑器（SimpleVue 标准组件版）
 *
 * 按 demo/diagram 真实功能：节点 / 连线 / 拖拽 / 选中 / 删除 / 序列化导入导出，
 * 用 SVG + SimpleVue 组件化实现，不使用 iframe。
 */
export const DiagramModule = {
    name: 'diagram-module',
    data() {
        return {
            nodes: [
                { id: 'n1', label: '客户端', x: 80, y: 120, type: 'actor' },
                { id: 'n2', label: '网关', x: 300, y: 120, type: 'service' },
                { id: 'n3', label: '业务服务', x: 520, y: 80, type: 'service' },
                { id: 'n4', label: '数据库', x: 520, y: 200, type: 'store' }
            ],
            edges: [
                { id: 'e1', from: 'n1', to: 'n2', label: 'HTTP' },
                { id: 'e2', from: 'n2', to: 'n3', label: '' },
                { id: 'e3', from: 'n2', to: 'n4', label: '' }
            ],
            selectedId: null,
            newLabel: '',
            newNodeType: 'service',
            linkFrom: '',
            linkTo: '',
            drag: null,
            jsonText: '',
            showJson: false,
            toast: '',
            svgW: 900,
            svgH: 420
        };
    },
    computed: {
        selected() { return this.nodes.find(n => n.id === this.selectedId); },
        nodeMap() {
            const m = {}; this.nodes.forEach(n => m[n.id] = n); return m;
        }
    },
    mounted() {
        const self = this;
        this._move = (e) => {
            if (!self.drag) return;
            const svg = self.$el && self.$el.querySelector('.dg-svg');
            if (!svg) return;
            const rect = svg.getBoundingClientRect();
            const x = Math.max(0, Math.min(self.svgW - 100, e.clientX - rect.left - self.drag.dx));
            const y = Math.max(0, Math.min(self.svgH - 40, e.clientY - rect.top - self.drag.dy));
            self.drag.node.x = Math.round(x);
            self.drag.node.y = Math.round(y);
        };
        this._up = () => { self.drag = null; };
        window.addEventListener('mousemove', this._move);
        window.addEventListener('mouseup', this._up);
    },
    beforeDestroy() {
        window.removeEventListener('mousemove', this._move);
        window.removeEventListener('mouseup', this._up);
    },
    methods: {
        onNodeDown(e, node) {
            this.selectedId = node.id;
            const svg = this.$el && this.$el.querySelector('.dg-svg');
            if (!svg) return;
            const rect = svg.getBoundingClientRect();
            this.drag = { node, dx: e.clientX - rect.left - node.x, dy: e.clientY - rect.top - node.y };
            e.preventDefault();
        },
        addNode() {
            if (!this.newLabel.trim()) return;
            const id = 'n' + (Date.now().toString(36));
            this.nodes.push({ id, label: this.newLabel.trim(), x: 200 + Math.floor(Math.random() * 300), y: 100 + Math.floor(Math.random() * 200), type: this.newNodeType });
            this.newLabel = '';
            this.selectedId = id;
            this.flash('已添加节点');
        },
        deleteSelected() {
            if (!this.selectedId) return;
            const id = this.selectedId;
            this.nodes = this.nodes.filter(n => n.id !== id);
            this.edges = this.edges.filter(e => e.from !== id && e.to !== id);
            this.selectedId = null;
            this.flash('已删除节点');
        },
        addEdge() {
            if (!this.linkFrom || !this.linkTo) { this.flash('请选择起点和终点'); return; }
            this.edges.push({ id: 'e' + Date.now(), from: this.linkFrom, to: this.linkTo, label: '' });
            this.linkFrom = ''; this.linkTo = '';
            this.flash('已添加连线');
        },
        exportJson() {
            this.jsonText = JSON.stringify({ nodes: this.nodes, edges: this.edges }, null, 2);
            this.showJson = true;
        },
        importJson() {
            try {
                const d = JSON.parse(this.jsonText);
                if (d && Array.isArray(d.nodes) && Array.isArray(d.edges)) {
                    this.nodes = d.nodes; this.edges = d.edges; this.selectedId = null;
                    this.flash('已导入 ' + this.nodes.length + ' 节点 / ' + this.edges.length + ' 连线');
                } else throw new Error('格式不正确');
            } catch (e) { this.flash('导入失败：' + (e.message || e)); }
        },
        clearAll() {
            this.nodes = []; this.edges = []; this.selectedId = null; this.flash('画布已清空');
        },
        flash(msg) { this.toast = msg; const self = this; setTimeout(() => { self.toast = ''; }, 2000); },
        nodeColor(type) {
            if (type === 'actor') return '#5b8ff9';
            if (type === 'store') return '#61ddaa';
            return '#8572f5';
        },
        edgePath(e) {
            const a = this.nodeMap[e.from], b = this.nodeMap[e.to];
            if (!a || !b) return '';
            const x1 = a.x + 45, y1 = a.y + 18, x2 = b.x + 45, y2 = b.y + 18;
            return 'M ' + x1 + ' ' + y1 + ' L ' + x2 + ' ' + y2;
        },
        edgeMid(e) {
            const a = this.nodeMap[e.from], b = this.nodeMap[e.to];
            if (!a || !b) return { x: 0, y: 0 };
            return { x: (a.x + b.x) / 2 + 45, y: (a.y + b.y) / 2 + 18 };
        }
    },
    template: `
        <div class="dg-app">
            <div class="dg-toolbar">
                <h2>🕸️ 架构图编辑器</h2>
                <div class="dg-actions">
                    <button class="face-btn small" @click="exportJson">导出 JSON</button>
                    <button class="face-btn small" @click="showJson=!showJson">{{ showJson ? '收起' : '导入 JSON' }}</button>
                    <button class="face-btn small" @click="clearAll">清空</button>
                </div>
            </div>
            <div v-if="toast" class="dg-toast">{{ toast }}</div>
            <div class="dg-body">
                <aside class="dg-panel">
                    <div class="dg-panel-title">添加节点</div>
                    <input type="text" v-model="newLabel" placeholder="节点名称" @keydown.enter="addNode">
                    <select v-model="newNodeType">
                        <option value="actor">参与者</option>
                        <option value="service">服务</option>
                        <option value="store">存储</option>
                    </select>
                    <button class="face-btn small" @click="addNode">＋ 添加节点</button>
                    <div class="dg-panel-title" style="margin-top:14px">添加连线</div>
                    <select v-model="linkFrom"><option value="">起点</option><option v-for="n in nodes" :key="n.id" :value="n.id">{{ n.label }}</option></select>
                    <select v-model="linkTo"><option value="">终点</option><option v-for="n in nodes" :key="n.id" :value="n.id">{{ n.label }}</option></select>
                    <button class="face-btn small" @click="addEdge">＋ 添加连线</button>
                    <div class="dg-panel-title" style="margin-top:14px">选中节点</div>
                    <div v-if="selected" class="dg-sel-info">
                        <div>名称：{{ selected.label }}</div>
                        <div>类型：{{ selected.type }}</div>
                        <button class="face-btn small" @click="deleteSelected">删除</button>
                    </div>
                    <div v-else class="dg-empty">点击画布节点以选中</div>
                </aside>
                <section class="dg-canvas">
                    <svg class="dg-svg" :viewBox="'0 0 ' + svgW + ' ' + svgH" preserveAspectRatio="xMidYMid meet">
                        <defs><marker id="dg-arrow" markerWidth="10" markerHeight="10" refX="9" refY="3" orient="auto">
                            <path d="M0,0 L0,6 L9,3 z" fill="#888"></path></marker></defs>
                        <path v-for="e in edges" :key="e.id" :d="edgePath(e)" stroke="#888" stroke-width="2" fill="none" marker-end="url(#dg-arrow)"></path>
                        <text v-for="e in edges" :key="'t'+e.id" :x="edgeMid(e).x" :y="edgeMid(e).y" fill="#aaa" font-size="11" text-anchor="middle">{{ e.label }}</text>
                        <g v-for="n in nodes" :key="n.id" @mousedown="onNodeDown($event, n)" class="dg-node">
                            <rect :x="n.x" :y="n.y" width="90" height="36" rx="6"
                                  :fill="nodeColor(n.type)" :stroke="selectedId===n.id ? '#fff' : 'transparent'" stroke-width="2"></rect>
                            <text :x="n.x+45" :y="n.y+22" fill="#fff" font-size="12" text-anchor="middle">{{ n.label }}</text>
                        </g>
                    </svg>
                    <div class="dg-hint">拖动节点调整位置 · {{ nodes.length }} 节点 / {{ edges.length }} 连线</div>
                </section>
            </div>
            <div v-if="showJson" class="dg-json">
                <div class="dg-panel-title">JSON 定义</div>
                <textarea v-model="jsonText" rows="7"></textarea>
                <button class="face-btn small" @click="importJson">导入</button>
            </div>
        </div>
    `,
    style: `
        .dg-app { display:flex; flex-direction:column; height:100%; gap:8px; box-sizing:border-box; }
        .dg-toolbar { display:flex; align-items:center; justify-content:space-between; }
        .dg-toolbar h2 { margin:0; font-size:16px; color:var(--ui-ink,#ddd); }
        .dg-actions { display:flex; gap:6px; }
        .dg-toast { padding:6px 12px; background:rgba(0,102,255,.12); color:#6ab; border-radius:6px; font-size:12px; }
        .dg-body { display:flex; gap:8px; flex:1; min-height:0; }
        .dg-panel { width:200px; flex-shrink:0; border:1px solid var(--ui-border,#333); border-radius:8px;
            padding:10px; display:flex; flex-direction:column; gap:6px; overflow:auto; background:var(--ui-surface-1,#1a1a1a); }
        .dg-panel-title { font-size:12px; font-weight:600; color:var(--ui-ink-2,#aaa); }
        .dg-panel input, .dg-panel select { padding:6px 8px; border:1px solid var(--ui-border,#444); border-radius:5px;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); font-size:12px; }
        .dg-sel-info { font-size:12px; color:var(--ui-ink,#ccc); line-height:1.8; }
        .dg-empty, .dg-hint { font-size:11px; color:var(--ui-ink-2,#777); }
        .dg-canvas { flex:1; min-width:0; border:1px solid var(--ui-border,#333); border-radius:8px; overflow:hidden;
            background:var(--ui-surface-1,#1a1a1a); display:flex; flex-direction:column; }
        .dg-svg { flex:1; width:100%; min-height:0; }
        .dg-node { cursor:grab; }
        .dg-node:active { cursor:grabbing; }
        .dg-hint { padding:6px 10px; border-top:1px solid var(--ui-border,#333); }
        .dg-json { border:1px solid var(--ui-border,#333); border-radius:8px; padding:10px; background:var(--ui-surface-1,#1a1a1a); }
        .dg-json textarea { width:100%; padding:8px; margin-bottom:6px; border:1px solid var(--ui-border,#444); border-radius:6px;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); font-family:monospace; font-size:12px; }
    `
};
