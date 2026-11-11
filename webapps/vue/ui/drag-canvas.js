/**
 * 拖拽画布：UiDragCanvas
 * 用于可视化搭建器（builder）
 * 功能：
 *   - 从外部（如元素抽屉）拖拽数据，drop 到画布触发 @add
 *   - 画布上的元素可拖动位置，拖动结束触发 @move
 *   - 点击选中，触发 @select
 *   - 支持网格吸附
 *   - 通过 #item 作用域插槽自定义元素外观
 */

export const UiDragCanvas = {
    name: 'ui-drag-canvas',
    props: {
        elements: { type: Array, default: () => [] },   // [{ id, x, y, ... }]
        selectedId: { type: String, default: null },
        gridSize: { type: Number, default: 5 },
        snapEnabled: { type: Boolean, default: true },
        dropTypeKey: { type: String, default: 'application/x-builder-element' },
        gridBackground: { type: Boolean, default: true },
        canvasMinHeight: { type: String, default: '100%' }
    },
    data() { return { dragging: null }; },
    mounted() {
        this._onCanvasMouseDown = (e) => {
            // 点空白取消选中
            if (e.target.classList.contains('sv-dc-canvas') ||
                e.target.classList.contains('sv-dc-canvas-inner')) {
                this.$emit('select', null);
            }
        };
        this.$el.addEventListener('mousedown', this._onCanvasMouseDown);
    },
    beforeDestroy() {
        this.$el.removeEventListener('mousedown', this._onCanvasMouseDown);
    },
    methods: {
        _snap(v) {
            if (!this.snapEnabled) return v;
            return Math.round(v / this.gridSize) * this.gridSize;
        },
        onDragOver(e) {
            e.preventDefault();
            e.dataTransfer.dropEffect = 'copy';
        },
        onDrop(e) {
            e.preventDefault();
            const raw = e.dataTransfer.getData(this.dropTypeKey);
            if (!raw) return;
            let payload;
            try { payload = JSON.parse(raw); } catch (err) { return; }
            const canvas = this.$el.querySelector('.sv-dc-canvas');
            const rect = canvas.getBoundingClientRect();
            const x = this._snap(e.clientX - rect.left + canvas.scrollLeft - 10);
            const y = this._snap(e.clientY - rect.top + canvas.scrollTop - 10);
            this.$emit('add', { payload, x, y });
        },
        onElementDown(e, el) {
            if (e.button !== 0) return;
            e.stopPropagation();
            this.$emit('select', el.id);

            const startX = e.clientX;
            const startY = e.clientY;
            const originX = el.x || 0;
            const originY = el.y || 0;
            let moved = false;

            const move = (ev) => {
                const dx = ev.clientX - startX;
                const dy = ev.clientY - startY;
                if (!moved && Math.abs(dx) + Math.abs(dy) < 3) return;
                moved = true;
                const nx = this._snap(originX + dx);
                const ny = this._snap(originY + dy);
                this.$emit('drag', { id: el.id, x: nx, y: ny });
            };
            const up = (ev) => {
                document.removeEventListener('mousemove', move);
                document.removeEventListener('mouseup', up);
                if (!moved) return;
                const dx = ev.clientX - startX;
                const dy = ev.clientY - startY;
                const nx = this._snap(originX + dx);
                const ny = this._snap(originY + dy);
                this.$emit('move', { id: el.id, x: nx, y: ny });
            };
            document.addEventListener('mousemove', move);
            document.addEventListener('mouseup', up);
        }
    },
    template: `
    <div class="sv-drag-canvas"
         :class="{'sv-dc-grid-bg': gridBackground}"
         @dragover="onDragOver" @drop="onDrop">
        <div class="sv-dc-canvas" :style="{minHeight: canvasMinHeight, height: '100%'}">
            <div class="sv-dc-canvas-inner" style="position:relative;min-height:100%">
                <div v-for="(el, idx) in elements" :key="el.id || idx"
                     class="sv-dc-element"
                     :class="{'sv-dc-selected': el.id === selectedId}"
                     :style="{position:'absolute', left: (el.x||0) + 'px', top: (el.y||0) + 'px'}"
                     @mousedown.stop="onElementDown($event, el)">
                    <slot name="item" :element="el" :index="idx" :selected="el.id === selectedId"></slot>
                </div>
                <div v-if="!elements.length" class="sv-dc-hint">从左侧拖拽元素到此区域</div>
            </div>
        </div>
    </div>`,
    style: `
    .sv-drag-canvas{position:relative;flex:1;overflow:hidden;background:rgba(255,255,255,.7);border:1px solid rgba(0,102,255,.2);border-radius:16px}
    .sv-dc-grid-bg .sv-dc-canvas{background-image:linear-gradient(rgba(0,102,255,.05) 1px,transparent 1px),linear-gradient(90deg,rgba(0,102,255,.05) 1px,transparent 1px);background-size:20px 20px}
    .sv-dc-canvas{position:relative;width:100%;overflow:auto}
    .sv-dc-element{cursor:move;user-select:none;outline:1px dashed transparent;transition:outline .1s}
    .sv-dc-element:hover{outline-color:rgba(0,102,255,.4)}
    .sv-dc-element.sv-dc-selected{outline:2px solid #0066ff;outline-offset:2px;box-shadow:0 0 0 4px rgba(0,102,255,.1)}
    .sv-dc-hint{position:absolute;top:50%;left:50%;transform:translate(-50%,-50%);color:#94a3b8;font-size:14px;pointer-events:none}
    `
};