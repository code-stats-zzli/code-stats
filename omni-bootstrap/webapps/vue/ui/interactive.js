/**
 * 交互类：UiContextMenu / UiPopconfirm
 */

export const UiContextMenu = {
    name: 'ui-context-menu',
    props: {
        visible: { type: Boolean, default: false },
        x: { type: Number, default: 0 },
        y: { type: Number, default: 0 },
        items: { type: Array, default: () => [] }
    },
    methods: {
        close() { this.$emit('close'); },
        pick(it) {
            if (it.disabled || it.divider) return;
            this.$emit('select', it);
            this.close();
        }
    },
    template: `
    <div v-if="visible" class="sv-ctx-mask" @mousedown="close">
        <div class="sv-ctx" :style="{left: x + 'px', top: y + 'px'}" @mousedown.stop>
            <div v-for="(it, i) in items" :key="i"
                 :class="['sv-ctx-item', it.danger ? 'sv-ctx-danger' : '', it.disabled ? 'sv-ctx-disabled' : '', it.divider ? 'sv-ctx-divider' : '']"
                 @click="pick(it)">
                <span v-if="it.icon && !it.divider" class="sv-ctx-icon">{{it.icon}}</span>
                <span v-if="!it.divider">{{it.label}}</span>
            </div>
        </div>
    </div>`,
    style: `
    .sv-ctx-mask{position:fixed;inset:0;z-index:100000;background:transparent}
    .sv-ctx{position:fixed;background:#fff;border-radius:10px;box-shadow:0 8px 32px rgba(0,0,0,.18);border:1px solid rgba(0,102,255,.15);padding:4px 0;min-width:160px;max-width:280px;animation:sv-ctx-in .12s ease}
    @keyframes sv-ctx-in{from{opacity:0;transform:scale(.96)}to{opacity:1;transform:scale(1)}}
    .sv-ctx-item{padding:8px 16px;cursor:pointer;font-size:13px;color:#1e293b;display:flex;align-items:center;gap:8px;transition:.1s}
    .sv-ctx-item:hover{background:rgba(0,102,255,.1);color:#0066ff}
    .sv-ctx-icon{font-size:14px}
    .sv-ctx-danger{color:#ef4444}
    .sv-ctx-danger:hover{background:rgba(239,68,68,.1);color:#ef4444}
    .sv-ctx-disabled{opacity:.4;cursor:not-allowed;pointer-events:none}
    .sv-ctx-divider{height:1px;padding:0;margin:4px 0;background:#e2e8f0;cursor:default}
    .sv-ctx-divider:hover{background:#e2e8f0}
    `
};

export const UiPopconfirm = {
    name: 'ui-popconfirm',
    props: {
        title: { type: String, default: '确定执行该操作？' },
        confirmText: { type: String, default: '确定' },
        cancelText: { type: String, default: '取消' },
        type: { type: String, default: 'warning' }
    },
    data() { return { show: false }; },
    computed: {
        icon() {
            return this.type === 'warning' ? '⚠️' : this.type === 'error' ? '❌' : 'ℹ️';
        }
    },
    methods: {
        onConfirm() { this.show = false; this.$emit('confirm'); },
        onCancel() { this.show = false; this.$emit('cancel'); }
    },
    template: `
    <span class="sv-popconfirm-wrap">
        <span class="sv-popconfirm-trigger" @click="show = !show"><slot></slot></span>
        <span v-if="show" class="sv-popconfirm">
            <span class="sv-popconfirm-title">
                <span class="sv-popconfirm-icon">{{icon}}</span>
                <span>{{title}}</span>
            </span>
            <span class="sv-popconfirm-actions">
                <button class="sv-popconfirm-btn sv-popconfirm-cancel" @click="onCancel">{{cancelText}}</button>
                <button class="sv-popconfirm-btn sv-popconfirm-ok" @click="onConfirm">{{confirmText}}</button>
            </span>
        </span>
    </span>`,
    style: `
    .sv-popconfirm-wrap{position:relative;display:inline-block}
    .sv-popconfirm{position:absolute;top:100%;right:0;margin-top:6px;background:#fff;border:1px solid rgba(0,102,255,.2);border-radius:10px;padding:12px 14px;font-size:13px;box-shadow:0 8px 24px rgba(0,0,0,.12);z-index:9999;min-width:180px;max-width:280px;animation:sv-pop-in .12s ease}
    @keyframes sv-pop-in{from{opacity:0;transform:translateY(-4px)}to{opacity:1;transform:translateY(0)}}
    .sv-popconfirm-title{display:flex;gap:6px;align-items:flex-start;color:#1e293b;line-height:1.5;margin-bottom:10px}
    .sv-popconfirm-icon{flex-shrink:0}
    .sv-popconfirm-actions{display:flex;justify-content:flex-end;gap:8px}
    .sv-popconfirm-btn{padding:4px 12px;border-radius:6px;font-size:12px;cursor:pointer;border:1px solid #e2e8f0;background:#fff}
    .sv-popconfirm-cancel{color:#64748b}
    .sv-popconfirm-cancel:hover{background:#f8fafc}
    .sv-popconfirm-ok{background:#0066ff;color:#fff;border-color:#0066ff}
    .sv-popconfirm-ok:hover{background:#0050cc}
    `
};