/**
 * 项目介绍（保留原有功能）
 */
import { get } from '../utils/http.js';
import { PageHeader } from './_PageHeader.js';

export const Intro = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="📖 项目介绍" sub="CodeStats 平台 · SimpleVue 重构版"></page-header>
            <div class="cs-page-body" style="flex-direction:row;gap:16px">
                <aside class="cs-panel" style="width:280px;flex-shrink:0">
                    <div class="cs-muted" style="margin-bottom:8px;font-size:12px">导航</div>
                    <div v-for="(it, i) in navItems" :key="i"
                         class="intro-nav-item"
                         :class="{ active: currentId === it.id }"
                         @click="select(it.id)">
                        <div class="intro-nav-title">{{it.title}}</div>
                        <div class="intro-nav-summary">{{it.summary}}</div>
                    </div>
                    <div v-if="!navItems.length" class="cs-empty">加载中...</div>
                </aside>
                <main class="cs-panel cs-scroll" style="flex:1">
                    <div v-if="loading" class="cs-loading">加载中...</div>
                    <ui-markdown v-else :content="detailMd"></ui-markdown>
                </main>
            </div>
        </div>
    `,
    data() {
        return { navItems: [], currentId: null, loading: false, detailMd: '' };
    },
    methods: {
        async loadNav() {
            try {
                this.navItems = await get('/api/project/nav');
                if (this.navItems.length) await this.select(this.navItems[0].id);
            } catch (e) {
                this.detailMd = '⚠️ 加载导航失败：' + e.message;
            }
        },
        async select(id) {
            this.currentId = id;
            this.loading = true;
            try {
                const html = await get('/api/project/detail', { moduleId: id });
                this.detailMd = typeof html === 'string' ? html : '';
            } catch (e) {
                this.detailMd = '⚠️ 加载失败：' + e.message;
            } finally { this.loading = false; }
        }
    },
    mounted() { this.loadNav(); },
    style: `
    .intro-nav-item{padding:10px 12px;border-radius:10px;cursor:pointer;margin-bottom:4px;transition:.15s}
    .intro-nav-item:hover{background:rgba(0,102,255,.08)}
    .intro-nav-item.active{background:var(--cs-accent);color:#fff}
    .intro-nav-title{font-weight:600;font-size:13px}
    .intro-nav-summary{font-size:11px;opacity:.7;margin-top:2px}
    `
};