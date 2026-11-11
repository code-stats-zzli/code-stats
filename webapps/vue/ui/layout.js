// Row / Col / Space / Affix
export const UiRow = {
    props: { gutter: { type: Number, default: 0 }, justify: { type: String, default: 'start' }, align: { type: String, default: 'top' } },
    template: `<div class="sv-row" :style="{gap:gutter+'px'}" :class="'sv-row-'+justify+' sv-row-'+align"><slot></slot></div>`,
    style: `.sv-row { display:flex; flex-wrap:wrap; }
.sv-row-start { justify-content:flex-start; } .sv-row-end { justify-content:flex-end; }
.sv-row-center { justify-content:center; } .sv-row-between { justify-content:space-between; }
.sv-row-around { justify-content:space-around; }
.sv-row-top { align-items:flex-start; } .sv-row-middle { align-items:center; }
.sv-row-bottom { align-items:flex-end; }`
};

export const UiCol = {
    props: { span: { type: [Number, String], default: 24 }, offset: { type: Number, default: 0 } },
    template: `<div class="sv-col" :style="{width:(span/24*100)+'%',marginLeft:(offset/24*100)+'%'}"><slot></slot></div>`,
    style: `.sv-col { box-sizing:border-box; padding:0 4px; }`
};

export const UiSpace = {
    props: { direction: { type: String, default: 'horizontal' }, size: { type: Number, default: 8 }, align: { type: String, default: 'center' }, wrap: Boolean },
    template: `<div class="sv-space" :style="{flexDirection:direction==='vertical'?'column':'row',gap:size+'px',flexWrap:wrap?'wrap':'nowrap',alignItems:align==='center'?'center':'flex-start'}"><slot></slot></div>`,
    style: `.sv-space { display:inline-flex; align-items:center; }`
};

export const UiAffix = {
    props: { offsetTop: { type: Number, default: 0 } },
    data() { return { fixed: false, top: 0 }; },
    template: `<div ref="wrap" class="sv-affix" :style="fixed?{position:'fixed',top:offsetTop+'px',zIndex:100}:{}"><slot></slot></div>`,
    mounted() {
        const wrap = this.$refs.wrap;
        const handler = () => {
            const rect = wrap.getBoundingClientRect();
            this.fixed = rect.top < this.offsetTop;
        };
        window.addEventListener('scroll', handler, { passive: true });
        this._scrollHandler = handler;
    },
    beforeDestroy() { window.removeEventListener('scroll', this._scrollHandler); },
    style: `.sv-affix { transition:0.15s; }`
};