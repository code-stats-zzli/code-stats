export const IdeLifecycle = {
    name: 'ide-lifecycle',
    data() {
        return {
            phases: [
                { id: 'clean',    label: 'clean',    icon: '🧹' },
                { id: 'validate', label: 'validate', icon: '✅' },
                { id: 'compile',  label: 'compile',  icon: '🔧' },
                { id: 'test',     label: 'test',     icon: '🧪' },
                { id: 'package',  label: 'package',  icon: '📦' },
                { id: 'verify',   label: 'verify',   icon: '🛡️' },
                { id: 'install',  label: 'install',  icon: '⬇️' },
                { id: 'deploy',   label: 'deploy',   icon: '🚀' },
                { id: 'site',     label: 'site',     icon: '📚' }
            ]
        };
    },
    methods: {
        run(phase) { this.$emit('run', phase.id); }
    },
    template: `
        <aside class="ide-lifecycle">
            <div class="ide-lifecycle-title">🔧 Maven 生命周期</div>
            <div class="ide-lifecycle-list">
                <button v-for="p in phases" :key="p.id"
                        class="ide-lifecycle-btn"
                        @click="run(p)">
                    <span class="ide-lifecycle-icon">{{ p.icon }}</span>
                    <span>{{ p.label }}</span>
                </button>
            </div>
        </aside>
    `,
    style: `
        .ide-lifecycle{width:170px;flex-shrink:0;display:flex;flex-direction:column;
            background:rgba(255,255,255,.86);border:1px solid rgba(0,102,255,.18);
            border-radius:16px;backdrop-filter:blur(16px);overflow:hidden}
        .ide-lifecycle-title{padding:10px 12px;font-size:12.5px;font-weight:600;
            color:#0066ff;border-bottom:1px solid rgba(0,102,255,.12);flex-shrink:0}
        .ide-lifecycle-list{flex:1;overflow-y:auto;padding:8px;
            display:flex;flex-direction:column;gap:4px}
        .ide-lifecycle-btn{display:flex;align-items:center;gap:8px;
            padding:7px 10px;border:1px solid transparent;border-radius:8px;
            background:transparent;cursor:pointer;font-size:12.5px;
            color:#334155;text-align:left;font-family:'JetBrains Mono',monospace;
            transition:.15s}
        .ide-lifecycle-btn:hover{background:rgba(0,102,255,.08);
            border-color:rgba(0,102,255,.25);color:#0066ff}
        .ide-lifecycle-icon{width:16px;text-align:center}
    `
};

