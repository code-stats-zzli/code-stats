export const UiRow = {
    name: 'ui-row',
    props: { gutter: { type: Number, default: 0 }, justify: { type: String, default: 'start' }, align: { type: String, default: 'top' } },
    template: `<div class="sv-row" :style="{gap:gutter+'px'}" :class="'sv-row-'+justify+' sv-row-'+align"><slot></slot></div>`,
    style: `.sv-row{display:flex;flex-wrap:wrap}
.sv-row-start{justify-content:flex-start}.sv-row-end{justify-content:flex-end}.sv-row-center{justify-content:center}
.sv-row-between{justify-content:space-between}.sv-row-around{justify-content:space-around}
.sv-row-top{align-items:flex-start}.sv-row-middle{align-items:center}.sv-row-bottom{align-items:flex-end}`
};

export const UiCol = {
    name: 'ui-col',
    props: { span: { type: [Number, String], default: 24 }, offset: { type: Number, default: 0 } },
    template: `<div class="sv-col" :style="{width:(span/24*100)+'%',marginLeft:(offset/24*100)+'%'}"><slot></slot></div>`,
    style: `.sv-col{box-sizing:border-box;padding:0 4px}`
};

export const UiSpace = {
    name: 'ui-space',
    props: { direction: { type: String, default: 'horizontal' }, size: { type: Number, default: 8 }, align: { type: String, default: 'center' }, wrap: Boolean },
    template: `<div class="sv-space" :style="{flexDirection:direction==='vertical'?'column':'row',gap:size+'px',flexWrap:wrap?'wrap':'nowrap',alignItems:align==='center'?'center':'flex-start'}"><slot></slot></div>`,
    style: `.sv-space{display:inline-flex;align-items:center}`
};

export const UiAffix = {
    name: 'ui-affix',
    props: { offsetTop: { type: Number, default: 0 } },
    data() { return { fixed: false }; },
    template: `<div class="sv-affix" :style="fixed?{position:'fixed',top:offsetTop+'px',zIndex:100}:{}"><slot></slot></div>`,
    mounted() {
        const el = this.$el;
        const h = () => { this.fixed = el.getBoundingClientRect().top < this.offsetTop; };
        window.addEventListener('scroll', h, { passive: true });
        this._h = h;
    },
    beforeDestroy() { window.removeEventListener('scroll', this._h); },
    style: `.sv-affix{transition:.15s}`
};

/**
 * 左右/上下分栏，带可拖拽分隔条
 * 具名 slot：
 *   - #first   第一栏
 *   - #second  第二栏
 *
 * props:
 *   - direction: 'horizontal' | 'vertical'
 *   - defaultSize: 初始尺寸（horizontal=px 宽度，vertical=px 高度）
 *   - minSize: 最小尺寸
 *   - maxSize: 最大尺寸（0 表示不限制）
 *   - firstFlex: 第一栏是否可伸缩（默认 false）
 *   - secondFlex: 第二栏是否可伸缩（默认 true）
 *
 * 用法：
 *   <ui-split-pane direction="horizontal" :default-size="260">
 *       <template #first><!-- 左侧 --></template>
 *       <template #second><!-- 右侧 --></template>
 *   </ui-split-pane>
 */
export const UiSplitPane = {
    name: 'ui-split-pane',
    props: {
        direction: { type: String, default: 'horizontal' },
        defaultSize: { type: Number, default: 260 },
        minSize: { type: Number, default: 100 },
        maxSize: { type: Number, default: 0 },
        firstFlex: { type: Boolean, default: false },
        secondFlex: { type: Boolean, default: true }
    },
    data() {
        return { size: this.defaultSize };
    },
    computed: {
        isHorizontal() { return this.direction === 'horizontal'; },
        firstStyle() {
            if (this.firstFlex) return {};
            const s = {};
            if (this.isHorizontal) {
                s.width = this.size + 'px';
                s.flexShrink = 0;
            } else {
                s.height = this.size + 'px';
                s.flexShrink = 0;
            }
            return s;
        },
        secondStyle() {
            if (this.secondFlex) return { flex: 1, minWidth: 0, minHeight: 0 };
            return { flexShrink: 0 };
        }
    },
    watch: {
        defaultSize(v) { this.size = v; }
    },
    methods: {
        onMouseDown(e) {
            if (e.button !== 0) return;
            e.preventDefault();
            const that = this;
            const startPos = this.isHorizontal ? e.clientX : e.clientY;
            const startSize = this.size;

            const onMove = (ev) => {
                const cur = that.isHorizontal ? ev.clientX : ev.clientY;
                let next = startSize + (cur - startPos);
                if (next < that.minSize) next = that.minSize;
                if (that.maxSize > 0 && next > that.maxSize) next = that.maxSize;
                that.size = next;
                that.$emit('resize', next);
            };
            const onUp = () => {
                document.removeEventListener('mousemove', onMove);
                document.removeEventListener('mouseup', onUp);
                document.body.style.cursor = '';
                document.body.style.userSelect = '';
            };
            document.addEventListener('mousemove', onMove);
            document.addEventListener('mouseup', onUp);
            document.body.style.cursor = this.isHorizontal ? 'col-resize' : 'row-resize';
            document.body.style.userSelect = 'none';
        }
    },
    template: `
        <div class="sv-split" :class="isHorizontal ? 'sv-split-h' : 'sv-split-v'">
            <div class="sv-split-first" :style="firstStyle">
                <slot name="first"></slot>
            </div>
            <div class="sv-split-bar" @mousedown="onMouseDown">
                <div class="sv-split-bar-handle"></div>
            </div>
            <div class="sv-split-second" :style="secondStyle">
                <slot name="second"></slot>
            </div>
        </div>
    `,
    style: `
        .sv-split {
            display: flex;
            width: 100%;
            height: 100%;
            min-height: 0;
            overflow: hidden;
        }
        .sv-split-v { flex-direction: column; }
        .sv-split-first,
        .sv-split-second {
            overflow: auto;
            min-width: 0;
            min-height: 0;
            position: relative;
        }
        .sv-split-bar {
            flex-shrink: 0;
            position: relative;
            background: rgba(0, 102, 255, 0.08);
            transition: background 0.15s;
        }
        .sv-split-h > .sv-split-bar {
            width: 6px;
            cursor: col-resize;
        }
        .sv-split-v > .sv-split-bar {
            height: 6px;
            cursor: row-resize;
        }
        .sv-split-bar:hover,
        .sv-split-bar:active {
            background: rgba(0, 102, 255, 0.35);
        }
        .sv-split-bar-handle {
            position: absolute;
            top: 50%; left: 50%;
            transform: translate(-50%, -50%);
            background: rgba(0, 102, 255, 0.35);
            border-radius: 2px;
            pointer-events: none;
        }
        .sv-split-h > .sv-split-bar > .sv-split-bar-handle {
            width: 2px; height: 24px;
        }
        .sv-split-v > .sv-split-bar > .sv-split-bar-handle {
            width: 24px; height: 2px;
        }
    `
};