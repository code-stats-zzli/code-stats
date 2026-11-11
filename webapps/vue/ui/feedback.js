// Modal / Drawer / Popover / Tooltip / Alert / Progress / Spin / Skeleton / Empty / Result / Message / Notification
export const UiModal = {
    props: { modelValue: Boolean, title: String, width: { type: String, default: '500px' }, closeOnClickModal: { type: Boolean, default: true } },
    template: `<div v-if="modelValue" class="sv-modal-mask" @click.self="onMaskClick"><div class="sv-modal" :style="{width}"><div class="sv-modal-head">{{title}}<span class="sv-modal-close" @click="close">×</span></div><div class="sv-modal-body"><slot></slot></div><div class="sv-modal-foot"><slot name="footer"><button class="sv-btn" @click="close">取消</button><button class="sv-btn sv-btn-primary" @click="$emit('confirm')">确定</button></slot></div></div></div>`,
    methods: { close() { this.$emit('update:modelValue', false); this.$emit('close'); }, onMaskClick() { if (this.closeOnClickModal) this.close(); } },
    style: `.sv-modal-mask { position:fixed; inset:0; background:rgba(0,0,0,0.5); backdrop-filter:blur(4px); display:flex; align-items:center; justify-content:center; z-index:10000; }
.sv-modal { background:#fff; border-radius:12px; max-height:85vh; display:flex; flex-direction:column; box-shadow:0 20px 60px rgba(0,0,0,0.3); }
.sv-modal-head { padding:16px 20px; border-bottom:1px solid #e2e8f0; font-weight:600; display:flex; justify-content:space-between; align-items:center; }
.sv-modal-close { cursor:pointer; font-size:20px; color:#94a3b8; line-height:1; }
.sv-modal-close:hover { color:#ef4444; }
.sv-modal-body { padding:20px; overflow-y:auto; flex:1; }
.sv-modal-foot { padding:12px 20px; border-top:1px solid #e2e8f0; display:flex; justify-content:flex-end; gap:8px; }`
};

export const UiDrawer = {
    props: { modelValue: Boolean, title: String, direction: { type: String, default: 'right' }, size: { type: String, default: '400px' } },
    template: `<div v-if="modelValue" class="sv-drawer-mask" @click.self="close"><div class="sv-drawer" :class="'sv-drawer-'+direction" :style="style"><div class="sv-drawer-head">{{title}}<span class="sv-drawer-close" @click="close">×</span></div><div class="sv-drawer-body"><slot></slot></div></div></div>`,
    computed: { style() { const s = {}; if (this.direction === 'left' || this.direction === 'right') s.width = this.size; else s.height = this.size; return s; } },
    methods: { close() { this.$emit('update:modelValue', false); } },
    style: `.sv-drawer-mask { position:fixed; inset:0; background:rgba(0,0,0,0.5); z-index:10000; }
.sv-drawer { position:absolute; background:#fff; display:flex; flex-direction:column; box-shadow:0 10px 40px rgba(0,0,0,0.2); }
.sv-drawer-right { right:0; top:0; bottom:0; }
.sv-drawer-left { left:0; top:0; bottom:0; }
.sv-drawer-top { top:0; left:0; right:0; }
.sv-drawer-bottom { bottom:0; left:0; right:0; }
.sv-drawer-head { padding:16px 20px; border-bottom:1px solid #e2e8f0; font-weight:600; display:flex; justify-content:space-between; }
.sv-drawer-close { cursor:pointer; font-size:20px; color:#94a3b8; }
.sv-drawer-body { padding:20px; overflow-y:auto; flex:1; }`
};

export const UiTooltip = {
    props: { content: String, placement: { type: String, default: 'top' } },
    data() { return { show: false }; },
    template: `<span class="sv-tip" @mouseenter="show=true" @mouseleave="show=false"><slot></slot><span v-if="show" class="sv-tip-popup" :class="'sv-tip-'+placement">{{content}}</span></span>`,
    style: `.sv-tip { position:relative; display:inline-block; }
.sv-tip-popup { position:absolute; background:rgba(30,41,59,0.95); color:#fff; padding:6px 10px; border-radius:6px; font-size:12px; white-space:nowrap; z-index:10000; pointer-events:none; }
.sv-tip-top { bottom:100%; left:50%; transform:translate(-50%,-6px); }
.sv-tip-bottom { top:100%; left:50%; transform:translate(-50%,6px); }
.sv-tip-left { right:100%; top:50%; transform:translate(-6px,-50%); }
.sv-tip-right { left:100%; top:50%; transform:translate(6px,-50%); }`
};

