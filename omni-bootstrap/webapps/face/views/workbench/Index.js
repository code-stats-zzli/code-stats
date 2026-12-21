/**
 * 工作台（SimpleVue 组件 · 原生应用承载版）
 * workbench 是完整单体应用（Chat / IDE / 会话 / 连接器 / 配置，41 个 API），
 * 按规划以 iframe 嵌入 demo 完整真实页面，保留全部原生交互能力。
 */
export const WorkbenchModule = {
    name: 'workbench-module',
    data() { return { src: '../embedded/workbench/workbench.html', loading: true }; },
    methods: {
        onLoad() { this.loading = false; },
        reload() { this.loading = true; const f = this.$el && this.$el.querySelector('iframe'); if (f) f.src = f.src; }
    },
    template: `
        <div class="embed-wrap">
            <div class="embed-bar">
                <h2>🛠️ 智能工作台 · Chat / IDE / 会话 / 连接器</h2>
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
