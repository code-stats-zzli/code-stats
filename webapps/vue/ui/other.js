// Backtop / InfiniteScroll / Watermark / QRCode
export const UiBacktop = {
    props: { visibilityHeight: { type: Number, default: 200 }, right: { type: Number, default: 40 }, bottom: { type: Number, default: 40 } },
    data() { return { show: false }; },
    template: `<div v-if="show" class="sv-backtop" :style="{right:right+'px',bottom:bottom+'px'}" @click="scrollTop">↑</div>`,
    mounted() {
        const h = () => { this.show = window.scrollY > this.visibilityHeight; };
        window.addEventListener('scroll', h, { passive: true }); h();
        this._h = h;
    },
    beforeDestroy() { window.removeEventListener('scroll', this._h); },
    methods: { scrollTop() { window.scrollTo({ top: 0, behavior: 'smooth' }); } },
    style: `.sv-backtop { position:fixed; width:40px; height:40px; border-radius:50%; background:#0066ff; color:#fff; display:flex; align-items:center; justify-content:center; cursor:pointer; box-shadow:0 4px 16px rgba(0,102,255,0.4); transition:0.2s; font-size:20px; z-index:1000; }
.sv-backtop:hover { transform:translateY(-2px); background:#0050cc; }`
};

export const UiInfiniteScroll = {
    props: { distance: { type: Number, default: 100 }, disabled: Boolean },
    template: `<div ref="wrap" class="sv-infinite"><slot></slot><div v-if="loading" class="sv-infinite-loading">加载中...</div></div>`,
    data() { return { loading: false }; },
    mounted() {
        this._h = () => {
            if (this.disabled || this.loading) return;
            const wrap = this.$refs.wrap;
            const rect = wrap.getBoundingClientRect();
            if (rect.bottom - window.innerHeight < this.distance) this.$emit('load');
        };
        window.addEventListener('scroll', this._h, { passive: true });
    },
    beforeDestroy() { window.removeEventListener('scroll', this._h); },
    style: `.sv-infinite-loading { text-align:center; padding:16px; color:#94a3b8; font-size:13px; }`
};

export const UiWatermark = {
    props: { content: { type: String, default: 'SimpleVue' }, opacity: { type: Number, default: 0.15 }, fontSize: { type: Number, default: 16 }, rotate: { type: Number, default: -20 }, gap: { type: Number, default: 100 } },
    template: `<div class="sv-watermark" :style="style"><div class="sv-watermark-mask" :style="maskStyle"></div><div class="sv-watermark-content"><slot></slot></div></div>`,
    computed: {
        style() { return { position: 'relative', overflow: 'hidden' }; },
        maskStyle() {
            const svg = `<svg xmlns='http://www.w3.org/2000/svg' width='${this.gap}' height='${this.gap}'><text x='50%' y='50%' fill='rgba(0,0,0,${this.opacity})' font-size='${this.fontSize}' transform='rotate(${this.rotate} 50 50)' text-anchor='middle'>${this.content}</text></svg>`;
            const url = `url("data:image/svg+xml;base64,${btoa(encodeURIComponent(svg).replace(/%([0-9A-F]{2})/g, (_, p) => String.fromCharCode('0x' + p)))}")`;
            return { position: 'absolute', inset: 0, pointerEvents: 'none', backgroundImage: url, backgroundRepeat: 'repeat', zIndex: 1 };
        }
    },
    style: `.sv-watermark-content { position:relative; z-index:2; }`
};

export const UiQRCode = {
    props: { value: String, size: { type: Number, default: 160 } },
    template: `<div class="sv-qr" :style="{width:size+'px',height:size+'px',background:'#fff',border:'1px solid #e2e8f0',borderRadius:'8px',display:'flex',alignItems:'center',justifyContent:'center',fontSize:'12px',color:'#94a3b8'}">扫码（引入qrcode.js后可渲染）<br>{{value}}</div>`
};