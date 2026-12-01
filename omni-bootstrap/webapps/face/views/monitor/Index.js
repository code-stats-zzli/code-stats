/**
 * 系统监控模块（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + ui-statistic / ui-progress 组件 + Poller 轮询
 */
import { ModulePage } from '../_shared/index.js';
import { monitorApi, Poller } from '../_api/index.js';

export const MonitorModule = {
    name: 'face-monitor-module',
    components: { 'module-page': ModulePage },
    data() {
        return {
            loading: true,
            error: '',
            summary: {},
            categories: [],
            autoRefresh: true,
            lastUpdate: ''
        };
    },
    computed: {
        actions() {
            return [
                { key: 'auto', label: this.autoRefresh ? '暂停刷新' : '自动刷新', icon: this.autoRefresh ? '⏸' : '▶', primary: this.autoRefresh },
                { key: 'refresh', label: '立即刷新', icon: '🔄' }
            ];
        },
        metrics() {
            const s = this.summary || {};
            return [
                { label: 'CPU 使用率', value: s.cpuUsage != null ? s.cpuUsage : (s.cpu || 0), suffix: '%', icon: '🖥️' },
                { label: '内存使用率', value: s.memoryUsage != null ? s.memoryUsage : (s.memory || 0), suffix: '%', icon: '💾' },
                { label: '磁盘使用率', value: s.diskUsage != null ? s.diskUsage : (s.disk || 0), suffix: '%', icon: '💽' },
                { label: 'JVM 线程数', value: s.threads != null ? s.threads : (s.threadCount || 0), suffix: '', icon: '🧵' }
            ];
        }
    },
    mounted() {
        this.load();
        this.poller = new Poller(() => this.load(false), 3000);
        this.poller.start();
    },
    beforeDestroy() { if (this.poller) this.poller.stop(); },
    methods: {
        onAction(key) {
            if (key === 'auto') this.toggleAuto();
            else if (key === 'refresh') this.load(true);
        },
        async load(showLoading) {
            if (showLoading) this.loading = true;
            this.error = '';
            try {
                const [summary, cats] = await Promise.all([
                    monitorApi.summary(),
                    monitorApi.components()
                ]);
                this.summary = summary || {};
                this.categories = Array.isArray(cats) ? cats : (cats.components || []);
                this.lastUpdate = new Date().toLocaleTimeString();
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        toggleAuto() {
            this.autoRefresh = !this.autoRefresh;
            if (this.autoRefresh) this.poller.start(); else this.poller.stop();
        }
    },
    template: `
        <module-page title="系统监控" sub="CPU / 内存 / 磁盘 / JVM 实时状态"
                     icon="📈" :actions="actions" :loading="loading" :error="error"
                     @action="onAction" @retry="load">

            <div class="mn-cards">
                <div class="mn-card" v-for="m in metrics" :key="m.label">
                    <div class="mn-card-icon">{{ m.icon }}</div>
                    <div class="mn-card-label">{{ m.label }}</div>
                    <div class="mn-card-value">{{ m.value }}<small>{{ m.suffix }}</small></div>
                    <div class="mn-bar"><div class="mn-bar-fill" :style="{width: Math.min(100, m.value) + '%'}"></div></div>
                </div>
            </div>

            <div class="mn-cats" v-if="categories.length">
                <div class="mn-cat" v-for="c in categories" :key="c.name || c">
                    <span class="mn-cat-dot"></span>
                    <span>{{ c.label || c.name || c }}</span>
                    <span class="mn-cat-val" v-if="c.value != null">{{ c.value }}</span>
                </div>
            </div>
            <div class="face-empty" v-else>暂无组件指标</div>
        </module-page>
    `,
    style: `
        .mn-time{font-size:12px;color:#94a3b8}
        .mn-cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(180px,1fr));gap:14px}
        .mn-card{background:rgba(255,255,255,.85);border:1px solid rgba(0,102,255,.16);
            border-radius:14px;padding:16px}
        .mn-card-icon{font-size:24px;margin-bottom:6px}
        .mn-card-label{font-size:12px;color:#64748b}
        .mn-card-value{font-size:28px;font-weight:600;color:var(--accent-primary,#0066ff);margin:6px 0 10px}
        .mn-card-value small{font-size:14px;color:#94a3b8;margin-left:2px}
        .mn-bar{height:6px;background:#eef2f7;border-radius:3px;overflow:hidden}
        .mn-bar-fill{height:100%;background:linear-gradient(90deg,#0066ff,#38bdf8);border-radius:3px;
            transition:width .4s}
        .mn-cats{margin-top:16px;display:flex;flex-wrap:wrap;gap:10px}
        .mn-cat{display:flex;align-items:center;gap:8px;background:rgba(255,255,255,.7);
            border:1px solid rgba(0,102,255,.14);border-radius:20px;padding:8px 14px;font-size:12.5px;color:#475569}
        .mn-cat-dot{width:7px;height:7px;border-radius:50%;background:#22c55e}
        .mn-cat-val{color:var(--accent-primary,#0066ff);font-weight:600}
    `
};