export const UiPopover = {
    props: { content: String, trigger: { type: String, default: 'click' }, placement: { type: String, default: 'bottom' } },
    data() { return { show: false }; },
    template: `<span class="sv-popover-wrap" @click="trigger==='click'&&(show=!show)" @mouseenter="trigger==='hover'&&(show=true)" @mouseleave="trigger==='hover'&&(show=false)"><slot name="reference"><slot></slot></slot><div v-if="show" class="sv-popover" :class="'sv-popover-'+placement"><slot name="content">{{content}}</slot></div></span>`,
    style: `.sv-popover-wrap { position:relative; display:inline-block; }
.sv-popover { position:absolute; background:#fff; border:1px solid #e2e8f0; border-radius:8px; padding:10px 12px; font-size:13px; box-shadow:0 8px 24px rgba(0,0,0,0.1); z-index:10000; min-width:120px; }
.sv-popover-bottom { top:100%; left:50%; transform:translate(-50%,6px); }
.sv-popover-top { bottom:100%; left:50%; transform:translate(-50%,-6px); }
.sv-popover-left { right:100%; top:50%; transform:translate(-6px,-50%); }
.sv-popover-right { left:100%; top:50%; transform:translate(6px,-50%); }`
};

export const UiAlert = {
    props: { title: String, type: { type: String, default: 'info' }, closable: Boolean, showIcon: Boolean, description: String },
    data() { return { closed: false }; },
    template: `<div v-if="!closed" class="sv-alert" :class="'sv-alert-'+type"><span class="sv-alert-icon" v-if="showIcon">{{icon}}</span><div class="sv-alert-body"><div class="sv-alert-title" v-if="title">{{title}}</div><div class="sv-alert-desc" v-if="description">{{description}}</div><slot></slot></div><span v-if="closable" class="sv-alert-close" @click="closed=true; $emit('close')">×</span></div>`,
    computed: { icon() { return { info: 'ℹ️', success: '✅', warning: '⚠️', error: '❌' }[this.type] || 'ℹ️'; } },
    style: `.sv-alert { display:flex; gap:10px; padding:10px 14px; border-radius:8px; font-size:13px; align-items:flex-start; }
.sv-alert-info    { background:#e0f2fe; color:#075985; border-left:3px solid #0284c7; }
.sv-alert-success { background:#d4f4dd; color:#1a7f37; border-left:3px solid #22c55e; }
.sv-alert-warning { background:#fef3c7; color:#92400e; border-left:3px solid #f59e0b; }
.sv-alert-error   { background:#fee2e2; color:#991b1b; border-left:3px solid #ef4444; }
.sv-alert-title { font-weight:600; margin-bottom:2px; }
.sv-alert-desc { font-size:12px; opacity:0.85; }
.sv-alert-close { cursor:pointer; margin-left:auto; }`
};

export const UiProgress = {
    props: { percentage: { type: Number, default: 0 }, type: { type: String, default: 'line' }, status: String, showText: { type: Boolean, default: true }, strokeWidth: { type: Number, default: 6 } },
    computed: {
        statusClass() {
            if (this.status) return 'sv-prog-' + this.status;
            if (this.percentage >= 100) return 'sv-prog-success';
            if (this.percentage >= 80) return 'sv-prog-warning';
            return 'sv-prog-default';
        }
    },
    template: `<div class="sv-prog" :class="'sv-prog-'+type"><div class="sv-prog-bar"><div class="sv-prog-inner" :class="statusClass" :style="{width:percentage+'%'}"></div></div><span class="sv-prog-text" v-if="showText">{{percentage}}%</span></div>`,
    style: `.sv-prog { display:flex; align-items:center; gap:10px; }
.sv-prog-bar { flex:1; height:8px; background:#e2e8f0; border-radius:4px; overflow:hidden; }
.sv-prog-inner { height:100%; border-radius:4px; transition:width 0.3s; }
.sv-prog-default { background:#0066ff; }
.sv-prog-success { background:#22c55e; }
.sv-prog-warning { background:#f59e0b; }
.sv-prog-danger  { background:#ef4444; }
.sv-prog-text { font-size:12px; color:#64748b; min-width:36px; text-align:right; }`
};

export const UiSpin = {
    props: { size: { type: Number, default: 24 }, tip: String, spinning: { type: Boolean, default: true } },
    template: `<div class="sv-spin" v-show="spinning"><div class="sv-spin-ani" :style="{width:size+'px',height:size+'px'}"></div><span class="sv-spin-tip" v-if="tip">{{tip}}</span></div>`,
    style: `.sv-spin { display:inline-flex; flex-direction:column; align-items:center; gap:6px; }
.sv-spin-ani { border:3px solid rgba(0,102,255,0.2); border-top-color:#0066ff; border-radius:50%; animation:sv-spin 1s linear infinite; }
.sv-spin-tip { font-size:12px; color:#0066ff; }
@keyframes sv-spin { to { transform: rotate(360deg); } }`
};

