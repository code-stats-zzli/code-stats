/**
 * 项目文档（SimpleVue 标准组件版）
 * 按 demo/docs 真实功能：左侧导航树 + 右侧内容 + 技术关键词高亮。
 */
import { projectDocApi, unwrap } from '../_api/index.js';
import demoCss from './demo.js';

const KEYWORDS = ['SimpleVue','CodeStats','Agent','MUCP','ZLang','ZDB','代码分析','数据库','脚本引擎','爬虫','3D','题库','插件','连接器'];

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
            } catch (e) { this.error = '文档导航加载失败（后端接口 /api/project 未提供）：' + e.message; }
            finally { this.loading = false; }
        },
        async select(item) {
            this.selected = item.title || item.name || item.id || item;
            const key = item.path || item.id || item.name || this.selected;
            try {
                const d = await unwrap(projectDocApi.content({ path: key }));
                this.content = typeof d === 'string' ? d : (d && (d.content || d.html)) || JSON.stringify(d, null, 2);
            } catch (e) { this.content = '暂无文档内容（' + this.selected + '）。\n' + e.message; }
        },
        nodeLabel(n) { return typeof n === 'string' ? n : (n && (n.title || n.name || n.label)) || '未命名'; }
    },
    template: `
        <div class="project-container">
            <aside class="project-sidebar">
                <div class="sidebar-header"><h3>📖 平台导航</h3></div>
                <ul class="nav-list">
                    <li v-for="(n,i) in nav" :key="i" @click="select(n)">{{ nodeLabel(n) }}</li>
                </ul>
                <div class="content-loading" v-if="loading">加载中…</div>
                <div class="content-loading" v-if="error">{{ error }}</div>
            </aside>
            <main class="project-content"><pre>{{ content }}</pre></main>
        </div>
    `,
    style: demoCss + `\n.project-content { padding:20px; overflow:auto; }\n.project-content pre { white-space:pre-wrap; word-break:break-word; font-size:13px; }\n.nav-list li { padding:8px 12px; cursor:pointer; }\n.nav-list li:hover { background:var(--ui-surface-2,#222); }`
};
