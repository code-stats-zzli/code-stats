// Input / InputNumber / Select / Checkbox / Radio / Switch / Slider / Upload
export const UiInput = {
    props: { modelValue: [String, Number], placeholder: String, type: { type: String, default: 'text' }, disabled: Boolean, clearable: Boolean, size: { type: String, default: 'default' } },
    emits: ['update:modelValue', 'change'],
    template: `<div class="sv-input-wrap" :class="['sv-input-'+size, disabled?'sv-input-disabled':'']"><input :value="modelValue" :placeholder="placeholder" :type="type" :disabled="disabled" @input="onInput" @change="onChange" class="sv-input"/><span v-if="clearable && modelValue" class="sv-input-clear" @click="clear">×</span></div>`,
    methods: {
        onInput(e) { this.$emit('update:modelValue', e.target.value); this.$emit('input', e.target.value); },
        onChange(e) { this.$emit('change', e.target.value); },
        clear() { this.$emit('update:modelValue', ''); this.$emit('input', ''); }
    },
    style: `.sv-input-wrap { position:relative; display:inline-block; width:100%; }
.sv-input { width:100%; padding:6px 12px; border:1px solid #d1d5db; border-radius:6px; background:#fff; font-size:14px; outline:none; transition:0.15s; box-sizing:border-box; }
.sv-input:focus { border-color:#0066ff; box-shadow:0 0 0 2px rgba(0,102,255,0.15); }
.sv-input-clear { position:absolute; right:8px; top:50%; transform:translateY(-50%); cursor:pointer; color:#94a3b8; }
.sv-input-small .sv-input { padding:2px 8px; font-size:12px; }
.sv-input-large .sv-input { padding:10px 16px; font-size:16px; }
.sv-input-disabled .sv-input { background:#f1f5f9; cursor:not-allowed; }`
};

export const UiInputNumber = {
    props: { modelValue: Number, min: Number, max: Number, step: { type: Number, default: 1 }, disabled: Boolean },
    template: `<div class="sv-number" :class="disabled?'sv-number-disabled':''"><button @click="change(-1)" :disabled="disabled">−</button><input :value="modelValue" type="number" @input="onInput" @change="onChange" :disabled="disabled"/><button @click="change(1)" :disabled="disabled">+</button></div>`,
    methods: {
        clamp(v) { if (this.min != null && v < this.min) v = this.min; if (this.max != null && v > this.max) v = this.max; return v; },
        onInput(e) { const v = e.target.value === '' ? null : Number(e.target.value); this.$emit('update:modelValue', v); this.$emit('input', v); },
        onChange(e) { const v = e.target.value === '' ? null : this.clamp(Number(e.target.value)); e.target.value = v ?? ''; this.$emit('update:modelValue', v); this.$emit('change', v); },
        change(dir) { const v = this.clamp((this.modelValue || 0) + dir * this.step); this.$emit('update:modelValue', v); this.$emit('change', v); }
    },
    style: `.sv-number { display:inline-flex; align-items:center; border:1px solid #d1d5db; border-radius:6px; overflow:hidden; }
.sv-number button { width:28px; height:28px; border:none; background:#f8fafc; cursor:pointer; }
.sv-number button:hover { background:#e2e8f0; }
.sv-number input { width:60px; padding:4px 8px; border:none; outline:none; text-align:center; }
.sv-number-disabled { opacity:0.55; }`
};

