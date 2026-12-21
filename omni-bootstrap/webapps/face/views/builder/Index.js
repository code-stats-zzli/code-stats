/**
 * 应用构建器（SimpleVue 组件 · 原生交互承载版）
 * 该模块是重交互原生应用（拖拽 / SVG 画布 / WebGL 3D），按规划以 iframe 嵌入
 * demo 完整真实页面，保留 100% 原生交互能力，避免标准组件重写导致功能退化。
 */
export const BuilderModule = {
    name: 'builder-module',
    data() { return { src: '../embedded/builder/index.html', loading: true }; },
    methods: {
        onLoad() { this.loading = false; },
        reload() { this.loading = true; const f = this.$el && this.$el.querySelector('iframe'); if (f) f.src = f.src; }
    },
    template: `
        <div class="embed-wrap">
            <div class="embed-bar">
                <h2>拖拽式页面搭建 · 组件面板 / 画布 / 属性编辑</h2>
                <button class="face-btn" @click="reload">🔄 重载</button>
            </div>
            <div class="embed-loading" v-if="loading">加载中…</div>
            <iframe class="embed-frame" :src="src" @load="onLoad"></iframe>
        </div>
    `,
    style: `
        .embed-wrap { display:flex; flex-direction:column; height:100%; box-sizing:border-box; padding:8px; }
        .embed-bar { display:flex; align-items:center; justify-content:space-between; padding:6px 10px; margin-bottom:6px; }
        .embed-bar h2 { margin:0; font-size:15px; font-weight:500; }
        .embed-loading { position:absolute; z-index:1; padding:8px 14px; opacity:.7; }
        .embed-frame { flex:1; width:100%; border:1px solid var(--ui-border,#333); border-radius:6px; background:#fff; }
    `
};
