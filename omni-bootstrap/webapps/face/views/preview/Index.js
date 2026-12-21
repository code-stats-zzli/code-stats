/**
 * 预览中心（SimpleVue 标准组件版）
 * 按 demo/preview 真实功能：多视图切换（iframe 聚合）。
 */
import demoCss from './demo.js';

const VIEWS = [
    { id: 'file', label: '文件预览', src: 'embedded/officesuite/preview.html' },
    { id: 'web', label: '网页预览', src: 'embedded/webpreview/index.html' },
    { id: 'three', label: '3D 预览', src: 'embedded/three/studio/index.html' }
];

export const PreviewModule = {
    name: 'preview-module',
    data() { return { views: VIEWS, current: 'file' }; },
    mounted() {
        const h = location.hash.replace('#','');
        if (h && this.views.some(v => v.id === h)) this.current = h;
    },
    methods: {
        switchView(id) { this.current = id; location.hash = id; },
        currentSrc() { const v = this.views.find(x => x.id === this.current); return v ? v.src : ''; }
    },
    template: `
        <div class="preview-hub">
            <div class="ph-tabs">
                <button v-for="v in views" :key="v.id" class="face-btn" :class="{ primary: current===v.id }"
                        @click="switchView(v.id)">{{ v.label }}</button>
            </div>
            <iframe class="ph-frame" :src="currentSrc()"></iframe>
        </div>
    `,
    style: demoCss + `
        .preview-hub { padding:12px; height:100%; box-sizing:border-box; display:flex; flex-direction:column; }
        .ph-tabs { display:flex; gap:8px; margin-bottom:10px; }
        .ph-frame { flex:1; width:100%; border:1px solid var(--ui-border,#333); border-radius:8px; background:#fff; }
    `
};