export const UiSelect = {
    props: { modelValue: [String, Number], options: { type: Array, default: () => [] }, placeholder: { type: String, default: '请选择' }, disabled: Boolean, clearable: Boolean },
    data() { return { open: false }; },
    template: `<div class="sv-select" :class="[open?'sv-select-open':'', disabled?'sv-select-disabled':'']" @click="toggle"><span v-if="displayValue" class="sv-select-val">{{displayValue}}</span><span v-else class="sv-select-ph">{{placeholder}}</span><span class="sv-select-arrow">▾</span><div v-if="open" class="sv-select-panel" @click.stop><div v-for="(opt, i) in options" :key="i" class="sv-select-opt" :class="{active: opt.value===modelValue}" @click="pick(opt)">{{opt.label || opt.text || opt}}</div></div></div>`,
    computed: { displayValue() { const o = this.options.find(o => (o.value ?? o) === this.modelValue); return o ? (o.label ?? o.text ?? o) : (this.modelValue ?? ''); } },
    methods: {
        toggle() { if (!this.disabled) this.open = !this.open; },
        pick(opt) { const v = opt.value ?? opt; this.$emit('update:modelValue', v); this.$emit('change', v); this.open = false; }
    },
    style: `.sv-select { position:relative; display:inline-block; min-width:140px; padding:6px 28px 6px 12px; border:1px solid #d1d5db; border-radius:6px; background:#fff; cursor:pointer; user-select:none; }
.sv-select-ph { color:#94a3b8; } .sv-select-arrow { position:absolute; right:10px; top:50%; transform:translateY(-50%); font-size:10px; }
.sv-select-panel { position:absolute; left:0; top:100%; margin-top:4px; z-index:100; background:#fff; border:1px solid #e2e8f0; border-radius:6px; box-shadow:0 8px 24px rgba(0,0,0,0.1); min-width:100%; max-height:220px; overflow-y:auto; }
.sv-select-opt { padding:6px 12px; cursor:pointer; font-size:13px; }
.sv-select-opt:hover, .sv-select-opt.active { background:rgba(0,102,255,0.1); color:#0066ff; }
.sv-select-disabled { opacity:0.5; cursor:not-allowed; }`
};

export const UiCheckbox = {
    props: { modelValue: [Boolean, Array], value: null, label: String, disabled: Boolean },
    template: `<label class="sv-checkbox" :class="disabled?'disabled':''"><input type="checkbox" :checked="checked" :disabled="disabled" @change="onChange"/><span>{{label || value}}</span></label>`,
    computed: { checked() { return Array.isArray(this.modelValue) ? this.modelValue.indexOf(this.value) > -1 : !!this.modelValue; } },
    methods: {
        onChange(e) {
            let v;
            if (Array.isArray(this.modelValue)) {
                const arr = this.modelValue.slice();
                if (e.target.checked) arr.push(this.value); else { const i = arr.indexOf(this.value); if (i >= 0) arr.splice(i, 1); }
                v = arr;
            } else v = e.target.checked;
            this.$emit('update:modelValue', v); this.$emit('change', v);
        }
    },
    style: `.sv-checkbox { display:inline-flex; align-items:center; gap:6px; cursor:pointer; font-size:14px; }
.sv-checkbox input { cursor:pointer; }
.sv-checkbox.disabled { opacity:0.5; cursor:not-allowed; }`
};

export const UiRadio = {
    props: { modelValue: [String, Number], value: null, label: String, disabled: Boolean },
    template: `<label class="sv-radio" :class="disabled?'disabled':''"><input type="radio" :value="value" :checked="modelValue===value" :disabled="disabled" @change="onChange"/><span>{{label || value}}</span></label>`,
    methods: { onChange() { this.$emit('update:modelValue', this.value); this.$emit('change', this.value); } },
    style: `.sv-radio { display:inline-flex; align-items:center; gap:6px; cursor:pointer; font-size:14px; }
.sv-radio.disabled { opacity:0.5; cursor:not-allowed; }`
};

export const UiSwitch = {
    props: { modelValue: Boolean, activeText: String, inactiveText: String, disabled: Boolean },
    template: `<span class="sv-switch" :class="[modelValue?'sv-switch-on':'', disabled?'disabled':'']" @click="toggle"><span class="sv-switch-inner"></span><span class="sv-switch-text">{{modelValue ? activeText : inactiveText}}</span></span>`,
    methods: { toggle() { if (!this.disabled) { const v = !this.modelValue; this.$emit('update:modelValue', v); this.$emit('change', v); } } },
    style: `.sv-switch { display:inline-flex; align-items:center; gap:6px; cursor:pointer; user-select:none; }
.sv-switch-inner { position:relative; width:40px; height:20px; background:#cbd5e1; border-radius:10px; transition:0.2s; }
.sv-switch-inner::after { content:''; position:absolute; top:2px; left:2px; width:16px; height:16px; background:#fff; border-radius:50%; transition:0.2s; }
.sv-switch-on .sv-switch-inner { background:#0066ff; }
.sv-switch-on .sv-switch-inner::after { left:22px; }
.sv-switch-text { font-size:13px; }
.sv-switch.disabled { opacity:0.5; cursor:not-allowed; }`
};

