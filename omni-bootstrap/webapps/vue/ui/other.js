export const UiBacktop = {
    name: 'ui-backtop',
    props: { visibilityHeight: { type: Number, default: 200 }, right: { type: Number, default: 40 }, bottom: { type: Number, default: 40 } },
    data() { return { show: false }; },
    mounted() {
        const h = () => { this.show = window.scrollY > this.visibilityHeight; };
        window.addEventListener('scroll', h, { passive: true }); h(); this._h = h;
    },
    beforeDestroy() { window.removeEventListener('scroll', this._h); },
    methods: { scrollTop() { window.scrollTo({ top: 0, behavior: 'smooth' }); } },
    template: `<div v-if="show" class="sv-backtop" :style="{right:right+'px',bottom:bottom+'px'}" @click="scrollTop">↑</div>`,
    style: `.sv-backtop{position:fixed;width:40px;height:40px;border-radius:50%;background:#0066ff;color:#fff;display:flex;align-items:center;justify-content:center;cursor:pointer;box-shadow:0 4px 16px rgba(0,102,255,.4);transition:.2s;font-size:20px;z-index:1000}
.sv-backtop:hover{transform:translateY(-2px);background:#0050cc}`
};

export const UiWatermark = {
    name: 'ui-watermark',
    props: { content: { type: String, default: 'SimpleVue' }, opacity: { type: Number, default: 0.15 }, fontSize: { type: Number, default: 16 }, rotate: { type: Number, default: -20 }, gap: { type: Number, default: 100 } },
    computed: {
        maskStyle() {
            const svg = `<svg xmlns='http://www.w3.org/2000/svg' width='${this.gap}' height='${this.gap}'><text x='50%' y='50%' fill='rgba(0,0,0,${this.opacity})' font-size='${this.fontSize}' transform='rotate(${this.rotate} 50 50)' text-anchor='middle'>${this.content}</text></svg>`;
            const url = `url("data:image/svg+xml;base64,${btoa(unescape(encodeURIComponent(svg)))}")`;
            return { position: 'absolute', inset: 0, pointerEvents: 'none', backgroundImage: url, backgroundRepeat: 'repeat', zIndex: 1 };
        }
    },
    template: `<div style="position:relative;overflow:hidden"><div :style="maskStyle"></div><div style="position:relative;z-index:2"><slot></slot></div></div>`
};

export const UiQRCode = {
    name: 'ui-qrcode',
    props: { value: String, size: { type: Number, default: 160 } },
    template: `<div :style="{width:size+'px',height:size+'px',background:'#fff',border:'1px solid #e2e8f0',borderRadius:'8px',display:'flex',alignItems:'center',justifyContent:'center',fontSize:'12px',color:'#94a3b8',textAlign:'center'}">QR: {{value}}</div>`
};