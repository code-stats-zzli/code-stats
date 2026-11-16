import { IdeRunConfig } from './IdeRunConfig.js';

/** 运行配置弹窗 */
export const IdeRunDialog = {
    name: 'ide-run-dialog',
    components: { 'ide-run-config': IdeRunConfig },
    methods: {
        close() { this.$emit('close'); },
        onRun(cfg) { this.$emit('run', cfg); }
    },
    template: `
        <div class="ide-modal-mask" @click.self="close">
            <div class="ide-modal-dialog">
                <div class="ide-modal-head">
                    <span>▶️ 运行配置</span>
                    <button class="ide-modal-close" @click="close">✕</button>
                </div>
                <div class="ide-modal-body">
                    <ide-run-config @run="onRun"></ide-run-config>
                </div>
            </div>
        </div>
    `,
    style: `
        .ide-modal-mask{position:fixed;inset:0;background:rgba(15,23,42,.45);
            z-index:9998;display:flex;align-items:center;justify-content:center;
            backdrop-filter:blur(2px)}
        .ide-modal-dialog{width:min(640px,92vw);max-height:86vh;background:#fff;
            border-radius:16px;box-shadow:0 20px 60px rgba(0,0,0,.25);
            display:flex;flex-direction:column;overflow:hidden}
        .ide-modal-head{display:flex;justify-content:space-between;align-items:center;
            padding:12px 18px;border-bottom:1px solid rgba(0,102,255,.15);
            font-size:14px;font-weight:600;color:#0066ff}
        .ide-modal-close{background:transparent;border:none;cursor:pointer;
            font-size:16px;color:#94a3b8}
        .ide-modal-body{flex:1;min-height:0;overflow:hidden}
    `
};

