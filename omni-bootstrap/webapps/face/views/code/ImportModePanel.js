import { analysisApi } from './analysis-api.js';
import { DirectoryTree } from './DirectoryTree.js';
import { Message } from '../../../vue/shared/message.js';

export const ImportModePanel = {
    name: 'import-mode-panel',
    components: { 'directory-tree': DirectoryTree },
    data() {
        return {
            configLoaded: false,
            inputContent: '',
            parsing: false,
            parseResult: null,
            targetRoot: '',
            conflictStrategy: 'overwrite',
            importing: false,
            importLogs: []
        };
    },
    async mounted() {
        await this.loadConfig();
        this.configLoaded = true;
    },
    methods: {
        async loadConfig() {
            try {
                const cfg = await analysisApi.getCodeConfig();
                if (cfg && cfg.rootDir) {
                    this.targetRoot = cfg.rootDir;
                }
            } catch (e) {}
        },
        onDirSelect(node) {
            if (node && node.directory) {
                this.targetRoot = node.path;
            }
        },
        async handleParse() {
            if (!this.inputContent.trim()) {
                Message.warning('请先粘贴代码');
                return;
            }
            this.parsing = true;
            this.parseResult = null;
            this.importLogs = [];
            try {
                const res = await analysisApi.parseImport(this.inputContent);
                if (res.error) {
                    Message.error(res.error);
                } else {
                    this.parseResult = res;
                    if (res.total === 0) Message.warning('未找到任何有效文件分隔符');
                }
            } catch (e) {
                Message.error('解析失败: ' + e.message);
            } finally {
                this.parsing = false;
            }
        },
        async handleImport() {
            if (!this.parseResult || this.parseResult.total === 0) return;
            if (!this.targetRoot) {
                Message.warning('请选择目标根目录');
                return;
            }
            this.importing = true;
            this.importLogs = [];
            try {
                const res = await analysisApi.executeImport({
                    targetRoot: this.targetRoot,
                    conflictStrategy: this.conflictStrategy,
                    content: this.inputContent
                });
                this.importLogs = res.logs || [];
                Message.success(`导入完成：成功 ${res.success} 个，失败 ${res.failed} 个`);
            } catch (e) {
                Message.error('导入失败: ' + e.message);
            } finally {
                this.importing = false;
            }
        },
        clearContent() {
            this.inputContent = '';
            this.parseResult = null;
            this.importLogs = [];
        },
        async pasteContent() {
            try {
                const text = await navigator.clipboard.readText();
                this.inputContent = text;
                Message.success('已粘贴');
            } catch (e) {
                Message.warning('无法访问剪贴板，请手动 Ctrl+V 粘贴');
            }
        },
        generateSample() {
            const hr = '// ======== ';
            this.inputContent = 
                hr + 'src/main/java/com/example/Demo.java ========\n' +
                'package com.example;\n' +
                'public class Demo {\n' +
                '    public static void main(String[] args) {\n' +
                '        System.out.println("Hello CodeStats!");\n' +
                '    }\n' +
                '}\n\n' +
                hr + 'pom.xml ========\n' +
                '<project>\n' +
                '  <modelVersion>4.0.0</modelVersion>\n' +
                '</project>\n';
        },
        formatSize(bytes) {
            if (!bytes) return '0 B';
            if (bytes < 1024) return bytes + ' B';
            if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB';
            return (bytes / 1024 / 1024).toFixed(2) + ' MB';
        }
    },
    template: `
    <section class="import-panel">
        <aside class="import-tree">
            <directory-tree v-if="configLoaded" :root-path="targetRoot" @select="onDirSelect"></directory-tree>
            <div v-else class="dir-tree-loading">⏳ 加载中...</div>
        </aside>

        <div class="import-main">
            <div class="face-card">
                <div class="face-card-title" style="justify-content: space-between;">
                    <span>📥 内容输入</span>
                    <div style="display:flex; gap:8px;">
                        <button class="face-btn" @click="pasteContent">📋 粘贴</button>
                        <button class="face-btn" @click="generateSample">💡 生成示例</button>
                        <button class="face-btn" @click="clearContent">🗑️ 清空</button>
                    </div>
                </div>
                <textarea v-model="inputContent" 
                          class="import-textarea" 
                          placeholder="请粘贴以 // ======== <path> ======== 为分隔符的代码内容..."></textarea>
                
                <div class="face-actions" style="justify-content: flex-end; margin-top: 10px;">
                    <button class="face-btn primary" @click="handleParse" :disabled="parsing">
                        {{ parsing ? '⏳ 解析中...' : '🔍 解析代码' }}
                    </button>
                </div>
            </div>

            <div class="face-card" v-if="parseResult">
                <div class="face-card-title">📄 解析结果</div>
                <div class="parse-summary">
                    <span>共识别到 <b>{{ parseResult.total }}</b> 个文件，总计 <b>{{ formatSize(parseResult.totalSize) }}</b></span>
                </div>
                <div class="face-table-wrap" style="max-height: 200px;">
                    <table class="face-table">
                        <thead><tr><th>文件路径</th><th>大小</th></tr></thead>
                        <tbody>
                            <tr v-for="f in parseResult.files" :key="f.path">
                                <td>{{ f.path }}</td>
                                <td>{{ formatSize(f.size) }}</td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </div>

            <div class="face-card" v-if="parseResult && parseResult.total > 0">
                <div class="face-card-title">🚀 执行导入</div>
                <div class="import-execute-row">
                    <label>目标根目录:</label>
                    <input type="text" v-model="targetRoot" class="import-input" style="flex:1;" />
                    
                    <label style="margin-left: 12px;">冲突处理:</label>
                    <select v-model="conflictStrategy" class="import-input" style="width: 120px;">
                        <option value="overwrite">覆盖 (默认)</option>
                        <option value="skip">跳过</option>
                    </select>
                    
                    <button class="face-btn primary" @click="handleImport" :disabled="importing" style="margin-left:12px;">
                        {{ importing ? '⏳ 导入中...' : '🚀 执行导入' }}
                    </button>
                </div>
            </div>

            <div class="face-card import-log-card" v-if="importLogs.length > 0">
                <div class="face-card-title">📝 导入日志</div>
                <div class="import-log-list">
                    <div v-for="(log, i) in importLogs" :key="i" class="import-log-item" :class="log.status.toLowerCase()">
                        <span class="status-tag">[{{ log.status }}]</span>
                        <span class="log-path">{{ log.path }}</span>
                        <span class="log-msg">{{ log.message }}</span>
                    </div>
                </div>
            </div>
        </div>
    </section>
    `,
    style: `
    .import-panel { display: flex; gap: 14px; height: 100%; min-height: 0; padding: 12px 0; }
    .import-tree { width: 280px; flex-shrink: 0; min-height: 550px;
        background: rgba(255,255,255,.85); border: 1px solid rgba(0,102,255,.18);
        border-radius: 18px; backdrop-filter: blur(16px); overflow: hidden;
        display: flex; flex-direction: column; }
    .import-main { flex: 1; min-width: 0; min-height: 0;
        display: flex; flex-direction: column; gap: 12px; overflow-y: auto; padding-right: 4px; }
    .import-textarea { width: 100%; height: 250px; padding: 12px;
        border: 1px solid rgba(0,102,255,.3); border-radius: 12px;
        font-family: 'JetBrains Mono', monospace; font-size: 13px; line-height: 1.5;
        resize: vertical; outline: none; transition: 0.15s; }
    .import-textarea:focus { border-color: #0066ff; box-shadow: 0 0 0 3px rgba(0,102,255,.1); }
    .parse-summary { font-size: 13px; color: #64748b; margin-bottom: 10px; }
    .import-execute-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; font-size: 13px; }
    .import-input { padding: 6px 12px; border: 1px solid rgba(0,102,255,.3); border-radius: 8px; outline: none; font-size: 13px; }
    .import-input:focus { border-color: #0066ff; }
    .import-log-card { flex: 1; min-height: 200px; display: flex; flex-direction: column; }
    .import-log-list { flex: 1; overflow-y: auto; background: #0a0f1a; color: #a5d6ff;
        border-radius: 8px; padding: 10px; font-family: 'JetBrains Mono', monospace; font-size: 12px; }
    .import-log-item { margin-bottom: 4px; display: flex; gap: 8px; }
    .import-log-item.success { color: #22c55e; }
    .import-log-item.skipped { color: #f59e0b; }
    .import-log-item.failed { color: #ef4444; }
    .status-tag { font-weight: bold; }
    .log-path { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .log-msg { color: #64748b; font-size: 11px; }
    .dir-tree-loading { padding: 20px; text-align: center; font-size: 12.5px; color: #94a3b8; }
    `
};