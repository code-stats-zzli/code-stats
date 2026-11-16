import { IdeProjectTree } from './IdeProjectTree.js';
import { IdeImportDialog } from './IdeImportDialog.js';

/**
 * 侧栏：仅保留「项目选择 + 导入 + 目录树」，
 * 运行配置与 JDK/Maven 配置已提升到 IDE 顶栏（LocalIdePanel 中）。
 */
export const IdeSidebar = {
    name: 'ide-sidebar',
    components: {
        'ide-project-tree': IdeProjectTree,
        'ide-import-dialog': IdeImportDialog
    },
    props: {
        project:  { type: String, default: '' },
        projects: { type: Array,  default: () => [] }
    },
    data() {
        return { showImport: false };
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
        }
    },
    template: `
        <aside class="ide-sidebar">
            <div class="ide-sidebar-header">
                <select class="ide-project-select" @change="onProjectChange">
                    <option v-for="p in projects" :key="p.path" :value="p.path"
                            :selected="p.path === project">{{ p.name }}</option>
                </select>
                <button class="ide-icon-btn" @click="$emit('refresh-projects')" title="刷新项目">⟳</button>
                <button class="ide-icon-btn" @click="openImport" title="导入代码">📥</button>
            </div>
            <div class="ide-sidebar-body">
                <ide-project-tree :root-path="project"
                                  @select="onFileSelect"></ide-project-tree>
            </div>
            <ide-import-dialog v-if="showImport"
                                :target-root="project"
                                @close="closeImport"
                                @imported="onImported"></ide-import-dialog>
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
    `
};

