export const AnalysisModeSidebar = {
    name: 'analysis-mode-sidebar',
    props: {
        modelValue: { type: String, default: 'project' },
        modes: { type: Array, default: () => [] }
    },
    methods: {
        pick(mode) {
            if (mode.disabled) return;
            this.$emit('update:modelValue', mode.id);
            this.$emit('change', mode);
        }
    },
    template: `
        <aside class="analysis-sidebar">
            <div class="analysis-sidebar-title">分析模式</div>
            <button v-for="m in modes" :key="m.id"
                    class="analysis-mode-item"
                    :class="{ active: modelValue === m.id, disabled: m.disabled }"
                    @click="pick(m)">
                <span class="analysis-mode-icon">{{ m.icon }}</span>
                <span>{{ m.label }}</span>
            </button>
        </aside>
    `,
    style: `
        .analysis-sidebar{width:190px;flex-shrink:0;background:rgba(255,255,255,.75);
            border:1px solid rgba(0,102,255,.18);border-radius:18px;padding:12px;
            display:flex;flex-direction:column;gap:6px;backdrop-filter:blur(16px)}
        .analysis-sidebar-title{font-size:12px;color:#64748b;font-weight:600;
            padding:6px 10px 10px}
        .analysis-mode-item{display:flex;align-items:center;gap:8px;width:100%;
            padding:10px 12px;border:0;border-radius:12px;background:transparent;
            color:#475569;font-size:13px;cursor:pointer;text-align:left;
            transition:.15s;font-family:inherit}
        .analysis-mode-item:hover{background:rgba(0,102,255,.08);color:#0066ff}
        .analysis-mode-item.active{background:#0066ff;color:#fff;
            box-shadow:0 8px 20px rgba(0,102,255,.25)}
        .analysis-mode-item.disabled{opacity:.45;cursor:not-allowed}
        .analysis-mode-icon{width:18px;text-align:center}
    `
};