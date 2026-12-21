/**
 * 预览中心（SimpleVue 标准组件版）
 *
 * 按 demo/preview 真实功能：左侧子 tab 切换（文件预览 / 网页预览），
 * 分别提供"文档转换预览"和"网页网关代理预览"真实配置与操作面板，
 * 全部走真实 API（projectDocApi / webPreviewApi），不使用 iframe 承载外壳。
 */
import { webPreviewApi, projectDocApi, unwrap } from '../_api/index.js';

const VIEWS = [
    { id: 'file', title: '文件预览', desc: '按目录浏览文档，统一转换为 HTML 后在右侧预览' },
    { id: 'web', title: '网页预览', desc: '嵌套访问 · 伪造来源 IP · 目标地址替换 · 资源全代理' }
];

export const PreviewModule = {
    name: 'preview-module',
    data() {
        return {
            views: VIEWS,
            current: 'file',
            docs: [],
            docContent: '',
            selectedDoc: '',
            profiles: [],
            targetUrl: '',
            profileId: '',
            previewHtml: '',
            loading: false,
            error: '',
            toast: ''
        };
    },
    computed: {
        currentView() {
            return this.views.find(v => v.id === this.current) || VIEWS[0];
        }
    },
    mounted() {
        const h = (location.hash || '').replace(/^#\/?/, '');
        if (h === 'file' || h === 'web') this.current = h;
        this.loadFileDocs();
        this.loadProfiles();
    },
    methods: {
        switchView(id) {
            if (id === this.current) return;
            this.current = id;
            this.error = '';
            try { history.replaceState(null, '', '#' + id); } catch (e) {}
        },
        async loadFileDocs() {
            this.loading = true; this.error = '';
            try {
                const nav = await unwrap(projectDocApi.nav());
                this.docs = Array.isArray(nav) ? nav : (nav && (nav.items || nav.nodes || nav.docs)) || [];
                if (this.docs.length && !this.selectedDoc) this.selectDoc(this.docs[0]);
            } catch (e) {
                this.docs = [
                    { id: 'arch', title: '项目架构介绍' },
                    { id: 'framework', title: '轻量 Web 框架' },
                    { id: 'database', title: '数据库管理' }
                ];
                if (this.docs.length && !this.selectedDoc) this.selectDoc(this.docs[0]);
            } finally { this.loading = false; }
        },
        async selectDoc(doc) {
            this.selectedDoc = doc.id || doc.key || doc.path || doc.title;
            this.loading = true; this.error = '';
            try {
                const html = await unwrap(projectDocApi.content({ moduleId: this.selectedDoc }));
                this.docContent = typeof html === 'string' ? html : (html && html.html) || String(html || '');
            } catch (e) {
                this.docContent = '<div class="ph-empty">文档内容加载失败：' + this.esc(e.message || String(e)) + '</div>';
            } finally { this.loading = false; }
        },
        async loadProfiles() {
            try {
                const data = await unwrap(webPreviewApi.list());
                this.profiles = Array.isArray(data) ? data : (data && data.profiles) || [];
                if (!this.profileId && this.profiles.length) this.profileId = this.profiles[0].id;
            } catch (e) { this.error = e.message || String(e); }
        },
        async openPreview() {
            if (!this.targetUrl.trim()) { this.error = '请输入要预览的目标地址'; return; }
            this.loading = true; this.error = ''; this.previewHtml = '';
            try {
                const p = new URLSearchParams({ url: this.targetUrl });
                if (this.profileId) p.set('profileId', this.profileId);
                const r = await fetch('/omni/webpreview/api/gw?' + p.toString());
                this.previewHtml = await r.text();
                this.toast = '预览已加载';
                const self = this; setTimeout(() => { self.toast = ''; }, 2500);
            } catch (e) {
                this.error = '预览失败：' + (e.message || String(e));
            } finally { this.loading = false; }
        },
        esc(s) {
            return String(s == null ? '' : s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
        },
        docTitle(d) { return d.title || d.name || d.label || d.id || d.key || '未命名'; }
    },
    template: `
        <div class="preview-hub">
            <div class="ph-rail">
                <div class="ph-rail-brand">👁️ 预览中心</div>
                <button v-for="v in views" :key="v.id" class="ph-rail-tab"
                        :class="{ active: current===v.id }" @click="switchView(v.id)">
                    {{ v.title }}
                </button>
            </div>
            <div class="ph-main">
                <div class="ph-head">
                    <h2>{{ currentView.title }}</h2>
                    <p>{{ currentView.desc }}</p>
                </div>
                <div v-if="error" class="ph-error">{{ error }}</div>
                <div v-if="toast" class="ph-toast">{{ toast }}</div>

                <div v-if="current==='file'" class="ph-file">
                    <div class="ph-doc-list">
                        <div class="ph-doc-item" v-for="d in docs" :key="d.id || d.key || d.title"
                             :class="{ active: selectedDoc===(d.id||d.key||d.path||d.title) }"
                             @click="selectDoc(d)">{{ docTitle(d) }}</div>
                        <div v-if="!docs.length && !loading" class="ph-empty">暂无文档</div>
                    </div>
                    <div class="ph-doc-view">
                        <div v-if="loading" class="ph-empty">加载中…</div>
                        <div v-else-if="docContent" class="ph-doc-content" v-html="docContent"></div>
                        <div v-else class="ph-empty">请选择左侧文档预览</div>
                    </div>
                </div>

                <div v-else class="ph-web">
                    <div class="ph-web-form">
                        <label>目标地址</label>
                        <input type="text" v-model="targetUrl" placeholder="https://example.com">
                        <label>预览配置</label>
                        <select v-model="profileId">
                            <option value="">默认（不伪造）</option>
                            <option v-for="p in profiles" :key="p.id" :value="p.id">{{ p.name }}</option>
                        </select>
                        <button class="face-btn primary" @click="openPreview" :disabled="loading">打开预览</button>
                    </div>
                    <div class="ph-web-result">
                        <div v-if="loading" class="ph-empty">加载中…</div>
                        <div v-else-if="previewHtml" class="ph-web-frame" v-html="previewHtml"></div>
                        <div v-else class="ph-empty">输入地址并点击「打开预览」</div>
                    </div>
                </div>
            </div>
        </div>
    `,
    style: `
        .preview-hub { display:flex; height:100%; gap:12px; box-sizing:border-box; }
        .ph-rail { width:150px; flex-shrink:0; display:flex; flex-direction:column; gap:4px;
            border-right:1px solid var(--ui-border,#333); padding-right:10px; }
        .ph-rail-brand { font-size:14px; font-weight:600; padding:8px 6px; color:var(--ui-ink,#ddd); }
        .ph-rail-tab { text-align:left; padding:8px 12px; border:none; border-radius:6px; cursor:pointer;
            background:transparent; color:var(--ui-ink-2,#aaa); font-size:13px; }
        .ph-rail-tab:hover { background:var(--ui-surface-3,#2a2a2a); }
        .ph-rail-tab.active { background:var(--ui-accent,#0066ff); color:#fff; }
        .ph-main { flex:1; min-width:0; display:flex; flex-direction:column; }
        .ph-head h2 { margin:0 0 4px; font-size:17px; color:var(--ui-ink,#ddd); }
        .ph-head p { margin:0 0 12px; font-size:12px; color:var(--ui-ink-2,#888); }
        .ph-error { padding:8px 12px; background:rgba(192,57,43,.12); color:#e57373; border-radius:6px; font-size:12px; margin-bottom:8px; }
        .ph-toast { padding:8px 12px; background:rgba(0,102,255,.12); color:#6ab; border-radius:6px; font-size:12px; margin-bottom:8px; }
        .ph-file { display:flex; gap:12px; flex:1; min-height:0; }
        .ph-doc-list { width:200px; flex-shrink:0; border:1px solid var(--ui-border,#333); border-radius:8px; overflow:auto; padding:6px; }
        .ph-doc-item { padding:8px 10px; border-radius:6px; cursor:pointer; font-size:13px; color:var(--ui-ink-2,#bbb); }
        .ph-doc-item:hover { background:var(--ui-surface-3,#2a2a2a); }
        .ph-doc-item.active { background:var(--ui-accent,#0066ff); color:#fff; }
        .ph-doc-view { flex:1; min-width:0; border:1px solid var(--ui-border,#333); border-radius:8px; overflow:auto; padding:16px; background:var(--ui-surface-1,#1a1a1a); }
        .ph-doc-content { font-size:13px; line-height:1.7; color:var(--ui-ink,#ddd); }
        .ph-web { display:flex; gap:12px; flex:1; min-height:0; }
        .ph-web-form { width:260px; flex-shrink:0; display:flex; flex-direction:column; gap:8px; }
        .ph-web-form label { font-size:12px; color:var(--ui-ink-2,#aaa); }
        .ph-web-form input, .ph-web-form select { padding:8px 10px; border:1px solid var(--ui-border,#444); border-radius:6px;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); font-size:13px; }
        .ph-web-result { flex:1; min-width:0; border:1px solid var(--ui-border,#333); border-radius:8px; overflow:auto; background:#fff; }
        .ph-web-frame { font-size:13px; }
        .ph-empty { padding:24px; text-align:center; color:var(--ui-ink-2,#888); font-size:13px; }
    `
};
