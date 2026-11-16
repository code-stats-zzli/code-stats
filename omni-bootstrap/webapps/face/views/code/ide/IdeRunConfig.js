import { ideApi } from './ide-api.js';
import { Message } from '../../../../vue/shared/message.js';

export const IdeRunConfig = {
    name: 'ide-run-config',
    data() {
        return {
            config: {
                mainClass:    '',
                vmArgs:       '',
                programArgs:  '',
                env:          '',
                workDir:      ''
            },
            saving: false
        };
    },
    async mounted() {
        try {
            const cfg = await ideApi.getRunConfig();
            if (cfg && typeof cfg === 'object') Object.assign(this.config, cfg);
        } catch (e) {}
    },
    methods: {
        async save() {
            this.saving = true;
            try {
                await ideApi.saveRunConfig(this.config);
                Message.success('运行配置已保存');
            } catch (e) {
                Message.error('保存失败: ' + e.message);
            } finally {
                this.saving = false;
            }
        },
        run() {
            this.$emit('run', { ...this.config });
        }
    },
    template: `
        <div class="ide-run-config">
            <div class="ide-run-form">
                <label>主类</label>
                <input type="text" v-model="config.mainClass"
                       placeholder="com.example.Main"/>
                <label>VM 参数</label>
                <textarea v-model="config.vmArgs" rows="2"
                          placeholder="-Xmx512m -Dfoo=bar"></textarea>
                <label>程序参数</label>
                <input type="text" v-model="config.programArgs"
                       placeholder="--profile=dev"/>
                <label>环境变量</label>
                <textarea v-model="config.env" rows="2"
                          placeholder="KEY1=val1&#10;KEY2=val2"></textarea>
                <label>工作目录</label>
                <input type="text" v-model="config.workDir"
                       placeholder="留空则使用项目根目录"/>
            </div>
            <div class="ide-run-actions">
                <button class="ide-btn" @click="save" :disabled="saving">
                    {{ saving ? '⏳ 保存中' : '💾 保存配置' }}
                </button>
                <button class="ide-btn primary" @click="run">▶️ 运行</button>
            </div>
        </div>
    `,
    style: `
        .ide-run-config{display:flex;flex-direction:column;height:100%;min-height:0}
        .ide-run-form{flex:1;overflow-y:auto;padding:14px;
            display:flex;flex-direction:column;gap:6px;font-size:12.5px}
        .ide-run-form label{color:#475569;font-weight:600;margin-top:4px}
        .ide-run-form input,
        .ide-run-form textarea{
            width:100%;padding:6px 10px;border:1px solid rgba(0,102,255,.3);
            border-radius:8px;font-family:'JetBrains Mono',monospace;
            font-size:12.5px;outline:none;background:#fff;resize:vertical}
        .ide-run-form input:focus,
        .ide-run-form textarea:focus{border-color:#0066ff;
            box-shadow:0 0 0 3px rgba(0,102,255,.12)}
        .ide-run-actions{display:flex;gap:8px;padding:12px 14px;
            border-top:1px solid rgba(0,102,255,.12);flex-shrink:0;
            justify-content:flex-end}
    `
};

