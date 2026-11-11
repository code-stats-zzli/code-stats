// Button / Icon / Link / Divider / Tag / Badge
export const UiButton = {
    props: { type: { type: String, default: 'default' }, size: { type: String, default: 'default' }, disabled: Boolean, loading: Boolean, block: Boolean },
    template: `<button class="sv-btn" :class="['sv-btn-'+type, 'sv-btn-'+size, block?'sv-btn-block':'', disabled||loading?'sv-btn-disabled':'']" :disabled="disabled||loading" @click="$emit('click', $event)"><span v-if="loading" class="sv-btn-loading">⟳</span><slot></slot></button>`,
    style: `.sv-btn { display:inline-flex; align-items:center; justify-content:center; gap:6px; padding:6px 16px; border-radius:8px; border:1px solid #d1d5db; background:#fff; color:#1e293b; cursor:pointer; font-size:14px; transition:0.15s; }
.sv-btn:hover { border-color:#0066ff; color:#0066ff; }
.sv-btn-primary { background:#0066ff; color:#fff; border-color:#0066ff; }
.sv-btn-primary:hover { background:#0050cc; color:#fff; }
.sv-btn-success { background:#22c55e; color:#fff; border-color:#22c55e; }
.sv-btn-danger  { background:#ef4444; color:#fff; border-color:#ef4444; }
.sv-btn-warning { background:#f59e0b; color:#fff; border-color:#f59e0b; }
.sv-btn-text { border:none; background:transparent; color:#0066ff; padding:2px 6px; }
.sv-btn-small { padding:2px 10px; font-size:12px; }
.sv-btn-large { padding:10px 24px; font-size:16px; }
.sv-btn-block { width:100%; }
.sv-btn-disabled { opacity:0.55; cursor:not-allowed; }
.sv-btn-loading { display:inline-block; animation:sv-spin 1s linear infinite; }
@keyframes sv-spin { to { transform: rotate(360deg); } }`
};

export const UiIcon = {
    props: { name: { type: String, default: '★' }, size: { type: Number, default: 16 }, color: { type: String, default: 'inherit' } },
    template: `<span class="sv-icon" :style="{fontSize:size+'px',color}">{{name}}</span>`,
    style: `.sv-icon { display:inline-flex; align-items:center; justify-content:center; line-height:1; }`
};

export const UiLink = {
    props: { type: { type: String, default: 'default' }, href: { type: String, default: '#' }, underline: Boolean, disabled: Boolean },
    template: `<a class="sv-link" :class="['sv-link-'+type, underline?'sv-link-u':'', disabled?'sv-link-disabled':'']" :href="href" @click="$emit('click', $event)"><slot></slot></a>`,
    style: `.sv-link { color:#0066ff; cursor:pointer; text-decoration:none; }
.sv-link:hover { opacity:0.8; }
.sv-link-u { text-decoration:underline; }
.sv-link-default { color:#0066ff; }
.sv-link-danger { color:#ef4444; }
.sv-link-success { color:#22c55e; }
.sv-link-disabled { opacity:0.5; cursor:not-allowed; pointer-events:none; }`
};

export const UiDivider = {
    props: { direction: { type: String, default: 'horizontal' }, dashed: Boolean, contentPosition: { type: String, default: 'center' } },
    template: `<div class="sv-divider" :class="['sv-divider-'+direction, dashed?'sv-divider-dashed':'', 'sv-divider-'+contentPosition]"><span class="sv-divider-inner"><slot></slot></span></div>`,
    style: `.sv-divider-horizontal { display:flex; align-items:center; margin:16px 0; color:#94a3b8; font-size:12px; }
.sv-divider-horizontal::before, .sv-divider-horizontal::after { content:''; flex:1; border-top:1px solid #e2e8f0; }
.sv-divider-horizontal .sv-divider-inner { padding:0 12px; }
.sv-divider-horizontal.sv-divider-left::before { max-width:60px; }
.sv-divider-horizontal.sv-divider-right::after { max-width:60px; }
.sv-divider-dashed::before, .sv-divider-dashed::after { border-style:dashed; }
.sv-divider-vertical { display:inline-block; width:1px; height:1em; background:#e2e8f0; margin:0 8px; vertical-align:middle; }
.sv-divider-vertical .sv-divider-inner { display:none; }`
};

export const UiTag = {
    props: { type: { type: String, default: 'default' }, closable: Boolean, effect: { type: String, default: 'light' } },
    template: `<span class="sv-tag" :class="['sv-tag-'+type, 'sv-tag-'+effect]"><slot></slot><span v-if="closable" class="sv-tag-x" @click="$emit('close', $event)">×</span></span>`,
    style: `.sv-tag { display:inline-flex; align-items:center; padding:1px 10px; border-radius:10px; font-size:12px; margin:2px; }
.sv-tag-default { background:rgba(0,102,255,0.1); color:#0066ff; border:1px solid rgba(0,102,255,0.3); }
.sv-tag-success { background:#d4f4dd; color:#1a7f37; }
.sv-tag-warning { background:#fef3c7; color:#b45309; }
.sv-tag-danger  { background:#fee2e2; color:#c62828; }
.sv-tag-info    { background:#e2e8f0; color:#57606a; }
.sv-tag-x { margin-left:4px; cursor:pointer; }`
};

export const UiBadge = {
    props: { value: [String, Number], max: { type: Number, default: 99 }, isDot: Boolean, hidden: Boolean, type: { type: String, default: 'danger' } },
    template: `<span class="sv-badge-wrap"><slot></slot><span v-if="!hidden" class="sv-badge" :class="['sv-badge-'+type, isDot?'sv-badge-dot':'']">{{isDot?'':(typeof value==='number'&&value>max?max+'+':value)}}</span></span>`,
    style: `.sv-badge-wrap { position:relative; display:inline-flex; }
.sv-badge { position:absolute; top:-6px; right:-10px; min-width:16px; height:16px; padding:0 4px; border-radius:8px; background:#ef4444; color:#fff; font-size:10px; line-height:16px; text-align:center; }
.sv-badge-dot { min-width:8px; width:8px; height:8px; padding:0; top:-4px; right:-4px; border-radius:50%; }
.sv-badge-success { background:#22c55e; }
.sv-badge-warning { background:#f59e0b; }
.sv-badge-info    { background:#64748b; }`
};