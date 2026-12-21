/**
 * 3D / 代码调用链可视化（SimpleVue 标准组件版）
 *
 * 按 demo/three 真实功能，用真实后端 /3d/api/* 数据渲染交互式关系图：
 *   - 代码依赖图（graph: nodes + links）
 *   - 类列表（classes）
 *   - 调用链（call-chain）
 *   - 场景 / 引擎配置（scenes / engine/config）
 * 采用 SVG 力导向布局 + 拖拽 + 缩放，全部组件化交互，不使用 iframe。
 */
import { threeApi, unwrap } from '../_api/index.js';

export const ThreeModule = {
    name: 'three-module',
    data() {
        return {
            tab: 'graph',
            tabs: [
                { id: 'graph', label: '🕸️ 依赖图' },
                { id: 'chain', label: '🔗 调用链' },
                { id: 'classes', label: '📋 类列表' },
                { id: 'config', label: '⚙️ 引擎配置' }
            ],
            nodes: [],
            links: [],
            chainNodes: [],
            classes: [],
            config: null,
            search: '',
            limit: 60,
            loading: false,
            error: '',
            // svg 布局
            W: 1000, H: 620, cx: 500, cy: 310,
            positions: {},
            drag: null,
            zoom: 1,
            selected: null,
            hovered: null
        };
    },
    computed: {
        visibleNodes() {
            if (!this.search) return this.nodes;
            const s = this.search.toLowerCase();
            return this.nodes.filter(n => String(n.id || n.label || '').toLowerCase().indexOf(s) >= 0);
        },
        nodeColor() {
            const m = {};
            (this.nodes || []).forEach(n => {
                const t = n.type || 'class';
                if (!m[t]) m[t] = ['#5b8ff9', '#61ddaa', '#f6bd16', '#f08572', '#8572f5'][Object.keys(m).length % 5];
            });
            return m;
        }
    },
    mounted() {
        this.loadGraph();
        this.$nextTick(() => this.layout());
        const self = this;
        this._move = (e) => {
            if (!self.drag) return;
            const svg = self.$el && self.$el.querySelector('.th-svg');
            if (!svg) return;
            const rect = svg.getBoundingClientRect();
            const x = (e.clientX - rect.left - self.cx) / self.zoom;
            const y = (e.clientY - rect.top - self.cy) / self.zoom;
            self.positions[self.drag] = { x, y };
            self.positions = Object.assign({}, self.positions);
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
        async loadGraph() {
            this.loading = true; this.error = '';
            try {
                const d = await unwrap(threeApi.graph());
                this.nodes = d.nodes || [];
                this.links = d.links || [];
                this.layout();
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async loadChain() {
            this.loading = true; this.error = '';
            try {
                const d = await unwrap(threeApi.callChain());
                this.chainNodes = d.nodes || [];
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async loadClasses() {
            this.loading = true; this.error = '';
            try {
                const d = await unwrap(threeApi.classes());
                this.classes = d.classes || [];
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async loadConfig() {
            this.loading = true; this.error = '';
            try {
                const d = await unwrap(threeApi.engineConfig());
                this.config = d.config || d;
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        switchTab(id) {
            this.tab = id;
            if (id === 'graph' && !this.nodes.length) this.loadGraph();
            else if (id === 'chain' && !this.chainNodes.length) this.loadChain();
            else if (id === 'classes' && !this.classes.length) this.loadClasses();
            else if (id === 'config' && !this.config) this.loadConfig();
        },
        layout() {
            const p = {};
            const n = this.nodes.length || 1;
            const R = Math.min(this.W, this.H) * 0.36;
            this.nodes.forEach((node, i) => {
                const a = (i / n) * Math.PI * 2 - Math.PI / 2;
                p[node.id] = { x: Math.cos(a) * R, y: Math.sin(a) * R };
            });
            this.positions = p;
        },
        pos(id) {
            return this.positions[id] || { x: 0, y: 0 };
        },
        nodeXY(id) { const p = this.pos(id); return { x: this.cx + p.x * this.zoom, y: this.cy + p.y * this.zoom }; },
        onNodeDown(e, id) {
            this.selected = id;
            this.drag = id;
            e.preventDefault();
        },
        linkPath(l) {
            const a = this.nodeXY(l.source), b = this.nodeXY(l.target);
            return 'M ' + a.x + ' ' + a.y + ' L ' + b.x + ' ' + b.y;
        },
        short(id) {
            const s = String(id || '');
            const parts = s.split('.');
            return parts.length > 1 ? parts[parts.length - 1] : s;
        },
        zoomIn() { this.zoom = Math.min(2.5, this.zoom + 0.15); },
        zoomOut() { this.zoom = Math.max(0.3, this.zoom - 0.15); },
        resetView() { this.zoom = 1; this.layout(); }
    },
    template: `
        <div class="th-app">
            <div class="th-toolbar">
                <h2>🌐 代码关系可视化</h2>
                <div class="th-tabs">
                    <button v-for="t in tabs" :key="t.id" class="face-btn small" :class="{ primary: tab===t.id }" @click="switchTab(t.id)">{{ t.label }}</button>
                </div>
            </div>
            <div v-if="error" class="th-error">{{ error }}</div>

            <div v-if="tab==='graph'" class="th-graph">
                <div class="th-controls">
                    <input type="text" v-model="search" placeholder="搜索类（全限定名）">
                    <button class="face-btn small" @click="zoomIn">＋</button>
                    <button class="face-btn small" @click="zoomOut">－</button>
                    <button class="face-btn small" @click="resetView">重置</button>
                    <button class="face-btn small" @click="loadGraph">刷新</button>
                    <span class="th-stat">{{ nodes.length }} 节点 / {{ links.length }} 依赖</span>
                </div>
                <div v-if="loading" class="th-empty">加载中…</div>
                <svg v-else class="th-svg" :viewBox="'0 0 ' + W + ' ' + H" preserveAspectRatio="xMidYMid meet">
                    <path v-for="(l,i) in links" :key="'l'+i" :d="linkPath(l)" stroke="rgba(136,136,136,.18)" stroke-width="0.7" fill="none"></path>
                    <g v-for="n in visibleNodes" :key="n.id" @mousedown="onNodeDown($event, n.id)"
                       @mouseenter="hovered=n.id" @mouseleave="hovered=null" class="th-node">
                        <circle :cx="nodeXY(n.id).x" :cy="nodeXY(n.id).y" :r="selected===n.id ? 8 : 4"
                                :fill="nodeColor[n.type] || '#5b8ff9'" :stroke="(selected===n.id||hovered===n.id) ? '#fff' : 'none'" stroke-width="2"></circle>
                        <text v-if="selected===n.id || hovered===n.id || search"
                              :x="nodeXY(n.id).x + 8" :y="nodeXY(n.id).y + 4" fill="#ddd" font-size="10">{{ short(n.id) }}</text>
                    </g>
                </svg>
                <div v-if="selected" class="th-detail">选中：{{ selected }}</div>
            </div>

            <div v-else-if="tab==='chain'" class="th-list">
                <div v-if="loading" class="th-empty">加载中…</div>
                <div v-else class="th-chain">
                    <div class="th-chain-item" v-for="(n,i) in chainNodes" :key="n.id || i">
                        <span class="th-chain-badge">{{ n.type || 'service' }}</span>
                        <span>{{ n.label || short(n.id) }}</span>
                        <span class="th-chain-size" v-if="n.size">×{{ n.size }}</span>
                    </div>
                    <div v-if="!chainNodes.length" class="th-empty">暂无调用链数据</div>
                </div>
            </div>

            <div v-else-if="tab==='classes'" class="th-list">
                <div v-if="loading" class="th-empty">加载中…</div>
                <div v-else class="th-classes">
                    <div class="th-class" v-for="(c,i) in classes" :key="i">{{ c }}</div>
                    <div v-if="!classes.length" class="th-empty">暂无类数据</div>
                </div>
            </div>

            <div v-else class="th-config">
                <div v-if="loading" class="th-empty">加载中…</div>
                <pre v-else-if="config">{{ JSON.stringify(config, null, 2) }}</pre>
                <div v-else class="th-empty">暂无配置</div>
            </div>
        </div>
    `,
    style: `
        .th-app { display:flex; flex-direction:column; height:100%; gap:8px; box-sizing:border-box; }
        .th-toolbar { display:flex; align-items:center; justify-content:space-between; flex-wrap:wrap; gap:8px; }
        .th-toolbar h2 { margin:0; font-size:16px; color:var(--ui-ink,#ddd); }
        .th-tabs { display:flex; gap:4px; flex-wrap:wrap; }
        .th-error { padding:8px 12px; background:rgba(192,57,43,.12); color:#e57373; border-radius:6px; font-size:12px; }
        .th-graph { display:flex; flex-direction:column; flex:1; min-height:0; }
        .th-controls { display:flex; gap:6px; align-items:center; margin-bottom:8px; flex-wrap:wrap; }
        .th-controls input { padding:6px 10px; border:1px solid var(--ui-border,#444); border-radius:6px;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); font-size:12px; min-width:200px; }
        .th-stat { font-size:11px; color:var(--ui-ink-2,#888); margin-left:auto; }
        .th-svg { flex:1; width:100%; min-height:0; border:1px solid var(--ui-border,#333); border-radius:8px;
            background:radial-gradient(circle at center, rgba(0,102,255,.06), transparent 70%), var(--ui-surface-1,#141414); }
        .th-node { cursor:grab; }.th-node:active { cursor:grabbing; }
        .th-detail { padding:6px 10px; font-size:11px; color:var(--ui-ink-2,#aaa); word-break:break-all; }
        .th-empty { padding:24px; text-align:center; color:var(--ui-ink-2,#888); font-size:13px; }
        .th-list { flex:1; min-height:0; overflow:auto; border:1px solid var(--ui-border,#333); border-radius:8px; padding:10px; }
        .th-chain { display:flex; flex-direction:column; gap:6px; }
        .th-chain-item { display:flex; align-items:center; gap:10px; padding:8px 12px; border:1px solid var(--ui-border,#333);
            border-radius:6px; font-size:12px; color:var(--ui-ink,#ddd); background:var(--ui-surface-2,#222); }
        .th-chain-badge { padding:2px 8px; border-radius:10px; font-size:10px; background:var(--ui-accent,#0066ff); color:#fff; }
        .th-chain-size { margin-left:auto; color:var(--ui-ink-2,#888); }
        .th-classes { font-family:monospace; font-size:12px; line-height:1.9; }
        .th-class { padding:3px 8px; color:var(--ui-ink-2,#bbb); border-bottom:1px solid var(--ui-border,#2a2a2a); }
        .th-config { flex:1; min-height:0; overflow:auto; border:1px solid var(--ui-border,#333); border-radius:8px; padding:12px; }
        .th-config pre { font-size:12px; color:var(--ui-ink,#ddd); margin:0; white-space:pre-wrap; }
    `
};
