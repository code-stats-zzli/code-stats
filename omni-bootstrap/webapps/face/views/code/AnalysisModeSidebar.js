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
    style: ''
};