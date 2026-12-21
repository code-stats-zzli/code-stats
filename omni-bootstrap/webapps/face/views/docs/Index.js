/**
 * 项目文档（SimpleVue 标准组件版）
 * 按 demo/docs 真实功能：左侧导航树 + 右侧内容（HTML 片段）。
 */
import { projectDocApi, unwrap } from '../_api/index.js';
import demoCss from './demo.js';

export const DocsModule = {
    name: 'docs-module',
    data() { return { nav: [], selected: '', content: '请选择左侧文档', loading: false, error: '' }; },
    mounted() { this.loadNav(); },
    methods: {
        async loadNav() {
            this.loading = true; this.error = '';
            try {
                const d = await unwrap(projectDocApi.nav());
                this.nav = Array.isArray(d) ? d : (d && (d.items || d.nav || d.list)) || [];
                if (this.nav.length) this.select(this.nav[0]);
            } catch (e) { this.error = '文档导航加载失败：' + e.message; }
            finally { this.loading = false; }
        },
        async select(item) {
            this.selected = item.title || item.name || item.id || item;
            const key = item.path || item.id || item.name || this.selected;
            this.loading = true;
            try {
                const d = await unwrap(projectDocApi.content({ moduleId: key }));
                this.content = typeof d === 'string' ? d : (d && (d.content || d.html)) || JSON.stringify(d, null, 2);
            } catch (e) { this.content = '<div class="content-error">暂无文档内容：' + this.esc(this.selected) + '</div>'; }
            finally { this.loading = false; }
        },
        esc(s) { return String(s == null ? '' : s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;'); },
        nodeLabel(n) { return typeof n === 'string' ? n : (n && (n.title || n.name || n.label)) || '未命名'; }
    },
    template: `
        <div class="project-container">
            <aside class="project-sidebar">
                <div class="sidebar-header"><h3>📖 平台导航</h3></div>
                <ul class="nav-list">
                    <li v-for="(n,i) in nav" :key="i" :class="{ active: selected===nodeLabel(n) }" @click="select(n)">{{ nodeLabel(n) }}</li>
                </ul>
                <div class="content-loading" v-if="loading">加载中…</div>
                <div class="content-loading" v-if="error">{{ error }}</div>
            </aside>
            <main class="project-content" v-html="content"></main>
        </div>
    `,
    style: demoCss + `
        .project-content { padding:20px; overflow:auto; }
        .project-content pre { white-space:pre-wrap; word-break:break-word; font-size:13px; }
        .nav-list li { padding:8px 12px; cursor:pointer; border-radius:6px; }
        .nav-list li:hover { background:var(--ui-surface-2,#222); }
        .nav-list li.active { background:var(--ui-accent,#0066ff); color:#fff; }
        .content-error { color:#e57373; padding:16px; }
    `
};