export const UiSkeleton = {
    props: { rows: { type: Number, default: 3 }, animated: { type: Boolean, default: true }, loading: { type: Boolean, default: true } },
    template: `<div v-if="loading" class="sv-skeleton" :class="{animated}"><div v-for="i in rows" :key="i" class="sv-skeleton-row"></div></div><slot v-else></slot>`,
    style: `.sv-skeleton { padding:12px 0; }
.sv-skeleton-row { height:14px; background:#e2e8f0; border-radius:4px; margin-bottom:10px; }
.sv-skeleton.animated .sv-skeleton-row { background:linear-gradient(90deg, #e2e8f0, #f8fafc, #e2e8f0); background-size:200% 100%; animation:sv-skel 1.4s ease-in-out infinite; }
@keyframes sv-skel { 0% { background-position: 200% 0; } 100% { background-position: -200% 0; } }`
};

export const UiEmpty = {
    props: { description: { type: String, default: '暂无数据' } },
    template: `<div class="sv-empty"><div class="sv-empty-icon">📭</div><div class="sv-empty-desc">{{description}}</div><slot></slot></div>`,
    style: `.sv-empty { padding:40px 20px; text-align:center; color:#94a3b8; }
.sv-empty-icon { font-size:48px; margin-bottom:12px; }
.sv-empty-desc { font-size:14px; }`
};

export const UiResult = {
    props: { status: { type: String, default: 'info' }, title: String, subTitle: String },
    computed: { icon() { return { success: '✅', error: '❌', warning: '⚠️', info: 'ℹ️' }[this.status] || 'ℹ️'; } },
    template: `<div class="sv-result"><div class="sv-result-icon">{{icon}}</div><div class="sv-result-title">{{title}}</div><div class="sv-result-sub">{{subTitle}}</div><div class="sv-result-extra"><slot></slot></div></div>`,
    style: `.sv-result { text-align:center; padding:40px 20px; }
.sv-result-icon { font-size:64px; }
.sv-result-title { font-size:20px; font-weight:600; color:#1e293b; margin-top:12px; }
.sv-result-sub { color:#64748b; font-size:13px; margin-top:6px; }
.sv-result-extra { margin-top:20px; }`
};

// ---- 全局 API：Message / Notification ----
function ensureContainer(id) {
    let c = document.getElementById(id);
    if (!c) { c = document.createElement('div'); c.id = id; c.style.cssText = 'position:fixed;top:20px;left:50%;transform:translateX(-50%);z-index:99999;display:flex;flex-direction:column;gap:8px;align-items:center;'; document.body.appendChild(c); }
    return c;
}
export const Message = {
    show(text, type = 'info', duration = 3000) {
        const c = ensureContainer('__sv_msg_container__');
        const el = document.createElement('div');
        el.textContent = text;
        el.style.cssText = `padding:10px 18px;border-radius:8px;color:#fff;font-size:14px;box-shadow:0 4px 16px rgba(0,0,0,0.2);background:${{info:'#0066ff',success:'#22c55e',warning:'#f59e0b',error:'#ef4444'}[type]};`;
        c.appendChild(el);
        setTimeout(() => { el.style.transition = 'opacity 0.3s'; el.style.opacity = 0; setTimeout(() => el.remove(), 300); }, duration);
    },
    info(t, d) { this.show(t, 'info', d); },
    success(t, d) { this.show(t, 'success', d); },
    warning(t, d) { this.show(t, 'warning', d); },
    error(t, d) { this.show(t, 'error', d); }
};
export const Notification = {
    show({ title, message, type = 'info', duration = 4000 }) {
        const c = ensureContainer('__sv_notify_container__');
        const el = document.createElement('div');
        el.innerHTML = `<div style="font-weight:600;margin-bottom:4px;">${title || ''}</div><div style="font-size:13px;opacity:0.9;">${message || ''}</div>`;
        el.style.cssText = `padding:12px 18px;border-radius:10px;color:#fff;min-width:260px;box-shadow:0 8px 24px rgba(0,0,0,0.2);background:${{info:'#0066ff',success:'#22c55e',warning:'#f59e0b',error:'#ef4444'}[type]};animation:sv-nf 0.3s ease;`;
        c.appendChild(el);
        setTimeout(() => { el.style.transition = 'opacity 0.3s'; el.style.opacity = 0; setTimeout(() => el.remove(), 300); }, duration);
    }
};