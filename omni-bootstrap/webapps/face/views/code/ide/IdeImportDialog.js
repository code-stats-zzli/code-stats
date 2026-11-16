import { analysisApi } from '../analysis-api.js';
import { Message } from '../../../../vue/shared/message.js';

export const IdeImportDialog = {
    name: 'ide-import-dialog',
    props: {
        targetRoot: { type: String, default: '' }
    },
    data() {
        return {
            content: '',
            conflictStrategy: 'overwrite',
            importing: false,
            logs: []
        };
    },
    methods: {
        close() { this.$emit('close'); },
        async handleImport() {
            if (!this.content.trim()) {
                Message.warning('请先粘贴代码内容');
                return;
            }
            if (!this.targetRoot) {
                Message.warning('目标根目录为空');
                return;
            }
            this.importing = true;
            this.logs = [];
            try {
                const res = await analysisApi.executeImport({
                    targetRoot: this.targetRoot,
                    conflictStrategy: this.conflictStrategy,
                    content: this.content
                });
                this.logs = res.logs || [];
                Message.success(
                    `导入完成：成功 ${res.success} 个，失败 ${res.failed} 个`
                );
                this.$emit('imported');
            } catch (e) {
                Message.error('导入失败: ' + e.message);
            } finally {
                this.importing = false;
            }
        }
    },
    template: `
        <div class="ide-import-mask" @click.self="close">
            <div class="ide-import-dialog">
                <div class="ide-import-head">
                    <span>📥 导入代码（merge 格式）</span>
                    <button class="ide-import-close" @click="close">✕</button>
                </div>
                <div class="ide-import-body">
                    <textarea v-model="content" class="ide-import-textarea"
                              placeholder="粘贴 // ======== <path> ======== 分隔的代码内容..."></textarea>
                    <div class="ide-import-row">
                        <label>目标根目录</label>
                        <input type="text" :value="targetRoot" disabled />
                        <label>冲突策略</label>
                        <select v-model="conflictStrategy">
                            <option value="overwrite">覆盖</option>
                            <option value="skip">跳过</option>
                        </select>
                    </div>
                    <div class="ide-import-logs" v-if="logs.length">
                        <div v-for="(l, i) in logs" :key="i"
                             :class="['ide-import-log', l.status.toLowerCase()]">
                            [{{ l.status }}] {{ l.path }} — {{ l.message }}
                        </div>
                    </div>
                </div>
                <div class="ide-import-foot">
                    <button class="ide-btn" @click="close">取消</button>
                    <button class="ide-btn primary" @click="handleImport" :disabled="importing">
                        {{ importing ? '⏳ 导入中' : '🚀 开始导入' }}
                    </button>
                </div>
            </div>
        </div>
    `,
    style: `
        .ide-import-mask{position:fixed;inset:0;background:rgba(15,23,42,.45);
            z-index:9999;display:flex;align-items:center;justify-content:center;
            backdrop-filter:blur(2px)}
        .ide-import-dialog{width:min(720px,92vw);max-height:86vh;background:#fff;
            border-radius:16px;box-shadow:0 20px 60px rgba(0,0,0,.25);
            display:flex;flex-direction:column;overflow:hidden}
        .ide-import-head{display:flex;justify-content:space-between;align-items:center;
            padding:12px 18px;border-bottom:1px solid rgba(0,102,255,.15);
            font-size:14px;font-weight:600;color:#0066ff}
        .ide-import-close{background:transparent;border:none;cursor:pointer;
            font-size:16px;color:#94a3b8}
        .ide-import-body{padding:14px 18px;display:flex;flex-direction:column;
            gap:10px;overflow-y:auto}
        .ide-import-textarea{width:100%;height:220px;padding:10px;
            border:1px solid rgba(0,102,255,.3);border-radius:10px;
            font-family:'JetBrains Mono',monospace;font-size:12.5px;
            line-height:1.5;resize:vertical;outline:none}
        .ide-import-textarea:focus{border-color:#0066ff;
            box-shadow:0 0 0 3px rgba(0,102,255,.12)}
        .ide-import-row{display:flex;align-items:center;gap:8px;font-size:12.5px}
        .ide-import-row label{color:#475569;font-weight:600}
        .ide-import-row input,.ide-import-row select{
            flex:1;padding:6px 10px;border:1px solid rgba(0,102,255,.3);
            border-radius:8px;background:#fff;font-family:'JetBrains Mono',monospace}
        .ide-import-logs{max-height:160px;overflow-y:auto;
            background:#0a0f1a;border-radius:8px;padding:8px;
            font-family:'JetBrains Mono',monospace;font-size:11.5px}
        .ide-import-log{margin-bottom:2px;color:#a5d6ff}
        .ide-import-log.success{color:#22c55e}
        .ide-import-log.skipped{color:#f59e0b}
        .ide-import-log.failed{color:#ef4444}
        .ide-import-foot{display:flex;justify-content:flex-end;gap:8px;
            padding:12px 18px;border-top:1px solid rgba(0,102,255,.15)}
    `
};

