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
            importLogs: [],

            // ★ 新增：目录树 & 多选
            treeRoot: null,
            expanded: {},
            selectedPaths: []
        };
    },
    computed: {
        flatTreeRows() {
            const rows = [];
            const walk = (node, depth) => {
                if (!node || !node.children) return;
                node.children.forEach(child => {
                    rows.push({
                        name: child.name,
                        path: child.path,
                        isDir: child.isDir,
                        size: child.size,
                        depth: depth
                    });
                    if (child.isDir && this.expanded[child.path]) {
                        walk(child, depth + 1);
                    }
                });
            };
            if (this.treeRoot) walk(this.treeRoot, 0);
            return rows;
        }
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

        /* ==================== 目录树构建 & 勾选逻辑 ==================== */

        buildTree(files) {
            const root = { name: '', path: '', isDir: true, children: [] };
            const nodeMap = new Map();
            nodeMap.set('', root);

            (files || []).forEach(f => {
                if (!f || !f.path) return;
                const parts = String(f.path).split('/').filter(Boolean);
                let accumulated = '';
                let parent = root;
                parts.forEach((part, idx) => {
                    const isFile = idx === parts.length - 1;
                    accumulated += (idx > 0 ? '/' : '') + part;
                    let node = nodeMap.get(accumulated);
                    if (!node) {
                        node = {
                            name: part,
                            path: accumulated,
                            isDir: !isFile,
                            size: isFile ? (f.size || 0) : 0,
                            children: []
                        };
                        parent.children.push(node);
                        nodeMap.set(accumulated, node);
                    }
                    if (isFile) {
                        node.size = f.size || 0;
                        node.isDir = false;
                    }
                    parent = node;
                });
            });

            const sortChildren = (node) => {
                if (!node.children) return;
                node.children.sort((a, b) => {
                    if (a.isDir !== b.isDir) return a.isDir ? -1 : 1;
                    return String(a.name).localeCompare(String(b.name));
                });
                node.children.forEach(sortChildren);
            };
            sortChildren(root);

            // 默认展开所有目录
            const ex = {};
            const walkAll = (node) => {
                if (node.isDir && node.path) ex[node.path] = true;
                if (node.children) node.children.forEach(walkAll);
            };
            walkAll(root);

            this.expanded = ex;
            this.treeRoot = root;
        },

        toggleExpand(row) {
            if (!row || !row.isDir) return;
            this.expanded[row.path] = !this.expanded[row.path];
        },

        collectFilePaths(node) {
            const result = [];
            const walk = (n) => {
                if (!n) return;
                if (!n.isDir) {
                    result.push(n.path);
                } else if (n.children) {
                    n.children.forEach(walk);
                }
            };
            walk(node);
            return result;
        },

        getDirFileCount(node) {
            return this.collectFilePaths(node).length;
        },

        getDirSelectedCount(node) {
            const paths = this.collectFilePaths(node);
            let cnt = 0;
            for (let i = 0; i < paths.length; i++) {
                if (this.selectedPaths.indexOf(paths[i]) >= 0) cnt++;
            }
            return cnt;
        },

        isDirAllSelected(node) {
            const paths = this.collectFilePaths(node);
            if (paths.length === 0) return false;
            for (let i = 0; i < paths.length; i++) {
                if (this.selectedPaths.indexOf(paths[i]) < 0) return false;
            }
            return true;
        },

        toggleFile(path) {
            const idx = this.selectedPaths.indexOf(path);
            if (idx >= 0) {
                this.selectedPaths.splice(idx, 1);
            } else {
                this.selectedPaths.push(path);
            }
        },

        toggleDir(row) {
            const paths = this.collectFilePaths(row);
            if (paths.length === 0) return;
            const allSelected = this.isDirAllSelected(row);
            if (allSelected) {
                this.selectedPaths = this.selectedPaths.filter(p => paths.indexOf(p) < 0);
            } else {
                const set = new Set(this.selectedPaths);
                paths.forEach(p => set.add(p));
                this.selectedPaths = Array.from(set);
            }
        },

        selectAllFiles() {
            if (!this.parseResult) return;
            this.selectedPaths = (this.parseResult.files || []).map(f => f.path);
        },

        clearAllFiles() {
            this.selectedPaths = [];
        },

        /* ==================== 解析 & 导入 ==================== */

        async handleParse() {
            if (!this.inputContent.trim()) {
                Message.warning('请先粘贴代码');
                return;
            }
            this.parsing = true;
            this.parseResult = null;
            this.importLogs = [];
            this.treeRoot = null;
            this.selectedPaths = [];
            try {
                const res = await analysisApi.parseImport(this.inputContent);
                if (res.error) {
                    Message.error(res.error);
                } else {
                    this.parseResult = res;
                    if (res.total === 0) {
                        Message.warning('未找到任何有效文件分隔符');
                    } else {
                        // ★ 构建目录树并默认全选
                        this.buildTree(res.files || []);
                        this.selectedPaths = (res.files || []).map(f => f.path);
                    }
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
            if (this.selectedPaths.length === 0) {
                Message.warning('请至少勾选一个文件');
                return;
            }
            this.importing = true;
            this.importLogs = [];
            try {
                const res = await analysisApi.executeImport({
                    targetRoot: this.targetRoot,
                    conflictStrategy: this.conflictStrategy,
                    content: this.inputContent,
                    // ★ 只导入勾选的文件
                    selectedPaths: this.selectedPaths.slice()
                });
                this.importLogs = res.logs || [];
                const skipped = res.skipped || 0;
                Message.success(
                    `导入完成：成功 ${res.success} 个，失败 ${res.failed} 个` +
                    (skipped > 0 ? `，未勾选跳过 ${skipped} 个` : '')
                );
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
            this.treeRoot = null;
            this.selectedPaths = [];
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
        <aside class="import-tree-side">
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

            <!-- ★ 解析结果 → 目录树 + 多选 -->
            <div class="face-card" v-if="parseResult">
                <div class="face-card-title">
                    📄 文件目录
                    <span style="font-size:11px;font-weight:400;color:#94a3b8;">
                        已选 <b style="color:#0066ff;">{{ selectedPaths.length }}</b>
                        / {{ parseResult.total }} 个，共 {{ formatSize(parseResult.totalSize) }}
                    </span>
                    <span style="margin-left:auto;display:flex;gap:6px;">
                        <button class="face-btn" @click="selectAllFiles" :disabled="parsing">全选</button>
                        <button class="face-btn" @click="clearAllFiles" :disabled="parsing">清空</button>
                    </span>
                </div>
                <div class="import-tree">
                    <div v-for="row in flatTreeRows" :key="row.path"
                         class="import-tree-row"
                         :style="{paddingLeft: (row.depth * 18 + 8) + 'px'}">
                        <span class="tree-toggle" @click="toggleExpand(row)">
                            {{ row.isDir ? (expanded[row.path] ? '▼' : '▶') : '' }}
                        </span>
                        <input v-if="row.isDir" type="checkbox"
                               :checked="isDirAllSelected(row)"
                               @change="toggleDir(row)" />
                        <input v-else type="checkbox"
                               :checked="selectedPaths.indexOf(row.path) >= 0"
                               @change="toggleFile(row.path)" />
                        <span class="tree-icon">{{ row.isDir ? (expanded[row.path] ? '📂' : '📁') : '📄' }}</span>
                        <span class="tree-name">{{ row.name }}</span>
                        <span v-if="row.isDir" class="tree-stat">
                            ({{ getDirSelectedCount(row) }}/{{ getDirFileCount(row) }})
                        </span>
                        <span v-else class="tree-size">{{ formatSize(row.size) }}</span>
                    </div>
                </div>
            </div>

            <!-- 执行导入 -->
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
                        {{ importing ? '⏳ 导入中...' : '🚀 执行导入（仅选中 ' + selectedPaths.length + ' 个）' }}
                    </button>
                </div>
            </div>

            <!-- 导入日志 -->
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
    .import-tree-side { width: 280px; flex-shrink: 0; min-height: 550px;
        background: rgba(255,255,255,.85); border: 1px solid rgba(0,102,255,.18);
        border-radius: 18px; backdrop-filter: blur(16px); overflow: hidden;
        display: flex; flex-direction: column; }
    .import-main { flex: 1; min-width: 0; min-height: 0;
        display: flex; flex-direction: column; gap: 12px; overflow-y: auto; padding-right: 4px; }
    .import-textarea { width: 100%; height: 220px; padding: 12px;
        border: 1px solid rgba(0,102,255,.3); border-radius: 12px;
        font-family: 'JetBrains Mono', monospace; font-size: 13px; line-height: 1.5;
        resize: vertical; outline: none; transition: 0.15s; }
    .import-textarea:focus { border-color: #0066ff; box-shadow: 0 0 0 3px rgba(0,102,255,.1); }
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

    /* ★ 新增：目录树样式 */
    .import-tree {
        margin-top: 8px;
        border: 1px solid rgba(0, 102, 255, 0.18);
        border-radius: 12px;
        background: #fff;
        max-height: 360px;
        overflow-y: auto;
        font-family: 'JetBrains Mono', monospace;
        font-size: 13px;
    }
    .import-tree-row {
        display: flex;
        align-items: center;
        gap: 6px;
        padding: 4px 8px;
        border-bottom: 1px solid #f1f5f9;
    }
    .import-tree-row:last-child { border-bottom: none; }
    .import-tree-row:hover { background: rgba(0, 102, 255, 0.05); }
    .tree-toggle {
        width: 14px;
        text-align: center;
        cursor: pointer;
        color: #94a3b8;
        font-size: 10px;
        user-select: none;
        flex-shrink: 0;
    }
    .tree-icon { font-size: 14px; flex-shrink: 0; }
    .tree-name {
        flex: 1;
        overflow: hidden;
        text-overflow: ellipsis;
        white-space: nowrap;
        color: #1e293b;
    }
    .tree-size { color: #64748b; font-size: 11.5px; flex-shrink: 0; }
    .tree-stat { color: #0066ff; font-size: 11.5px; font-weight: 500; flex-shrink: 0; }
    .import-tree input[type="checkbox"] {
        width: 14px; height: 14px; accent-color: #0066ff; cursor: pointer; flex-shrink: 0;
    }
    `
};