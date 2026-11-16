import { IdeRunConfig } from './IdeRunConfig.js';
import { IdeJdkMaven } from './IdeJdkMaven.js';

/**
 * 整合「运行配置」与「JDK/Maven配置」的弹窗
 */
export const IdeConfigDialog = {
    name: 'ide-config-dialog',
    components: { 
        'ide-run-config': IdeRunConfig, 
        'ide-jdk-maven': IdeJdkMaven 
    },
    data() { 
        return { activeTab: 'run' }; 
    },
    methods: {
        close() { this.$emit('close'); },
        onRun(cfg) { this.$emit('run', cfg); }
    },
    template: `
        <div class="ide-modal-mask" @click.self="close">
            <div class="ide-modal-dialog" style="width:min(720px,92vw)">
                <div class="ide-modal-head">
                    <span>⚙️ 构建与运行配置</span>
                    <button class="ide-modal-close" @click="close">✕</button>
                </div>
                <div class="ide-tabs">
                    <button class="ide-tab-btn" :class="{active: activeTab==='run'}" @click="activeTab='run'">▶️ 运行配置</button>
                    <button class="ide-tab-btn" :class="{active: activeTab==='jdk'}" @click="activeTab='jdk'">🔧 JDK/Maven</button>
                </div>
                <div class="ide-modal-body">
                    <ide-run-config v-if="activeTab==='run'" @run="onRun"></ide-run-config>
                    <ide-jdk-maven v-if="activeTab==='jdk'"></ide-jdk-maven>
                </div>
            </div>
        </div>
    `,
    style: `
        .ide-modal-mask{position:fixed;inset:0;background:rgba(15,23,42,.45);
            z-index:9998;display:flex;align-items:center;justify-content:center;
            backdrop-filter:blur(2px)}
        .ide-modal-dialog{max-height:86vh;background:#fff;
            border-radius:16px;box-shadow:0 20px 60px rgba(0,0,0,.25);
            display:flex;flex-direction:column;overflow:hidden}
        .ide-modal-head{display:flex;justify-content:space-between;align-items:center;
            padding:12px 18px;border-bottom:1px solid rgba(0,102,255,.15);
            font-size:14px;font-weight:600;color:#0066ff}
        .ide-modal-close{background:transparent;border:none;cursor:pointer;
            font-size:16px;color:#94a3b8}
        .ide-tabs{display:flex; border-bottom:1px solid rgba(0,102,255,.15); padding: 0 14px; background: #f8fafc;}
        .ide-tab-btn{background:transparent; border:none; padding:10px 16px; 
            font-size:13px; cursor:pointer; color:#64748b; 
            border-bottom:2px solid transparent; margin-bottom:-1px; font-family:inherit;}
        .ide-tab-btn:hover{color:#0066ff;}
        .ide-tab-btn.active{color:#0066ff; border-bottom-color:#0066ff; font-weight:600;}
        .ide-modal-body{flex:1;min-height:0;overflow:hidden; background:#fff;}
    `
};

