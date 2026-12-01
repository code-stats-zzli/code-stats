/**
 * 网页爬虫（SimpleVue 组件版）
 *
 * 从 codestats 原版 webapps/demo/spider 移植：
 *  - 配置抓取任务（用户名/并发/间隔/最大文章数/时间限制/合并导出）
 *  - 启动任务 (/spider/api/start)，轮询状态 (/spider/api/status)
 *  - 查看文章列表 (/spider/api/articles)，下载合并文件 (/spider/api/download)
 */
import { get, post, apiUrl } from '../../../vue/shared/http.js';

const API = '/spider/api';

export const SpiderModule = {
    name: 'spider-module',

    data() {
        return {
            username: '',
            maxConcurrent: 3,
            intervalMs: 500,
            maxArticles: 50,
            maxTimeSeconds: 120,
            mergeEnabled: true,
            mergeFileName: 'articles',
            taskId: '',
            status: null,
            articles: [],
            timer: null,
            running: false,
            error: ''
        };
    },

    computed: {
        stateLabel() {
            const s = String((this.status && this.status.state) || '').toLowerCase();
            const m = { running: '运行中', completed: '完成', finished: '完成', done: '完成', failed: '失败', cancelled: '已取消' };
            return m[s] || s || '-';
        }
    },

    beforeDestroy() { this.stopPolling(); },

    methods: {
        async start() {
            if (!this.username.trim()) { this.error = '请输入用户名'; return; }
            this.error = '';
            this.running = true;
            this.articles = [];
            this.status = null;
            try {
                const res = await post(API + '/start', {
                    username: this.username.trim(),
                    maxConcurrent: Number(this.maxConcurrent) || 3,
                    intervalMs: Number(this.intervalMs) || 500,
                    maxArticles: Number(this.maxArticles) || 50,
                    maxTimeSeconds: Number(this.maxTimeSeconds) || 120,
                    mergeEnabled: !!this.mergeEnabled,
                    mergeFileName: this.mergeFileName || 'articles'
                });
                this.taskId = res && res.taskId;
                if (!this.taskId) throw new Error('启动失败：未返回任务ID');
                this.startPolling();
            } catch (e) {
                this.error = '启动失败：' + (e.message || e);
                this.running = false;
            }
        },

        startPolling() {
            this.stopPolling();
            const tick = async () => {
                try {
                    const s = await get(API + '/status', { taskId: this.taskId });
                    if (s && !s.error) {
                        this.status = s;
                        this.loadArticles();
                        const st = String(s.state || '').toLowerCase();
                        if (st === 'completed' || st === 'finished' || st === 'done' || st === 'failed' || st === 'cancelled') {
                            this.running = false;
                            this.stopPolling();
                            return;
                        }
                    }
                } catch (e) { /* 轮询中忽略偶发错误 */ }
                if (this.running) this.timer = setTimeout(tick, 1500);
            };
            tick();
        },

        stopPolling() { if (this.timer) { clearTimeout(this.timer); this.timer = null; } },

        async loadArticles() {
            try {
                const list = await get(API + '/articles', { taskId: this.taskId });
                if (Array.isArray(list)) this.articles = list;
            } catch (e) { /* ignore */ }
        },

        download() {
            if (!this.taskId) return;
            window.open(apiUrl(API + '/download?taskId=' + encodeURIComponent(this.taskId)), '_blank');
        },

        fmtTime(ts) {
            if (!ts) return '-';
            return new Date(Number(ts)).toLocaleString('zh-CN');
        }
    },

    template: `
        <div class="sp-page">
            <div class="sp-config">
                <div class="sp-config-title">抓取配置</div>
                <div class="sp-fields">
                    <label>用户名 <input v-model="username" placeholder="目标用户" :disabled="running"></label>
                    <label>并发数 <input type="number" v-model.number="maxConcurrent" min="1" max="10" :disabled="running"></label>
                    <label>间隔(ms) <input type="number" v-model.number="intervalMs" min="0" :disabled="running"></label>
                    <label>最大文章 <input type="number" v-model.number="maxArticles" min="1" :disabled="running"></label>
                    <label>时限(秒) <input type="number" v-model.number="maxTimeSeconds" min="1" :disabled="running"></label>
                    <label class="sp-chk"><input type="checkbox" v-model="mergeEnabled" :disabled="running"> 合并导出</label>
                    <label v-if="mergeEnabled">文件名 <input v-model="mergeFileName" :disabled="running"></label>
                    <button class="face-btn xs primary" :disabled="running" @click="start">{{ running?'采集中...':'▶ 开始采集' }}</button>
                </div>
            </div>
            <div class="sp-error" v-if="error">{{ error }}</div>
            <div class="sp-status" v-if="status">
                <span>任务 <b>{{ taskId }}</b></span>
                <span>状态: <b class="sp-state">{{ stateLabel }}</b></span>
                <span v-if="status.totalArticles != null">文章 {{ status.crawledArticles || status.articlesCount || 0 }} / {{ status.totalArticles }}</span>
                <span v-if="status.successCount != null">成功 {{ status.successCount }} · 失败 {{ status.failedCount || 0 }}</span>
                <button class="face-btn xs" @click="download" :disabled="!articles.length">下载合并文件</button>
            </div>
            <div class="sp-articles" v-if="articles.length">
                <div class="sp-list-head">采集到的文章（{{ articles.length }}）</div>
                <div class="sp-article" v-for="(a,i) in articles" :key="i">
                    <span class="sp-idx">{{ i+1 }}</span>
                    <span class="sp-title">{{ a.title }}</span>
                    <span class="sp-meta">{{ a.author || '' }}</span>
                    <span class="sp-meta">{{ fmtTime(a.publishTime || a.createTime) }}</span>
                    <a v-if="a.url" :href="a.url" target="_blank" class="sp-link">打开</a>
                </div>
            </div>
            <div class="sp-empty" v-else>配置参数后点击"开始采集"</div>
        </div>
    `,

    style: `
        .sp-page { padding:4px; }
        .sp-config { border:1px solid var(--border,#2a3441); border-radius:10px; padding:14px; background:var(--bg-card,#141922); margin-bottom:12px; }
        .sp-config-title { font-weight:600; margin-bottom:10px; }
        .sp-fields { display:flex; flex-wrap:wrap; gap:12px; align-items:center; }
        .sp-fields label { display:flex; align-items:center; gap:6px; font-size:12px; color:var(--text-dim,#8b9bb0); }
        .sp-fields input[type=number] { width:70px; }
        .sp-fields input:not([type=checkbox]) { padding:6px 8px; background:var(--bg-input,#0f1420); border:1px solid var(--border,#2a3441); border-radius:5px; color:var(--text,#dbe4f0); }
        .sp-chk { color:var(--text,#dbe4f0) !important; }
        .face-btn.xs { padding:6px 12px; font-size:12px; border-radius:6px; border:1px solid var(--border,#2a3441); background:var(--bg-btn,#222c3a); color:var(--text,#dbe4f0); cursor:pointer; }
        .face-btn.xs.primary { background:var(--accent,#3b82f6); border-color:var(--accent,#3b82f6); color:#fff; }
        .face-btn.xs:disabled { opacity:.5; cursor:not-allowed; }
        .sp-error { padding:10px; margin-bottom:10px; border-radius:8px; background:rgba(248,113,113,.12); color:#f87171; }
        .sp-status { display:flex; gap:16px; align-items:center; padding:10px 12px; background:var(--bg-head,#1a2230); border-radius:8px; margin-bottom:12px; font-size:13px; }
        .sp-state { color:var(--accent,#3b82f6); }
        .sp-status .face-btn { margin-left:auto; }
        .sp-articles { border:1px solid var(--border,#2a3441); border-radius:8px; overflow:hidden; }
        .sp-list-head { padding:10px 12px; background:var(--bg-head,#1a2230); font-weight:600; }
        .sp-article { display:flex; align-items:center; gap:10px; padding:8px 12px; border-bottom:1px solid var(--border,#2a3441); font-size:12px; }
        .sp-article:last-child { border-bottom:none; }
        .sp-idx { color:var(--text-dim,#8b9bb0); min-width:24px; }
        .sp-title { flex:1; }
        .sp-meta { color:var(--text-dim,#8b9bb0); }
        .sp-link { color:var(--accent,#3b82f6); text-decoration:none; }
        .sp-empty { padding:40px; text-align:center; color:var(--text-dim,#8b9bb0); }
    `
};
