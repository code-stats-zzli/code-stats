/**
 * 仓库架构分析（SimpleVue 组件版）
 *
 * 从 codestats 原版 webapps/demo/repoarch 移植核心功能：
 *  - 加载/编辑扫描配置 (/repoarch/api/config)
 *  - 执行分析 (/repoarch/api/analyze)，展示统计 + 核心组件排名 + 依赖关系
 *  - 导出报告 (/repoarch/api/export)
 */
import { get, apiUrl } from '../../../vue/shared/http.js';

const API = '/repoarch/api';

export const RepoArchModule = {
    name: 'repoarch-module',

    data() {
        return {
            config: null,
            rootDir: '', maxDepth: 12, maxFiles: 4000, groupDepth: 1,
            excludeDirs: '', includeExts: '',
            data: null,
            analyzing: false,
            error: '',
            activePane: 'rank',
            selected: null,
            zoom: 1
        };
    },

    computed: {
        components() { return (this.data && this.data.components) || []; },
        edges() { return (this.data && this.data.edges) || []; },
        topComponents() { return this.components.slice(0, 30); }
    },

    mounted() { this.loadConfig(); },

    methods: {
        async loadConfig() {
            try {
                const res = await get(API + '/config');
                const cfg = (res && res.data) || res || {};
                this.config = cfg;
                this.rootDir = cfg.rootDir || '';
                this.maxDepth = cfg.maxDepth || 12;
                this.maxFiles = cfg.maxFiles || 4000;
                this.groupDepth = cfg.groupDepth || 1;
                this.excludeDirs = Array.isArray(cfg.excludeDirs) ? cfg.excludeDirs.join(',') : (cfg.excludeDirs || '');
                this.includeExts = Array.isArray(cfg.includeExts) ? cfg.includeExts.join(',') : (cfg.includeExts || '');
            } catch (e) {
                this.error = '加载配置失败：' + (e.message || e);
            }
        },

        async analyze() {
            this.analyzing = true;
            this.error = '';
            try {
                const qs = new URLSearchParams({
                    rootDir: this.rootDir, maxDepth: this.maxDepth, maxFiles: this.maxFiles,
                    groupDepth: this.groupDepth, excludeDirs: this.excludeDirs, includeExts: this.includeExts
                }).toString();
                const res = await get(API + '/analyze?' + qs);
                if (res && res.success) this.data = res.data;
                else this.error = (res && res.error) || '分析失败';
            } catch (e) {
                this.error = '分析失败：' + (e.message || e);
            } finally {
                this.analyzing = false;
            }
        },

        exportReport() { window.open(apiUrl(API + '/export'), '_blank'); },

        selectComponent(c) { this.selected = c; this.activePane = 'detail'; },

        // 简易布局：把组件按圆形排布，边连线
        nodePos(i, total) {
            const cx = 300, cy = 280, r = Math.min(200, 60 + total * 8);
            const a = (2 * Math.PI * i) / Math.max(1, total) - Math.PI / 2;
            return { x: Math.round(cx + r * Math.cos(a)), y: Math.round(cy + r * Math.sin(a)) };
        },

        edgeLine(e) {
            const names = this.topComponents.map(c => c.name);
            const fi = names.indexOf(e.from), ti = names.indexOf(e.to);
            if (fi < 0 || ti < 0) return null;
            const a = this.nodePos(fi, names.length), b = this.nodePos(ti, names.length);
            return { x1: a.x, y1: a.y, x2: b.x, y2: b.y, w: e.weight };
        },

        visibleEdges() {
            return (this.edges || []).map(e => this.edgeLine(e)).filter(Boolean);
        },

        fmtNum(n) { return n == null ? '-' : Number(n).toLocaleString(); }
    },

    template: `
        <div class="ra-page">
            <div class="ra-toolbar">
                <div class="ra-config">
                    <input v-model="rootDir" placeholder="项目根目录（留空用默认）" class="ra-root">
                    <input v-model.number="maxDepth" type="number" min="1" title="最大深度">
                    <input v-model.number="maxFiles" type="number" min="1" title="最大文件数">
                    <button class="face-btn xs primary" :disabled="analyzing" @click="analyze">{{ analyzing?'分析中...':'▶ 开始分析' }}</button>
                </div>
                <button class="face-btn xs" @click="exportReport">导出</button>
            </div>
            <div class="ra-error" v-if="error">{{ error }}</div>

            <div class="ra-stats" v-if="data">
                <div class="ra-stat"><span class="ra-stat-num">{{ fmtNum(data.fileCount) }}</span><span>文件</span></div>
                <div class="ra-stat"><span class="ra-stat-num">{{ fmtNum(data.totalImports) }}</span><span>依赖数</span></div>
                <div class="ra-stat"><span class="ra-stat-num">{{ components.length }}</span><span>组件</span></div>
                <div class="ra-stat"><span class="ra-stat-num">{{ fmtNum(data.skippedFiles) }}</span><span>跳过</span></div>
                <div class="ra-stat ra-gen">{{ data.generatedAt }}</div>
            </div>

            <div class="ra-main" v-if="data && components.length">
                <div class="ra-graph">
                    <div class="ra-graph-head">
                        <span>依赖图</span>
                        <span class="ra-zoom">
                            <button @click="zoom=Math.max(.5,zoom-.1)">−</button>
                            <span>{{ Math.round(zoom*100) }}%</span>
                            <button @click="zoom=Math.min(2,zoom+.1)">＋</button>
                            <button @click="zoom=1">⟲</button>
                        </span>
                    </div>
                    <svg viewBox="0 0 600 560" class="ra-svg" :style="{transform:'scale('+zoom+')'}">
                        <line v-for="(e,i) in visibleEdges" :key="'e'+i"
                              :x1="e.x1" :y1="e.y1" :x2="e.x2" :y2="e.y2"
                              stroke="var(--accent,#3b82f6)" :stroke-width="Math.max(1,Math.min(5,e.w))" opacity="0.5"/>
                        <g v-for="(c,i) in topComponents" :key="c.name" @click="selectComponent(c)" class="ra-node">
                            <circle :cx="nodePos(i,topComponents.length).x" :cy="nodePos(i,topComponents.length).y"
                                    :r="Math.max(18, Math.min(42, 18 + (c.score||0)*4))"
                                    :fill="selected && selected.name===c.name ? '#f59e0b' : 'var(--accent,#3b82f6)'"/>
                            <text :x="nodePos(i,topComponents.length).x" :y="nodePos(i,topComponents.length).y+4"
                                  text-anchor="middle" fill="#fff" font-size="11">{{ c.name }}</text>
                        </g>
                    </svg>
                </div>
                <div class="ra-side">
                    <div class="ra-tabs">
                        <button class="ra-tab" :class="{active:activePane==='rank'}" @click="activePane='rank'">核心组件</button>
                        <button class="ra-tab" :class="{active:activePane==='detail'}" @click="activePane='detail'">节点详情</button>
                    </div>
                    <div class="ra-pane" v-if="activePane==='rank'">
                        <div class="ra-rank" v-for="c in components" :key="c.name" @click="selectComponent(c)">
                            <span class="ra-rank-num">#{{ c.rank }}</span>
                            <span class="ra-rank-name">{{ c.name }}</span>
                            <span class="ra-rank-meta">{{ c.files }}文件 / {{ c.imports }}依赖</span>
                            <span class="ra-rank-score">★{{ c.score }}</span>
                        </div>
                    </div>
                    <div class="ra-pane" v-else-if="activePane==='detail'">
                        <div v-if="selected">
                            <div class="ra-detail-title">{{ selected.name }}</div>
                            <div class="ra-detail-row"><span>文件数</span><span>{{ selected.files }}</span></div>
                            <div class="ra-detail-row"><span>依赖数</span><span>{{ selected.imports }}</span></div>
                            <div class="ra-detail-row"><span>入度</span><span>{{ selected.in }}</span></div>
                            <div class="ra-detail-row"><span>出度</span><span>{{ selected.out }}</span></div>
                            <div class="ra-detail-row"><span>评分</span><span>{{ selected.score }}</span></div>
                            <div class="ra-detail-row"><span>语言</span><span>{{ (selected.languages||[]).join(', ') }}</span></div>
                        </div>
                        <div class="ra-empty" v-else>点击图节点或排名项查看详情</div>
                    </div>
                </div>
            </div>
            <div class="ra-empty-big" v-else-if="data">分析完成，未发现组件</div>
            <div class="ra-empty-big" v-else>配置扫描参数，点击"开始分析"生成仓库架构图</div>
        </div>
    `,

    style: `
        .ra-page { padding:4px; }
        .ra-toolbar { display:flex; justify-content:space-between; align-items:center; gap:10px; margin-bottom:12px; }
        .ra-config { display:flex; gap:8px; align-items:center; flex-wrap:wrap; }
        .ra-config input { padding:6px 10px; background:var(--bg-input,#0f1420); border:1px solid var(--border,#2a3441); border-radius:6px; color:var(--text,#dbe4f0); }
        .ra-root { min-width:280px; }
        .ra-config input[type=number] { width:70px; }
        .face-btn.xs { padding:6px 12px; font-size:12px; border-radius:6px; border:1px solid var(--border,#2a3441); background:var(--bg-btn,#222c3a); color:var(--text,#dbe4f0); cursor:pointer; }
        .face-btn.xs.primary { background:var(--accent,#3b82f6); border-color:var(--accent,#3b82f6); color:#fff; }
        .face-btn.xs:disabled { opacity:.5; cursor:not-allowed; }
        .ra-error { padding:10px; margin-bottom:10px; border-radius:8px; background:rgba(248,113,113,.12); color:#f87171; }
        .ra-stats { display:flex; gap:20px; align-items:center; padding:12px; background:var(--bg-head,#1a2230); border-radius:8px; margin-bottom:12px; }
        .ra-stat { display:flex; flex-direction:column; align-items:center; font-size:12px; color:var(--text-dim,#8b9bb0); }
        .ra-stat-num { font-size:20px; font-weight:700; color:var(--text,#dbe4f0); }
        .ra-gen { margin-left:auto; }
        .ra-main { display:grid; grid-template-columns:1fr 320px; gap:12px; }
        .ra-graph { border:1px solid var(--border,#2a3441); border-radius:10px; overflow:hidden; background:var(--bg-card,#141922); }
        .ra-graph-head { display:flex; justify-content:space-between; padding:8px 12px; border-bottom:1px solid var(--border,#2a3441); font-weight:600; }
        .ra-zoom { display:flex; gap:8px; align-items:center; }
        .ra-zoom button { border:1px solid var(--border,#2a3441); background:var(--bg-btn,#222c3a); color:var(--text,#dbe4f0); border-radius:5px; cursor:pointer; padding:2px 8px; }
        .ra-svg { width:100%; height:540px; transform-origin:center; transition:transform .2s; }
        .ra-node { cursor:pointer; }
        .ra-node:hover circle { filter:brightness(1.3); }
        .ra-side { border:1px solid var(--border,#2a3441); border-radius:10px; background:var(--bg-card,#141922); }
        .ra-tabs { display:flex; border-bottom:1px solid var(--border,#2a3441); }
        .ra-tab { flex:1; padding:10px; border:none; background:transparent; color:var(--text-dim,#8b9bb0); cursor:pointer; }
        .ra-tab.active { color:var(--accent,#3b82f6); border-bottom:2px solid var(--accent,#3b82f6); font-weight:600; }
        .ra-pane { padding:10px; max-height:540px; overflow:auto; }
        .ra-rank { display:flex; align-items:center; gap:8px; padding:8px; border-radius:6px; cursor:pointer; font-size:12px; }
        .ra-rank:hover { background:var(--bg-hover,#232f3e); }
        .ra-rank-num { color:var(--accent,#3b82f6); font-weight:700; min-width:28px; }
        .ra-rank-name { flex:1; font-weight:600; }
        .ra-rank-meta { color:var(--text-dim,#8b9bb0); }
        .ra-rank-score { color:#fbbf24; }
        .ra-detail-title { font-size:18px; font-weight:700; margin-bottom:12px; }
        .ra-detail-row { display:flex; justify-content:space-between; padding:6px 0; border-bottom:1px dashed var(--border,#2a3441); font-size:13px; }
        .ra-detail-row span:first-child { color:var(--text-dim,#8b9bb0); }
        .ra-empty, .ra-empty-big { padding:40px; text-align:center; color:var(--text-dim,#8b9bb0); }
        @media (max-width: 1100px) { .ra-main { grid-template-columns:1fr; } }
    `
};
