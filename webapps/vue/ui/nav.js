// Menu / Breadcrumb / Dropdown / Steps / Anchor
export const UiMenu = {
    props: { modelValue: [String, Number], items: { type: Array, default: () => [] }, mode: { type: String, default: 'horizontal' } },
    template: `<ul class="sv-menu" :class="'sv-menu-'+mode"><li v-for="(it, i) in items" :key="i" class="sv-menu-item" :class="{active: modelValue===it.name}" @click="$emit('update:modelValue', it.name); $emit('select', it)">{{it.icon}} {{it.label || it.name}}</li></ul>`,
    style: `.sv-menu { list-style:none; padding:0; margin:0; display:flex; gap:4px; }
.sv-menu-vertical { flex-direction:column; }
.sv-menu-item { padding:8px 16px; border-radius:8px; cursor:pointer; font-size:14px; color:#64748b; transition:0.15s; }
.sv-menu-item:hover { background:rgba(0,102,255,0.08); color:#0066ff; }
.sv-menu-item.active { background:#0066ff; color:#fff; }`
};

export const UiBreadcrumb = {
    props: { items: { type: Array, default: () => [] }, separator: { type: String, default: '/' } },
    template: `<nav class="sv-breadcrumb"><template v-for="(it, i) in items" :key="i"><span class="sv-breadcrumb-item" :class="{'is-link': i < items.length - 1}">{{it.label || it}}</span><span v-if="i < items.length - 1" class="sv-breadcrumb-sep">{{separator}}</span></template></nav>`,
    style: `.sv-breadcrumb { font-size:13px; color:#64748b; display:flex; align-items:center; gap:6px; }
.sv-breadcrumb-item.is-link { color:#0066ff; cursor:pointer; }
.sv-breadcrumb-sep { color:#cbd5e1; }`
};

export const UiDropdown = {
    props: { items: { type: Array, default: () => [] }, trigger: { type: String, default: 'click' } },
    data() { return { show: false }; },
    template: `<div class="sv-dd" @mouseleave="trigger==='hover'&&(show=false)"><span @click="trigger==='click'&&(show=!show)" @mouseenter="trigger==='hover'&&(show=true)"><slot></slot></span><div v-if="show" class="sv-dd-panel"><div v-for="(it, i) in items" :key="i" class="sv-dd-item" @click="pick(it)">{{it.label || it}}</div></div></div>`,
    methods: { pick(it) { this.$emit('command', it); this.show = false; } },
    style: `.sv-dd { position:relative; display:inline-block; }
.sv-dd-panel { position:absolute; top:100%; left:0; margin-top:4px; background:#fff; border:1px solid #e2e8f0; border-radius:8px; box-shadow:0 8px 24px rgba(0,0,0,0.1); min-width:120px; z-index:10000; padding:4px 0; }
.sv-dd-item { padding:6px 14px; cursor:pointer; font-size:13px; }
.sv-dd-item:hover { background:rgba(0,102,255,0.1); color:#0066ff; }`
};

export const UiSteps = {
    props: { active: { type: Number, default: 0 }, items: { type: Array, default: () => [] } },
    template: `<div class="sv-steps"><div v-for="(it, i) in items" :key="i" class="sv-step" :class="{active: i===active, done: i<active}"><span class="sv-step-num">{{i+1}}</span><span class="sv-step-title">{{it.title || it}}</span><span v-if="i<items.length-1" class="sv-step-line"></span></div></div>`,
    style: `.sv-steps { display:flex; align-items:center; gap:0; }
.sv-step { display:flex; align-items:center; gap:8px; color:#94a3b8; flex-shrink:0; }
.sv-step.active { color:#0066ff; } .sv-step.done { color:#22c55e; }
.sv-step-num { width:24px; height:24px; border-radius:50%; background:#e2e8f0; color:#fff; display:flex; align-items:center; justify-content:center; font-size:12px; }
.sv-step.active .sv-step-num { background:#0066ff; }
.sv-step.done .sv-step-num { background:#22c55e; }
.sv-step-title { font-size:13px; }
.sv-step-line { flex:1; min-width:40px; height:1px; background:#e2e8f0; margin:0 12px; }`
};

export const UiAnchor = {
    props: { items: { type: Array, default: () => [] } },
    template: `<nav class="sv-anchor"><a v-for="(it, i) in items" :key="i" class="sv-anchor-item" :href="'#'+it.id" @click.prevent="go(it.id)">{{it.label || it.id}}</a></nav>`,
    methods: { go(id) { const el = document.getElementById(id); if (el) el.scrollIntoView({ behavior: 'smooth' }); } },
    style: `.sv-anchor { display:flex; flex-direction:column; gap:4px; }
.sv-anchor-item { padding:4px 8px; font-size:13px; color:#64748b; text-decoration:none; border-radius:4px; }
.sv-anchor-item:hover { background:rgba(0,102,255,0.1); color:#0066ff; }`
};