/**
 * 磁盘管理（SimpleVue 组件版）
 *
 * 从 codestats 原版 webapps/demo/diskmanager 完整移植：
 *  - 磁盘卷列表 + 空间使用率（/diskmanager/api/volumes）
 *  - 文件搜索（/diskmanager/api/search?rootType=&keyword=&ext=&limit=）
 *  - 大文件/垃圾/分类扫描（/diskmanager/api/scan）
 *  - 批量下载（/diskmanager/api/download）、删除到回收站、回收站管理
 */
import { get, post, apiUrl } from '../../../vue/shared/http.js';

const API = '/diskmanager/api';

function fmtSize(bytes) {
    if (bytes == null) return '-';
    const n = Number(bytes);
    if (!isFinite(n)) return '-';
    const units = ['B', 'KB', 'MB', 'GB', 'TB'];
    let i = 0, v = n;
    while (v >= 1024 && i < units.length - 1) { v /= 1024; i++; }
    return v.toFixed(i === 0 ? 0 : 2) + ' ' + units[i];
}

function fmtTime(ts) {
    if (!ts) return '-';
    const d = new Date(Number(ts));
    if (isNaN(d.getTime())) return '-';
    const p = n => String(n).padStart(2, '0');
    return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()) + ' ' + p(d.getHours()) + ':' + p(d.getMinutes());
}

