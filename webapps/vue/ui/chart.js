/**
 * 图表类：UiChart（ECharts 封装）
 * 依赖：通过 CDN 动态加载 echarts，失败时降级为提示
 */

let _echartsLoaded = false;
let _echartsLoading = null;

export function loadECharts() {
    if (typeof window !== 'undefined' && window.echarts) return Promise.resolve(window.echarts);
    if (_echartsLoading) return _echartsLoading;
    _echartsLoading = new Promise((resolve, reject) => {
        const s = document.createElement('script');
        s.src = 'https://cdn.jsdelivr.net/npm/echarts@5.5.1/dist/echarts.min.js';
        s.onload = () => { _echartsLoaded = true; resolve(window.echarts); };
        s.onerror = () => reject(new Error('echarts 加载失败'));
        document.head.appendChild(s);
    });
    return _echartsLoading;
}

export const UiChart = {
    name: 'ui-chart',
    props: {
        option: { type: Object, default: () => ({}) },
        height: { type: String, default: '320px' },
        width: { type: String, default: '100%' },
        theme: { type: String, default: '' },
        autoResize: { type: Boolean, default: true },
        loading: { type: Boolean, default: false },
        group: { type: String, default: '' }
    },
    data() { return { ready: false, error: '' }; },
    watch: {
        option: {
            handler(nv) { if (this.chart) this.chart.setOption(nv || {}, false); },
            deep: true
        },
        loading(nv) {
            if (!this.chart) return;
            if (nv) this.chart.showLoading();
            else this.chart.hideLoading();
        }
    },
    async mounted() {
        try {
            await loadECharts();
            this._initChart();
        } catch (e) {
            this.error = e.message;
            console.error('[ui-chart]', e);
        }
    },
    beforeDestroy() {
        if (this._ro) { try { this._ro.disconnect(); } catch (e) {} this._ro = null; }
        if (this.chart) { try { this.chart.dispose(); } catch (e) {} this.chart = null; }
    },
    methods: {
        _initChart() {
            const el = this.$el.querySelector('.sv-chart-inner');
            if (!el || !window.echarts) return;
            this.chart = window.echarts.init(el, this.theme || null);
            if (this.group) this.chart.group = this.group;
            this.chart.setOption(this.option || {}, true);
            if (this.loading) this.chart.showLoading();
            this.ready = true;
            if (this.autoResize && typeof ResizeObserver !== 'undefined') {
                this._ro = new ResizeObserver(() => this.resize());
                this._ro.observe(el);
            } else {
                this._onWinResize = () => this.resize();
                window.addEventListener('resize', this._onWinResize);
            }
        },
        resize() { if (this.chart) this.chart.resize(); },
        setOption(opt, notMerge) { if (this.chart) this.chart.setOption(opt || {}, !!notMerge); },
        getChart() { return this.chart; },
        clear() { if (this.chart) this.chart.clear(); }
    },
    template: `
    <div class="sv-chart" :style="{width, height}">
        <div class="sv-chart-inner" style="width:100%;height:100%"></div>
        <div v-if="error" class="sv-chart-error">❌ {{error}}</div>
    </div>`,
    style: `
    .sv-chart{position:relative;box-sizing:border-box}
    .sv-chart-inner{width:100%;height:100%}
    .sv-chart-error{position:absolute;inset:0;display:flex;align-items:center;justify-content:center;color:#ef4444;font-size:13px;background:rgba(255,255,255,.85)}
    `
};