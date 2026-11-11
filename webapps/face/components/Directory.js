import { apiUrl } from '../api.js';

export const Directory = {
    template: `
        <div class="card">
            <h2 style="margin-bottom:16px; color:#0066ff;">📁 目录管理</h2>
            <div style="display:flex; gap:16px; height:520px;">
                <div style="width:260px; overflow-y:auto; border-right:1px solid #e2e8f0; padding-right:12px;">
                    <div v-for="(item, i) in tree" :key="i" style="padding:6px 10px; cursor:pointer; border-radius:6px;" @click="navigate(item)">
                        <span>{{item.type === 'directory' ? '📁' : '📄'}}</span>
                        <span style="margin-left:6px;">{{item.name}}</span>
                    </div>
                </div>
                <div style="flex:1; display:flex; flex-direction:column;">
                    <div style="display:flex; gap:8px; margin-bottom:12px;">
                        <ui-button size="small" @click="newFolder">📁 新建目录</ui-button>
                        <ui-button size="small" @click="reload">🔄 刷新</ui-button>
                    </div>
                    <div style="font-size:12px; color:#64748b; margin-bottom:8px; font-family:monospace;">当前：/{{currentPath}}</div>
                    <div style="flex:1; overflow-y:auto;">
                        <ui-table :columns="columns" :data="files"></ui-table>
                    </div>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            rootType: 'local', currentPath: '', tree: [], files: [],
            columns: [
                { title: '名称', prop: 'name' },
                { title: '类型', prop: 'typeLabel' },
                { title: '大小', prop: 'sizeLabel' },
                { title: '修改时间', prop: 'modified' }
            ]
        };
    },
    methods: {
        async reload() {
            try {
                const r = await fetch(apiUrl(`/files/api/tree?rootType=${this.rootType}&path=&withChildren=true`));
                const root = await r.json();
                this.tree = root.children || [root];
                await this.loadFiles();
            } catch (e) { Message.error(e.message); }
        },
        async loadFiles() {
            try {
                const r = await fetch(apiUrl(`/files/api/list?rootType=${this.rootType}&path=${encodeURIComponent(this.currentPath)}`));
                const list = await r.json();
                this.files = list.map(f => ({
                    ...f, typeLabel: f.type === 'directory' ? '目录' : '文件',
                    sizeLabel: f.type === 'file' ? this.fmtSize(f.size) : '-'
                }));
            } catch (e) { Message.error(e.message); }
        },
        navigate(item) {
            if (item.type === 'directory') { this.currentPath = item.path || item.name; this.loadFiles(); }
        },
        async newFolder() {
            const name = prompt('新目录名');
            if (!name) return;
            try {
                await fetch(apiUrl('/files/api/mkdir'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ rootType: this.rootType, parentPath: this.currentPath, name }) });
                Message.success('创建成功'); this.reload();
            } catch (e) { Message.error(e.message); }
        },
        fmtSize(b) {
            if (b < 1024) return b + ' B';
            if (b < 1048576) return (b / 1024).toFixed(1) + ' KB';
            return (b / 1048576).toFixed(1) + ' MB';
        }
    },
    mounted() { this.reload(); }
};