/**
 * 资源管理：左侧类型列表 + 右侧资源网格
 * 复用 ui-file-grid / ui-drop-zone
 */
import { get, post, postForm, apiUrl } from '../utils/http.js';
import { humanSize } from '../utils/index.js';
import { PageHeader } from './_PageHeader.js';

export const Files = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="🎨 资源管理" sub="项目根目录 ./resources">
                <button class="cs-btn" @click="refreshAll">🔄 刷新</button>
                <button class="cs-btn primary" @click="openUpload">📤 上传</button>
            </page-header>

            <div class="cs-page-body" style="flex-direction:row;gap:16px">
                <!-- 左侧类型 -->
                <aside class="cs-panel" style="width:220px;flex-shrink:0;overflow:auto">
                    <div v-for="(label, key) in types" :key="key"
                         class="files-type-item"
                         :class="{active: currentType === key}"
                         @click="switchType(key)">
                        <span>{{typeIcon(key)}}</span>
                        <span style="flex:1">{{label}}</span>
                        <span class="files-count">{{counts[key] || 0}}</span>
                    </div>
                    <div v-if="!Object.keys(types).length" class="cs-empty">加载中...</div>
                </aside>

                <!-- 右侧网格 -->
                <main class="cs-panel" style="flex:1;min-width:0;overflow:auto;padding:16px">
                    <div class="files-breadcrumb">
                        <span class="files-crumb" @click="navigate('')">
                            {{typeIcon(currentType)}} {{types[currentType] || currentType}}
                        </span>
                        <template v-for="(p, i) in subPathParts" :key="i">
                            <span class="files-crumb-sep">/</span>
                            <span class="files-crumb" @click="navigate(subPathParts.slice(0, i+1).join('/'))">{{p}}</span>
                        </template>
                    </div>

                    <div v-if="loading" class="cs-loading">加载中...</div>
                    <ui-file-grid v-else
                                  :items="fileItems"
                                  @open="onOpen"
                                  @download="onDownload"
                                  @delete="onDelete"></ui-file-grid>

                    <ui-drop-zone v-if="showUpload" accept="*" :multiple="true"
                                  hint="选择文件或拖拽到此处上传"
                                  style="margin-top:16px"
                                  @change="doUpload"></ui-drop-zone>
                </main>
            </div>
        </div>
    `,
    data() {
        return {
            types: {},
            counts: {},
            currentType: 'images',
            subPath: '',
            loading: false,
            fileItems: [],
            showUpload: false
        };
    },
    computed: {
        subPathParts() { return this.subPath ? this.subPath.split('/') : []; }
    },
    methods: {
        typeIcon(t) {
            return { images:'🖼️', pages:'📄', sql:'🗃️', attachments:'📎',
                     drivers:'🔌', deploy:'🚀', api:'📡', others:'📦' }[t] || '📦';
        },
        async loadTypes() {
            try {
                const [types, counts] = await Promise.all([
                    get('/files/api/resources/types'),
                    get('/files/api/resources/count')
                ]);
                this.types = types || {};
                this.counts = counts || {};
                const first = Object.keys(this.types)[0];
                if (first && !this.currentType) this.switchType(first);
                else this.loadList();
            } catch (e) {
                console.warn('[Files] 加载类型失败', e);
            }
        },
        switchType(t) {
            this.currentType = t;
            this.subPath = '';
            this.loadList();
        },
        navigate(p) { this.subPath = p; this.loadList(); },
        async loadList() {
            this.loading = true;
            try {
                const list = await get('/files/api/resources/list', {
                    type: this.currentType, path: this.subPath
                });
                this.fileItems = (Array.isArray(list) ? list : []).map(it => ({
                    name: it.displayName || it.name,
                    isDirectory: !!it.isDirectory,
                    size: it.size || 0,
                    modified: it.modified || '',
                    meta: it.isDirectory ? '目录' : humanSize(it.size),
                    thumb: this.currentType === 'images' && !it.isDirectory
                        ? apiUrl(`/files/api/resources/preview?type=${this.currentType}&path=${encodeURIComponent(it.fullRelPath || it.name)}&t=${Date.now()}`)
                        : '',
                    raw: it
                }));
            } catch (e) {
                this.fileItems = [];
            } finally { this.loading = false; }
        },
        onOpen(item) {
            if (item.isDirectory) {
                const full = item.raw.fullRelPath || item.name;
                this.navigate(this.subPath ? this.subPath + '/' + item.name : full);
            } else {
                window.open(apiUrl(`/files/api/resources/preview?type=${this.currentType}&path=${encodeURIComponent(item.raw.fullRelPath || item.name)}`), '_blank');
            }
        },
        onDownload(item) {
            window.open(apiUrl(`/files/api/resources/download?type=${this.currentType}&path=${encodeURIComponent(item.raw.fullRelPath || item.name)}`), '_blank');
        },
        async onDelete(item) {
            if (!confirm('确定删除 ' + item.name + ' ？')) return;
            try {
                await post('/files/api/resources/delete', {
                    type: this.currentType,
                    path: item.raw.fullRelPath || item.name
                });
                await this.loadList();
            } catch (e) { alert('删除失败：' + e.message); }
        },
        openUpload() { this.showUpload = !this.showUpload; },
        async doUpload(files) {
            for (const file of files) {
                try {
                    const fd = new FormData();
                    fd.append('file', file);
                    fd.append('type', this.currentType);
                    fd.append('path', this.subPath);
                    await postForm('/files/api/resources/upload', fd);
                } catch (e) { console.warn('[Files] 上传失败', file.name, e); }
            }
            this.showUpload = false;
            await this.loadList();
            await this.loadTypes();
        },
        refreshAll() { this.loadTypes(); this.loadList(); }
    },
    mounted() { this.loadTypes(); },
    style: `
    .files-type-item{display:flex;align-items:center;gap:10px;padding:10px 14px;border-radius:12px;cursor:pointer;font-size:13px;margin-bottom:2px}
    .files-type-item:hover{background:rgba(0,102,255,.08)}
    .files-type-item.active{background:var(--cs-accent);color:#fff}
    .files-count{background:rgba(0,0,0,.15);padding:1px 8px;border-radius:10px;font-size:11px}
    .files-type-item.active .files-count{background:rgba(255,255,255,.3)}
    .files-breadcrumb{display:flex;align-items:center;gap:2px;margin-bottom:12px;font-size:12px;flex-wrap:wrap}
    .files-crumb{padding:2px 8px;border-radius:8px;color:var(--cs-accent);cursor:pointer;font-family:var(--cs-font-mono)}
    .files-crumb:hover{background:rgba(0,102,255,.1)}
    .files-crumb-sep{color:#94a3b8}
    `
};