export const UiSlider = {
    props: { modelValue: { type: Number, default: 0 }, min: { type: Number, default: 0 }, max: { type: Number, default: 100 }, step: { type: Number, default: 1 }, showValue: Boolean, disabled: Boolean },
    template: `<div class="sv-slider" :class="disabled?'disabled':''"><div class="sv-slider-track" ref="track" @click="onClick"><div class="sv-slider-fill" :style="{width:pct+'%'}"></div><div class="sv-slider-thumb" :style="{left:pct+'%'}" @mousedown="onDown"></div></div><span v-if="showValue" class="sv-slider-val">{{modelValue}}</span></div>`,
    computed: { pct() { return ((this.modelValue - this.min) / (this.max - this.min)) * 100; } },
    methods: {
        onClick(e) { if (this.disabled) return; const r = this.$refs.track.getBoundingClientRect(); this._set(((e.clientX - r.left) / r.width)); },
        onDown(e) {
            if (this.disabled) return;
            const move = ev => { const r = this.$refs.track.getBoundingClientRect(); this._set((ev.clientX - r.left) / r.width); };
            const up = () => { document.removeEventListener('mousemove', move); document.removeEventListener('mouseup', up); };
            document.addEventListener('mousemove', move); document.addEventListener('mouseup', up);
        },
        _set(ratio) {
            let v = this.min + Math.round((this.max - this.min) * Math.max(0, Math.min(1, ratio)) / this.step) * this.step;
            v = Math.max(this.min, Math.min(this.max, v));
            this.$emit('update:modelValue', v); this.$emit('change', v);
        }
    },
    style: `.sv-slider { display:flex; align-items:center; gap:12px; }
.sv-slider-track { position:relative; flex:1; height:6px; background:#e2e8f0; border-radius:3px; cursor:pointer; }
.sv-slider-fill { position:absolute; left:0; top:0; height:100%; background:#0066ff; border-radius:3px; }
.sv-slider-thumb { position:absolute; top:50%; transform:translate(-50%,-50%); width:16px; height:16px; background:#fff; border:2px solid #0066ff; border-radius:50%; }
.sv-slider-val { font-size:13px; color:#0066ff; min-width:32px; }
.sv-slider.disabled { opacity:0.5; cursor:not-allowed; }`
};

export const UiUpload = {
    props: { action: String, accept: String, multiple: Boolean, autoUpload: { type: Boolean, default: true }, maxSize: Number },
    data() { return { files: [] }; },
    template: `<div class="sv-upload"><label class="sv-upload-btn"><input type="file" style="display:none" :accept="accept" :multiple="multiple" @change="onPick"/><slot>点击上传</slot></label><ul v-if="files.length" class="sv-upload-list"><li v-for="(f, i) in files" :key="i">{{f.name}} <a @click.prevent="remove(i)">删除</a></li></ul></div>`,
    methods: {
        onPick(e) {
            const fs = Array.from(e.target.files || []);
            fs.forEach(f => {
                if (this.maxSize && f.size > this.maxSize) { this.$emit('error', { file: f, message: '文件过大' }); return; }
                this.files.push(f);
                this.$emit('change', f);
                if (this.autoUpload && this.action) this._upload(f);
            });
            e.target.value = '';
        },
        async _upload(file) {
            if (!this.action) return;
            const fd = new FormData(); fd.append('file', file);
            try { const res = await fetch(this.action, { method: 'POST', body: fd }); const data = await res.json(); this.$emit('success', data); }
            catch (err) { this.$emit('error', err); }
        },
        remove(i) { this.files.splice(i, 1); this.$emit('remove', i); }
    },
    style: `.sv-upload-btn { display:inline-block; padding:6px 16px; border:1px dashed #0066ff; border-radius:6px; color:#0066ff; cursor:pointer; }
.sv-upload-list { list-style:none; padding:0; margin-top:8px; }
.sv-upload-list li { padding:4px 0; font-size:13px; }`
};