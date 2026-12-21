/**
 * 应用构建器（SimpleVue 标准组件版）
 *
 * 按 demo/builder 真实功能：左侧元素面板 → 拖拽画布 → 属性编辑 → JSON 导出/导入，
 * 基于 simple-vue 内置 UiDragCanvas 组件实现，全部为组件化交互，不使用 iframe。
 */
import { UiDragCanvas } from '../../../vue/ui/drag-canvas.js';

const PALETTE = [
    { type: 'text', label: '文本', icon: 'T' },
    { type: 'button', label: '按钮', icon: '▭' },
    { type: 'input', label: '输入框', icon: '▢' },
    { type: 'image', label: '图片', icon: '🖼' },
    { type: 'card', label: '卡片', icon: '▤' },
    { type: 'divider', label: '分割线', icon: '─' }
];

function defaults(type) {
    switch (type) {
        case 'text': return { text: '文本内容', color: '#ddd', size: 14 };
        case 'button': return { text: '按钮', color: '#0066ff' };
        case 'input': return { placeholder: '请输入' };
        case 'image': return { src: '', alt: '图片' };
        case 'card': return { title: '卡片标题', text: '卡片内容' };
        case 'divider': return {};
        default: return {};
    }
}

export const BuilderModule = {
    name: 'builder-module',
    components: { UiDragCanvas },
    data() {
        return {
            palette: PALETTE,
            elements: [],
            selectedId: null,
            selected: null,
            jsonText: '',
            showJson: false,
            toast: ''
        };
    },
    methods: {
        onDragStart(ev, item) {
            try {
                ev.dataTransfer.setData('application/x-builder-element', JSON.stringify({ type: item.type }));
                ev.dataTransfer.effectAllowed = 'copy';
            } catch (e) { /* noop */ }
        },
        addElement({ payload, x, y }) {
            const type = payload && payload.type || 'text';
            const el = Object.assign({
                id: 'el-' + Date.now() + '-' + Math.floor(Math.random() * 1000),
                type: type, x: x, y: y, w: 140, h: 44,
                props: defaults(type)
            }, payload || {});
            this.elements.push(el);
            this.selectElement(el);
            this.flash('已添加 ' + type);
        },
        selectElement(el) {
            this.selectedId = el && el.id || null;
            this.selected = el || null;
        },
        onMove({ id, x, y }) {
            const el = this.elements.find(e => e.id === id);
            if (el) { el.x = x; el.y = y; }
        },
        removeSelected() {
            if (!this.selectedId) return;
            const i = this.elements.findIndex(e => e.id === this.selectedId);
            if (i >= 0) this.elements.splice(i, 1);
            this.selectedId = null; this.selected = null;
            this.flash('已删除元素');
        },
        updateProp(key, value) {
            if (this.selected && this.selected.props) this.selected.props[key] = value;
        },
        exportJson() {
            this.jsonText = JSON.stringify({ version: 1, elements: this.elements }, null, 2);
            this.showJson = true;
        },
        importJson() {
            try {
                const data = JSON.parse(this.jsonText);
                if (data && Array.isArray(data.elements)) {
                    this.elements = data.elements;
                    this.selectedId = null; this.selected = null;
                    this.flash('已导入 ' + data.elements.length + ' 个元素');
                } else throw new Error('格式不正确');
            } catch (e) { this.flash('导入失败：' + (e.message || e)); }
        },
        clearAll() {
            this.elements = []; this.selectedId = null; this.selected = null;
            this.flash('画布已清空');
        },
        flash(msg) {
            this.toast = msg;
            const self = this; setTimeout(() => { self.toast = ''; }, 2000);
        },
        previewStyle(el) {
            const p = el.props || {};
            if (el.type === 'text') return 'font-size:' + (p.size || 14) + 'px;color:' + (p.color || '#ddd');
            if (el.type === 'button') return 'background:' + (p.color || '#0066ff') + ';color:#fff;border-radius:5px;padding:6px 14px';
            if (el.type === 'divider') return 'width:100%;height:2px;background:#555';
            return '';
        },
        previewText(el) {
            const p = el.props || {};
            if (el.type === 'text') return p.text || '文本';
            if (el.type === 'button') return p.text || '按钮';
            if (el.type === 'input') return '';
            if (el.type === 'card') return (p.title || '卡片');
            if (el.type === 'image') return p.alt || '图片';
            return '';
        }
    },
    template: `
        <div class="builder-app">
            <div class="bd-toolbar">
                <h2>🧱 应用构建器</h2>
                <div class="bd-toolbar-actions">
                    <button class="face-btn small" @click="exportJson">导出 JSON</button>
                    <button class="face-btn small" @click="showJson=!showJson">{{ showJson ? '收起 JSON' : '导入 JSON' }}</button>
                    <button class="face-btn small" @click="clearAll">清空</button>
                </div>
            </div>
            <div v-if="toast" class="bd-toast">{{ toast }}</div>
            <div class="bd-body">
                <aside class="bd-palette">
                    <div class="bd-panel-title">元素面板</div>
                    <div class="bd-palette-item" v-for="it in palette" :key="it.type"
                         draggable="true" @dragstart="onDragStart($event, it)">
                        <span class="bd-palette-ico">{{ it.icon }}</span>{{ it.label }}
                    </div>
                    <div class="bd-tip">拖拽元素到右侧画布</div>
                </aside>
                <section class="bd-canvas-wrap">
                    <ui-drag-canvas :elements="elements" :selected-id="selectedId"
                                    @add="addElement" @select="selectElement" @move="onMove">
                        <template #item="{ element }">
                            <div :style="previewStyle(element)" class="bd-el">
                                <input v-if="element.type==='input'" :placeholder="(element.props||{}).placeholder || '请输入'" style="width:100%">
                                <span v-else>{{ previewText(element) }}</span>
                            </div>
                        </template>
                    </ui-drag-canvas>
                </section>
                <aside class="bd-props">
                    <div class="bd-panel-title">属性面板</div>
                    <div v-if="selected" class="bd-prop-form">
                        <div class="bd-prop-row"><label>类型</label><span>{{ selected.type }}</span></div>
                        <div class="bd-prop-row"><label>X</label><span>{{ selected.x }}</span></div>
                        <div class="bd-prop-row"><label>Y</label><span>{{ selected.y }}</span></div>
                        <div v-for="(v,k) in selected.props" :key="k" class="bd-prop-row">
                            <label>{{ k }}</label>
                            <input type="text" :value="v" @input="updateProp(k, $event.target.value)">
                        </div>
                        <button class="face-btn small" @click="removeSelected">删除元素</button>
                    </div>
                    <div v-else class="bd-empty">选中画布元素以编辑属性</div>
                </aside>
            </div>
            <div v-if="showJson" class="bd-json">
                <div class="bd-panel-title">JSON 定义</div>
                <textarea v-model="jsonText" rows="8"></textarea>
                <button class="face-btn small" @click="importJson">导入</button>
            </div>
        </div>
    `,
    style: `
        .builder-app { display:flex; flex-direction:column; height:100%; gap:8px; box-sizing:border-box; }
        .bd-toolbar { display:flex; align-items:center; justify-content:space-between; }
        .bd-toolbar h2 { margin:0; font-size:16px; color:var(--ui-ink,#ddd); }
        .bd-toolbar-actions { display:flex; gap:6px; }
        .bd-toast { padding:6px 12px; background:rgba(0,102,255,.12); color:#6ab; border-radius:6px; font-size:12px; }
        .bd-body { display:flex; gap:8px; flex:1; min-height:0; }
        .bd-palette, .bd-props { width:170px; flex-shrink:0; border:1px solid var(--ui-border,#333); border-radius:8px;
            padding:10px; overflow:auto; background:var(--ui-surface-1,#1a1a1a); }
        .bd-panel-title { font-size:12px; font-weight:600; color:var(--ui-ink-2,#aaa); margin-bottom:10px; }
        .bd-palette-item { display:flex; align-items:center; gap:8px; padding:8px 10px; margin-bottom:6px; border:1px solid var(--ui-border,#333);
            border-radius:6px; cursor:grab; font-size:13px; color:var(--ui-ink,#ddd); background:var(--ui-surface-2,#222); }
        .bd-palette-item:hover { border-color:var(--ui-accent,#0066ff); }
        .bd-palette-ico { display:inline-flex; width:20px; height:20px; align-items:center; justify-content:center;
            background:var(--ui-surface-3,#333); border-radius:4px; font-size:11px; }
        .bd-tip { font-size:11px; color:var(--ui-ink-2,#777); margin-top:10px; line-height:1.5; }
        .bd-canvas-wrap { flex:1; min-width:0; border:1px solid var(--ui-border,#333); border-radius:8px; overflow:hidden; }
        .bd-el { padding:4px 8px; }
        .bd-prop-row { display:flex; flex-direction:column; gap:3px; margin-bottom:8px; }
        .bd-prop-row label { font-size:11px; color:var(--ui-ink-2,#888); }
        .bd-prop-row span, .bd-prop-row input { font-size:12px; padding:5px 8px; border:1px solid var(--ui-border,#444);
            border-radius:4px; background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); }
        .bd-empty { font-size:12px; color:var(--ui-ink-2,#777); padding:12px 0; }
        .bd-json { border:1px solid var(--ui-border,#333); border-radius:8px; padding:10px; background:var(--ui-surface-1,#1a1a1a); }
        .bd-json textarea { width:100%; padding:8px; border:1px solid var(--ui-border,#444); border-radius:6px;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); font-family:monospace; font-size:12px; }
    `
};
