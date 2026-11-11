import { apiUrl } from '../api.js';

export const Intro = {
    template: `
        <div style="display:flex; gap:20px;">
            <aside class="card" style="width:280px; flex-shrink:0;">
                <div style="font-weight:600; color:#0066ff; margin-bottom:12px;">📖 平台导航</div>
                <div v-for="(item, i) in navItems" :key="i"
                     :class="{active: currentId === item.id}"
                     :style="{padding:'10px 14px', borderRadius:'10px', cursor:'pointer', marginBottom:'6px', background: currentId===item.id ? '#0066ff' : 'transparent', color: currentId===item.id ? '#fff' : '#1e293b'}"
                     @click="select(item.id)">
                    <div style="font-weight:600; font-size:13px;">{{item.title}}</div>
                    <div style="font-size:11px; opacity:0.7; margin-top:2px;">{{item.summary}}</div>
                </div>
            </aside>
            <main class="card" style="flex:1; min-height:400px;">
                <div v-if="loading" style="text-align:center; padding:40px; color:#94a3b8;">加载中...</div>
                <div v-else v-html="detailHTML"></div>
            </main>
        </div>
    `,
    data() {
        return { navItems: [], currentId: null, detailHTML: '<div style="padding:20px; color:#94a3b8;">选择左侧导航</div>', loading: false };
    },
    methods: {
        async loadNav() {
            try {
                const r = await fetch(apiUrl('/api/project/nav'));
                if (!r.ok) throw new Error('HTTP ' + r.status);
                this.navItems = await r.json();
                if (this.navItems.length > 0) await this.select(this.navItems[0].id);
            } catch (e) {
                this.detailHTML = `<div style="color:#ef4444; padding:20px;">⚠️ 后端未启动：${e.message}</div>`;
            }
        },
        async select(id) {
            this.currentId = id;
            this.loading = true;
            try {
                const r = await fetch(apiUrl(`/api/project/detail?moduleId=${encodeURIComponent(id)}`));
                this.detailHTML = await r.text();
            } catch (e) {
                this.detailHTML = `<div style="color:#ef4444; padding:20px;">加载失败：${e.message}</div>`;
            } finally { this.loading = false; }
        }
    },
    mounted() { this.loadNav(); }
};