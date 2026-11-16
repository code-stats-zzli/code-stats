import { IdeProjectTree } from './IdeProjectTree.js';
import { IdeImportDialog } from './IdeImportDialog.js';
import { DirectoryTree } from '../DirectoryTree.js';

/**
 * 侧栏：增加从服务器目录选择项目的功能
 */
export const IdeSidebar = {
    name: 'ide-sidebar',
    components: {
        'ide-project-tree': IdeProjectTree,
        'ide-import-dialog': IdeImportDialog,
        'directory-tree': DirectoryTree
    },
    props: {
        project:  { type: String, default: '' },
        projects: { type: Array,  default: () => [] }
    },
    data() {
        return { 
            showImport: false,
            showDirPicker: false 
        };
    },
    methods: {
        onProjectChange(e) { this.$emit('project-change', e.target.value); },
        onFileSelect(node) {
            if (node && !node.directory) this.$emit('file-select', node);
        },
        openImport() { this.showImport = true; },
        closeImport() { this.showImport = false; },
        onImported() {
            this.showImport = false;
            this.$emit('refresh-tree');
        },
        onDirPicked(node) {
            if (node && node.directory) {
                this.$emit('project-change', node.path);
                this.showDirPicker = false;
            }
        }
    },
    template: `
        <aside class="ide-sidebar">
            <div class="ide-sidebar-header">
                <select class="ide-project-select" @change="onProjectChange">
                    <option v-for="p in projects" :key="p.path" :value="p.path"
                            :selected="p.path === project">{{ p.name }}</option>
                </select>
                <button class="ide-icon-btn" @click="$emit('refresh-projects')" title="刷新项目列表">⟳</button>
                <button class="ide-icon-btn" @click="showDirPicker = true" title="浏览服务器目录">📂</button>
                <button class="ide-icon-btn" @click="openImport" title="导入代码">📥</button>
            </div>
            <div class="ide-sidebar-body">
                <ide-project-tree :root-path="project"
                                  @select="onFileSelect"></ide-project-tree>
            </div>
            
            <!-- 导入弹窗 -->
            <ide-import-dialog v-if="showImport"
                                :target-root="project"
                                @close="closeImport"
                                @imported="onImported"></ide-import-dialog>

            <!-- 服务器目录选择弹窗 -->
            <div v-if="showDirPicker" class="ide-modal-mask" @click.self="showDirPicker=false">
                <div class="ide-modal-dialog" style="width:520px; height:450px;">
                    <div class="ide-modal-head">
                        <span>📂 选择项目根目录</span>
                        <button class="ide-modal-close" @click="showDirPicker=false">✕</button>
                    </div>
                    <div style="flex:1; overflow:hidden;">
                        <directory-tree root-path="" @select="onDirPicked"></directory-tree>
                    </div>
                </div>
            </div>
        </aside>
    `,
    style: `
        .ide-sidebar{width:300px;flex-shrink:0;display:flex;flex-direction:column;
            background:rgba(255,255,255,.86);border:1px solid rgba(0,102,255,.18);
            border-radius:16px;backdrop-filter:blur(16px);overflow:hidden}
        .ide-sidebar-header{display:flex;align-items:center;gap:6px;
            padding:10px 12px;border-bottom:1px solid rgba(0,102,255,.12);
            flex-shrink:0}
        .ide-project-select{flex:1;padding:6px 10px;border:1px solid rgba(0,102,255,.3);
            border-radius:8px;background:#fff;font-family:inherit;
            font-size:12.5px;outline:none;min-width:0}
        .ide-icon-btn{background:rgba(0,102,255,.06);border:1px solid rgba(0,102,255,.2);
            border-radius:8px;cursor:pointer;font-size:13px;padding:4px 8px;
            color:#0066ff;flex-shrink:0}
        .ide-icon-btn:hover{background:rgba(0,102,255,.14)}
        .ide-sidebar-body{flex:1;min-height:0;overflow:hidden}
        
        /* 复用弹窗样式 */
        .ide-modal-mask{position:fixed;inset:0;background:rgba(15,23,42,.45);
            z-index:9998;display:flex;align-items:center;justify-content:center;
            backdrop-filter:blur(2px)}
        .ide-modal-dialog{background:#fff;border-radius:16px;box-shadow:0 20px 60px rgba(0,0,0,.25);
            display:flex;flex-direction:column;overflow:hidden}
        .ide-modal-head{display:flex;justify-content:space-between;align-items:center;
            padding:12px 18px;border-bottom:1px solid rgba(0,102,255,.15);
            font-size:14px;font-weight:600;color:#0066ff}
        .ide-modal-close{background:transparent;border:none;cursor:pointer;
            font-size:16px;color:#94a3b8}
    `
};

