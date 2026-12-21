/**
 * 3D 工作室（SimpleVue 组件 · 原生交互承载版）
 * 该模块是重交互原生应用（拖拽 / SVG 画布 / WebGL 3D），按规划以 iframe 嵌入
 * demo 完整真实页面，保留 100% 原生交互能力，避免标准组件重写导致功能退化。
 */
export const ThreeModule = {
    name: 'three-module',
    data() {
        return {
            views: [
                { id: 'studio', label: '3D 工作台', src: 'embedded/three/studio/index.html' },
                { id: 'scene', label: '场景', src: 'embedded/three/scene/3d-scene.html' },
                { id: 'modules', label: '模块', src: 'embedded/three/modules/modules.html' },
                { id: 'callchain', label: '调用链', src: 'embedded/three/callchain/callchain.html' },
                { id: 'barchart', label: '柱状图', src: 'embedded/three/barchart/barchart.html' }
            ],
            current: 'studio',
            loading: true
        };
    },
    methods: {
        onLoad() { this.loading = false; },
        switchView(id) { this.current = id; this.loading = true; },
        currentSrc() { const v = this.views.find(x => x.id === this.current); return v ? v.src : ''; },
        reload() { this.loading = true; const f = this.$el && this.$el.querySelector('iframe'); if (f) f.src = f.src; }
    },
    template: `
        <div class="embed-wrap">
            <div class="embed-bar">
                <h2>🌐 three.js 三维场景</h2>
                <div class="embed-view-tabs">
                    <button class="face-btn small" v-for="v in views" :key="v.id"
                            :class="{ primary: current===v.id }" @click="switchView(v.id)">{{ v.label }}</button>
                </div>
                <button class="face-btn" @click="reload">🔄 重载</button>
            </div>
            <div class="embed-loading" v-if="loading">加载中…</div>
            <iframe class="embed-frame" :src="currentSrc()" @load="onLoad"></iframe>
        </div>
    `,
    style: `
        .embed-wrap { display:flex; flex-direction:column; height:100%; box-sizing:border-box; padding:8px; }
        .embed-bar { display:flex; align-items:center; justify-content:space-between; padding:6px 10px; margin-bottom:6px; }
        .embed-bar h2 { margin:0; font-size:15px; font-weight:500; white-space:nowrap; }
        .embed-view-tabs { display:flex; gap:4px; flex-wrap:wrap; }
        .embed-loading { position:absolute; z-index:1; padding:8px 14px; opacity:.7; }
        .embed-frame { flex:1; width:100%; border:1px solid var(--ui-border,#333); border-radius:6px; background:#fff; }
    `
};
