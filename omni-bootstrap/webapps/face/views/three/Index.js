/**
 * 3D 可视化模块（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + threeApi
 * 说明：3D 场景渲染依赖 three.js，此处提供数据与场景选择壳，
 *       后续接入 3d-force-graph 时只需替换 canvas 渲染层。
 */
import { ModulePage } from '../_shared/index.js';
import { threeApi } from '../_api/index.js';

export const ThreeModule = {
    name: 'face-three-module',
    components: { 'module-page': ModulePage },
    data() {
        return {
            loading: false,
            error: '',
            scenes: [],
            currentScene: '',
            graph: null,
            modules: [],
            classes: [],
            activeTab: 'graph'
        };
    },
    computed: {
        actions() {
            return [
                { key: 'graph', label: '拓扑', icon: '🕸️', primary: this.activeTab === 'graph' },
                { key: 'modules', label: '模块', icon: '📦', primary: this.activeTab === 'modules' },
                { key: 'classes', label: '类', icon: '📊', primary: this.activeTab === 'classes' }
            ];
        }
    },
    mounted() { this.loadAll(); },
    methods: {
        onAction(key) { if (key === 'graph' || key === 'modules' || key === 'classes') this.activeTab = key; },
        async loadAll() {
            this.loading = true; this.error = '';
            try {
                const [scenes, graph, mods, classes] = await Promise.all([
                    threeApi.scenes(), threeApi.graph(), threeApi.modules(), threeApi.classes()
                ]);
                this.scenes = Array.isArray(scenes) ? scenes : (scenes.scenes || []);
                this.graph = graph;
                this.modules = Array.isArray(mods) ? mods : (mods.modules || []);
                this.classes = Array.isArray(classes) ? classes : (classes.classes || []);
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        stat(obj, key) {
            if (!obj) return 0;
            if (Array.isArray(obj)) return obj.length;
            return obj[key] != null ? obj[key] : (obj.total || 0);
        }
    },
    template: `
        <module-page title="3D 可视化" sub="调用链 / 模块拓扑 / 类依赖 / 场景"
                     icon="🌐" :actions="actions" :loading="loading" :error="error"
                     @action="onAction" @retry="loadAll">

            <div class="th-stats">
                <div class="th-stat"><span class="th-stat-num">{{ stat(modules) }}</span><span class="th-stat-label">模块</span></div>
                <div class="th-stat"><span class="th-stat-num">{{ stat(classes) }}</span><span class="th-stat-label">类</span></div>
                <div class="th-stat"><span class="th-stat-num">{{ stat(graph,'nodes') }}</span><span class="th-stat-label">节点</span></div>
                <div class="th-stat"><span class="th-stat-num">{{ stat(graph,'edges') }}</span><span class="th-stat-label">关系</span></div>
            </div>

            <div v-if="activeTab === 'graph'" class="th-canvas">
                <div class="th-canvas-hint">🕸️ 调用链拓扑视图（数据已加载，渲染层待接入）</div>
            </div>
            <div v-else-if="activeTab === 'modules'" class="th-list">
                <div class="th-item" v-for="m in modules" :key="m.name || m">
                    📦 {{ m.name || m }} <span v-if="m.count" class="th-item-num">{{ m.count }}</span>
                </div>
                <div class="face-empty" v-if="!modules.length">暂无模块数据</div>
            </div>
            <div v-else class="th-list">
                <div class="th-item" v-for="c in classes" :key="c.name || c">
                    📄 {{ c.name || c }}
                </div>
                <div class="face-empty" v-if="!classes.length">暂无类数据</div>
            </div>
        </module-page>
    `,
    style: `
        .th-scene{padding:6px 10px;border:1px solid rgba(0,102,255,.2);border-radius:8px;font-size:12px}
        .th-stats{display:grid;grid-template-columns:repeat(4,1fr);gap:12px;margin-bottom:14px}
        .th-stat{display:flex;flex-direction:column;align-items:center;gap:4px;
            background:rgba(255,255,255,.75);border:1px solid rgba(0,102,255,.16);
            border-radius:12px;padding:14px}
        .th-stat-num{font-size:22px;font-weight:600;color:var(--accent-primary,#0066ff)}
        .th-stat-label{font-size:12px;color:#64748b}
        .th-canvas{flex:1;min-height:240px;display:flex;align-items:center;justify-content:center;
            background:rgba(255,255,255,.55);border:1px dashed rgba(0,102,255,.25);border-radius:14px}
        .th-canvas-hint{color:#94a3b8;font-size:14px}
        .th-list{flex:1;min-height:0;overflow:auto;display:flex;flex-direction:column;gap:8px}
        .th-item{display:flex;align-items:center;justify-content:space-between;
            background:rgba(255,255,255,.75);border:1px solid rgba(0,102,255,.14);
            border-radius:10px;padding:10px 14px;font-size:13px;color:#475569}
        .th-item-num{color:#0066ff;font-weight:600}
        @media(max-width:700px){.th-stats{grid-template-columns:repeat(2,1fr)}}
    `
};