export const DiskManagerModule = {
    name: 'diskmanager-module',

    data() {
        return {
            view: 'search',
            volumes: [],
            selectedRoot: '',
            keyword: '',
            ext: '',
            nameOnly: true,
            limit: 200,
            files: [],
            searched: false,
            searching: false,
            largeThreshold: 100,
            scanGarbage: true,
            scanCategory: true,
            scanLarge: true,
            report: null,
            scanning: false,
            selected: {},
            trash: [],
            error: ''
        };
    },

    computed: {
        selectedPaths() { return Object.keys(this.selected).filter(k => this.selected[k]); },
        selectedCount() { return this.selectedPaths.length; }
    },

    mounted() { this.loadVolumes(); },

    methods: {
        async loadVolumes() {
            this.error = '';
            try {
                const res = await get(API + '/volumes');
                if (res && Array.isArray(res.volumes)) {
                    this.volumes = res.volumes;
                    if (!this.selectedRoot && res.volumes.length) this.selectedRoot = res.volumes[0].rootType;
                } else if (Array.isArray(res)) {
                    this.volumes = res;
                    if (!this.selectedRoot && res.length) this.selectedRoot = res[0].rootType;
                }
            } catch (e) {
                this.error = '加载磁盘列表失败：' + (e.message || e);
            }
        },

        currentDisk() {
            return this.volumes.find(v => v.rootType === this.selectedRoot) || null;
        },

        usageColor(pct) {
            if (pct >= 90) return '#f87171';
            if (pct >= 70) return '#fbbf24';
            return '#4ade80';
        },

        fmtSize, fmtTime,

        toggleSelect(path) { this.selected[path] = !this.selected[path]; },
        selectAll(on) {
            const s = {};
            if (on) (this.files || []).forEach(f => { s[f.path] = true; });
            this.selected = s;
        },

        async doSearch() {
            if (!this.selectedRoot) { this.error = '请选择磁盘'; return; }
            this.searching = true;
            this.searched = true;
            this.error = '';
            this.files = [];
            try {
                const params = {
                    rootType: this.selectedRoot,
                    keyword: this.keyword || '',
                    ext: this.ext || '',
                    nameOnly: this.nameOnly ? 'true' : 'false',
                    limit: Number(this.limit) || 200
                };
                const res = await get(API + '/search', params);
                if (res && res.success) this.files = res.files || [];
                else this.error = (res && res.error) || '搜索失败';
            } catch (e) {
                this.error = '搜索失败：' + (e.message || e);
            } finally {
                this.searching = false;
            }
        },

        async doScan() {
            if (!this.selectedRoot) { this.error = '请选择磁盘'; return; }
            this.scanning = true;
            this.error = '';
            this.report = null;
            try {
                const res = await post(API + '/scan', {
                    rootType: this.selectedRoot,
                    path: this.currentDisk() ? this.currentDisk().name : '',
                    largeThreshold: Number(this.largeThreshold) || 100,
                    scanLarge: this.scanLarge,
                    scanGarbage: this.scanGarbage,
                    scanCategory: this.scanCategory
                });
                if (res && res.success) this.report = res.report;
                else this.error = (res && res.error) || '扫描失败';
            } catch (e) {
                this.error = '扫描失败：' + (e.message || e);
            } finally {
                this.scanning = false;
            }
        },

        async doDownload() {
            if (!this.selectedCount) { this.error = '请先选择文件'; return; }
            try {
                const res = await fetch(apiUrl(API + '/download'), {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json; charset=UTF-8' },
                    body: JSON.stringify({ paths: this.selectedPaths })
                });
                if (!res.ok) throw new Error('HTTP ' + res.status);
                const blob = await res.blob();
                const a = document.createElement('a');
                a.href = URL.createObjectURL(blob);
                a.download = 'files.zip';
                document.body.appendChild(a);
                a.click();
                document.body.removeChild(a);
                URL.revokeObjectURL(a.href);
            } catch (e) {
                this.error = '下载失败：' + (e.message || e);
            }
        },

        async doDelete() {
            if (!this.selectedCount) { this.error = '请先选择文件'; return; }
            if (!window.confirm('确定删除选中的 ' + this.selectedCount + ' 个文件？（可在回收站恢复）')) return;
            try {
                const res = await post(API + '/delete', { paths: this.selectedPaths });
                if (res && res.success) {
                    this.selected = {};
                    this.files = this.files.filter(f => !this.selectedPaths.includes(f.path));
                    if (this.view === 'trash') this.loadTrash();
                    if (this.searched) this.doSearch();
                } else this.error = (res && res.error) || '删除失败';
            } catch (e) {
                this.error = '删除失败：' + (e.message || e);
            }
        },

        async loadTrash() {
            try {
                const res = await get(API + '/trash');
                if (res && res.success) this.trash = res.batches || [];
            } catch (e) {
                this.error = '加载回收站失败：' + (e.message || e);
            }
        },

        switchView(v) {
            this.view = v;
            if (v === 'trash') this.loadTrash();
        },

        scanSection(report, key) {
            if (!report) return [];
            const v = report[key];
            if (Array.isArray(v)) return v;
            if (v && Array.isArray(v.files)) return v.files;
            return [];
        }
    },

    template: `
        <div class="dm-page">
            <div class="dm-toolbar">
                <div class="dm-tabs">
                    <button class="dm-tab" :class="{active:view==='search'}" @click="switchView('search')">文件检索</button>
                    <button class="dm-tab" :class="{active:view==='scan'}" @click="switchView('scan')">空间扫描</button>
                    <button class="dm-tab" :class="{active:view==='trash'}" @click="switchView('trash')">回收站</button>
                </div>
                <div class="dm-toolbar-right">
                    <button class="face-btn xs" @click="loadVolumes">刷新磁盘</button>
                    <button class="face-btn xs" :disabled="!selectedCount" @click="doDownload">下载({{selectedCount}})</button>
                    <button class="face-btn xs danger" :disabled="!selectedCount" @click="doDelete">删除({{selectedCount}})</button>
                </div>
            </div>

            <div class="dm-disks">
                <div class="dm-disk" v-for="v in volumes" :key="v.rootType" :class="{active:selectedRoot===v.rootType}" @click="selectedRoot=v.rootType">
                    <div class="dm-disk-name">{{ v.displayName || v.name }}</div>
                    <div class="dm-disk-usage">{{ fmtSize(v.usedSpace) }} / {{ fmtSize(v.totalSpace) }} ({{ Number(v.usagePercent||0).toFixed(1) }}%)</div>
                    <div class="dm-disk-bar"><div class="dm-disk-fill" :style="{width:(v.usagePercent||0)+'%', background:usageColor(v.usagePercent||0)}"></div></div>
                </div>
            </div>

            <div class="dm-error" v-if="error">{{ error }}</div>

            <!-- 文件检索 -->
            <div class="dm-view" v-if="view==='search'">
                <div class="dm-search-bar">
                    <input v-model="keyword" @keyup.enter="doSearch" placeholder="文件名关键词...">
                    <input v-model="ext" @keyup.enter="doSearch" placeholder="扩展名(如 java)" class="dm-ext">
                    <label class="dm-chk"><input type="checkbox" v-model="nameOnly"> 仅文件名</label>
                    <select v-model.number="limit"><option :value="100">100</option><option :value="200">200</option><option :value="500">500</option><option :value="1000">1000</option></select>
                    <button class="face-btn xs primary" :disabled="searching" @click="doSearch">{{ searching?'搜索中...':'搜索' }}</button>
                </div>
                <div class="dm-table" v-if="files.length">
                    <div class="dm-tr dm-th">
                        <span><input type="checkbox" @change="selectAll($event.target.checked)"></span>
                        <span>文件名</span><span>路径</span><span>大小</span><span>分类</span><span>修改时间</span>
                    </div>
                    <div class="dm-tr" v-for="(f,i) in files" :key="f.path+i">
                        <span><input type="checkbox" :checked="!!selected[f.path]" @change="toggleSelect(f.path)"></span>
                        <span class="dm-name">{{ f.name }}</span>
                        <span class="dm-path" :title="f.path">{{ f.path }}</span>
                        <span>{{ fmtSize(f.size) }}</span>
                        <span>{{ f.category || f.ext }}</span>
                        <span>{{ fmtTime(f.modified) }}</span>
                    </div>
                </div>
                <div class="dm-empty" v-else-if="searched && !searching">未找到匹配文件</div>
                <div class="dm-hint" v-else>选择磁盘，输入关键词后点击搜索</div>
            </div>

            <!-- 空间扫描 -->
            <div class="dm-view" v-else-if="view==='scan'">
                <div class="dm-search-bar">
                    <label class="dm-chk"><input type="checkbox" v-model="scanLarge"> 大文件</label>
                    <label class="dm-chk"><input type="checkbox" v-model="scanGarbage"> 垃圾文件</label>
                    <label class="dm-chk"><input type="checkbox" v-model="scanCategory"> 分类统计</label>
                    <label>阈值 <input type="number" v-model.number="largeThreshold" min="1"> MB</label>
                    <button class="face-btn xs primary" :disabled="scanning" @click="doScan">{{ scanning?'扫描中...':'开始扫描' }}</button>
                </div>
                <div v-if="report" class="dm-report">
                    <div class="dm-report-section" v-for="sec in ['largeFiles','garbageFiles','categories']" :key="sec">
                        <template v-if="scanSection(report, sec).length">
                            <div class="dm-report-title">{{ sec==='largeFiles'?'大文件':sec==='garbageFiles'?'垃圾文件':'分类统计' }} ({{ scanSection(report, sec).length }})</div>
                            <div class="dm-tr" v-for="(f,i) in scanSection(report, sec).slice(0,100)" :key="i">
                                <span class="dm-name">{{ f.name || f.path || f.category }}</span>
                                <span class="dm-path">{{ f.path || '' }}</span>
                                <span>{{ fmtSize(f.size) }}</span>
                            </div>
                        </template>
                    </div>
                    <div class="dm-empty" v-if="!scanSection(report,'largeFiles').length && !scanSection(report,'garbageFiles').length && !scanSection(report,'categories').length">扫描完成，未发现问题</div>
                </div>
            </div>

            <!-- 回收站 -->
            <div class="dm-view" v-else-if="view==='trash'">
                <div v-if="trash.length" class="dm-report">
                    <div class="dm-report-section" v-for="(b,i) in trash" :key="i">
                        <div class="dm-report-title">批次 {{ i+1 }} ({{ (b.files||[]).length }} 个文件)</div>
                        <div class="dm-tr" v-for="(f,j) in (b.files||[])" :key="j">
                            <span class="dm-name">{{ f.name || f.originalName }}</span>
                            <span class="dm-path">{{ f.path || f.originalPath || '' }}</span>
                        </div>
                    </div>
                </div>
                <div class="dm-empty" v-else>回收站为空</div>
            </div>
        </div>
    `,

    style: `
        .dm-page { padding: 4px; }
        .dm-toolbar { display:flex; align-items:center; justify-content:space-between; margin-bottom:12px; border-bottom:1px solid var(--border,#2a3441); padding-bottom:10px; }
        .dm-tabs { display:flex; gap:6px; }
        .dm-tab { padding:7px 14px; border:none; background:transparent; color:var(--text-dim,#8b9bb0); cursor:pointer; border-radius:6px; font-size:13px; }
        .dm-tab.active { background:var(--accent,#3b82f6); color:#fff; }
        .dm-toolbar-right { display:flex; gap:6px; }
        .face-btn.xs { padding:6px 12px; font-size:12px; border-radius:6px; border:1px solid var(--border,#2a3441); background:var(--bg-btn,#222c3a); color:var(--text,#dbe4f0); cursor:pointer; }
        .face-btn.xs.primary { background:var(--accent,#3b82f6); border-color:var(--accent,#3b82f6); color:#fff; }
        .face-btn.xs.danger { color:#f87171; }
        .face-btn.xs:disabled { opacity:.5; cursor:not-allowed; }
        .dm-disks { display:grid; grid-template-columns:repeat(auto-fill,minmax(260px,1fr)); gap:10px; margin-bottom:12px; }
        .dm-disk { border:1px solid var(--border,#2a3441); border-radius:10px; padding:12px; cursor:pointer; background:var(--bg-card,#141922); }
        .dm-disk.active { border-color:var(--accent,#3b82f6); box-shadow:0 0 0 1px var(--accent,#3b82f6); }
        .dm-disk-name { font-size:20px; font-weight:700; }
        .dm-disk-usage { font-size:12px; color:var(--text-dim,#8b9bb0); margin:6px 0; }
        .dm-disk-bar { height:6px; background:var(--bg-input,#0f1420); border-radius:3px; overflow:hidden; }
        .dm-disk-fill { height:100%; }
        .dm-error { padding:10px; margin-bottom:10px; border-radius:8px; background:rgba(248,113,113,.12); color:#f87171; font-size:13px; }
        .dm-search-bar { display:flex; align-items:center; gap:8px; padding:10px; background:var(--bg-head,#1a2230); border-radius:8px; margin-bottom:12px; flex-wrap:wrap; }
        .dm-search-bar input, .dm-search-bar select { padding:6px 10px; background:var(--bg-input,#0f1420); border:1px solid var(--border,#2a3441); border-radius:6px; color:var(--text,#dbe4f0); }
        .dm-search-bar input:first-child { min-width:200px; }
        .dm-chk { display:flex; align-items:center; gap:4px; font-size:12px; color:var(--text-dim,#8b9bb0); }
        .dm-table { border:1px solid var(--border,#2a3441); border-radius:8px; overflow:hidden; }
        .dm-tr { display:grid; grid-template-columns:32px 1.2fr 2fr 90px 80px 130px; gap:8px; padding:8px 10px; font-size:12px; border-bottom:1px solid var(--border,#2a3441); align-items:center; }
        .dm-tr:last-child { border-bottom:none; }
        .dm-th { background:var(--bg-head,#1a2230); font-weight:600; }
        .dm-tr:hover:not(.dm-th) { background:var(--bg-hover,#232f3e); }
        .dm-name { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
        .dm-path { color:var(--text-dim,#8b9bb0); overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
        .dm-empty, .dm-hint { padding:36px; text-align:center; color:var(--text-dim,#8b9bb0); }
        .dm-report { display:flex; flex-direction:column; gap:12px; }
        .dm-report-section { border:1px solid var(--border,#2a3441); border-radius:8px; padding:10px; }
        .dm-report-title { font-weight:600; margin-bottom:8px; color:var(--accent,#3b82f6); }
        .dm-report .dm-tr { grid-template-columns:1fr 2fr 100px; }
    `
};
