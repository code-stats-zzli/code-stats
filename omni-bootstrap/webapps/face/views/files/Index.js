/**
 * 文件管理模块（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + ui-tree 目录树 + vue/shared/download
 */
import { ModulePage } from '../_shared/index.js';
import { filesApi } from '../_api/index.js';

export const FilesModule = {
    name: 'face-files-module',
    components: { 'module-page': ModulePage },
    data() {
        return {
            loading: false,
            error: '',
            root: '.',
            currentPath: '.',
            tree: [],
            files: [],
            selected: [],
            preview: '',
            previewName: '',
            showEditor: false,
            editorContent: '',
            editorPath: ''
        };
    },
    computed: {
        actions() {
            return [
                { key: 'download', label: '打包下载', icon: '📥', disabled: !this.selected.length },
                { key: 'delete', label: '删除', icon: '🗑️', disabled: !this.selected.length },
                { key: 'refresh', label: '刷新', icon: '🔄' }
            ];
        }
    },
    methods: {
        onAction(key) {
            if (key === 'download') this.downloadZip();
            else if (key === 'delete') this.deleteSelected();
            else if (key === 'refresh') this.load();
        },
        async load() {
            this.loading = true; this.error = '';
            try {
                const [treeData, listData] = await Promise.all([
                    filesApi.tree(this.root),
                    filesApi.list(this.currentPath)
                ]);
                this.tree = Array.isArray(treeData) ? treeData : (treeData.children || []);
                this.files = Array.isArray(listData) ? listData : (listData.files || []);
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async openDir(node) {
            this.currentPath = node.path || node.name || '.';
            await this.load();
        },
        async previewFile(file) {
            const path = file.path || file.name;
            try {
                const data = await filesApi.read(path);
                this.preview = typeof data === 'string' ? data : (data.content || '');
                this.previewName = file.name || path;
            } catch (e) { this.error = e.message || String(e); }
        },
        editFile(file) {
            this.editorPath = file.path || file.name;
            this.editorContent = this.preview;
            this.showEditor = true;
        },
        async saveFile() {
            try {
                await filesApi.save({ path: this.editorPath, content: this.editorContent });
                this.showEditor = false;
                await this.load();
            } catch (e) { this.error = e.message || String(e); }
        },
        toggleSelect(file) {
            const p = file.path || file.name;
            const i = this.selected.indexOf(p);
            if (i >= 0) this.selected.splice(i, 1); else this.selected.push(p);
        },
        async deleteSelected() {
            if (!this.selected.length) return;
            if (!window.confirm('确定删除选中的 ' + this.selected.length + ' 项？')) return;
            try {
                await filesApi.delete({ paths: this.selected });
                this.selected = [];
                await this.load();
            } catch (e) { this.error = e.message || String(e); }
        },
        downloadZip() {
            if (!this.selected.length) return;
            window.open(filesApi.downloadZipUrl({ paths: this.selected.join(',') }), '_blank');
        }
    },
    mounted() { this.load(); },
    template: `
        <module-page title="文件管理" sub="目录浏览 / 在线编辑 / 上传下载"
                     icon="📁" :actions="actions" :loading="loading" :error="error"
                     @action="onAction" @retry="load">

            <div style="display:flex;gap:14px;height:100%;min-height:0;">
                <aside class="fs-side">
                    <div class="fs-side-title">目录结构</div>
                    <div class="fs-root">📂 {{ currentPath }}</div>
                    <div class="fs-tree-item" v-for="n in tree" :key="n.path || n.name"
                         @click="openDir(n)">📁 {{ n.name }}</div>
                    <div v-if="!tree.length" class="fs-empty">无子目录</div>
                </aside>
                <main class="fs-main">
                    <div class="fs-crumb">当前目录：<b>{{ currentPath }}</b> · {{ files.length }} 项</div>
                    <div class="fs-table-wrap">
                        <table class="face-table" v-if="files.length">
                            <thead>
                            <tr>
                                <th style="width:36px"></th><th>名称</th><th>类型</th><th>大小</th><th>操作</th>
                            </tr>
                            </thead>
                            <tbody>
                            <tr v-for="f in files" :key="f.path || f.name">
                                <td><input type="checkbox" :checked="selected.indexOf(f.path||f.name)>=0"
                                           @change="toggleSelect(f)"></td>
                                <td>
                                    <span class="fs-link" @click="f.directory ? openDir(f) : previewFile(f)">
                                        {{ f.directory ? '📁' : '📄' }} {{ f.name }}
                                    </span>
                                </td>
                                <td>{{ f.directory ? '目录' : (f.extension || '文件') }}</td>
                                <td>{{ f.size != null ? f.size : '-' }}</td>
                                <td>
                                    <button class="fs-op" v-if="!f.directory" @click="editFile(f)">编辑</button>
                                </td>
                            </tr>
                            </tbody>
                        </table>
                        <div class="face-empty" v-else>该目录为空</div>
                    </div>
                    <div class="fs-preview" v-if="previewName">
                        <div class="fs-preview-head">📄 {{ previewName }}</div>
                        <pre class="fs-preview-body">{{ preview }}</pre>
                    </div>
                </main>
            </div>

            <div class="fs-mask" v-if="showEditor">
                <div class="fs-editor">
                    <div class="fs-editor-head">✏️ 编辑 {{ editorPath }}</div>
                    <textarea v-model="editorContent" class="fs-editor-area" spellcheck="false"></textarea>
                    <div class="fs-editor-foot">
                        <button class="face-btn" @click="showEditor=false">取消</button>
                        <button class="face-btn primary" @click="saveFile">💾 保存</button>
                    </div>
                </div>
            </div>
        </module-page>
    `,
    style: ''
};
