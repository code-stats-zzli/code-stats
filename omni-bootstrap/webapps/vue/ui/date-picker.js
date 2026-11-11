/**
 * 日期时间选择器：UiDatePicker
 * 基于原生 input[type=date|datetime-local|time|month|week]，无外部依赖
 */

export const UiDatePicker = {
    name: 'ui-date-picker',
    props: {
        modelValue: { type: String, default: '' },
        type: { type: String, default: 'date' },   // date|datetime|time|month|week
        placeholder: { type: String, default: '选择日期' },
        disabled: { type: Boolean, default: false },
        clearable: { type: Boolean, default: true },
        size: { type: String, default: 'default' },
        min: { type: String, default: '' },
        max: { type: String, default: '' }
    },
    computed: {
        inputType() {
            const map = { date: 'date', datetime: 'datetime-local', time: 'time', month: 'month', week: 'week' };
            return map[this.type] || 'date';
        },
        displayValue() {
            // 兼容 "2024-01-01 10:00:00" → datetime-local 需要 "2024-01-01T10:00"
            const v = this.modelValue || '';
            if (this.type === 'datetime' && v.includes(' ') && !v.includes('T')) {
                return v.replace(' ', 'T').slice(0, 16);
            }
            return v;
        }
    },
    methods: {
        onInput(e) {
            const v = e.target.value;
            this.$emit('update:modelValue', v);
            this.$emit('change', v);
        },
        clear() {
            this.$emit('update:modelValue', '');
            this.$emit('change', '');
        }
    },
    template: `
    <div class="sv-date-picker" :class="['sv-date-' + size, disabled ? 'sv-date-disabled' : '']">
        <input class="sv-date-input"
               :type="inputType"
               :value="displayValue"
               :placeholder="placeholder"
               :disabled="disabled"
               :min="min || undefined"
               :max="max || undefined"
               @input="onInput" />
        <span v-if="clearable && modelValue && !disabled" class="sv-date-clear" @click.stop="clear">×</span>
    </div>`,
    style: `
    .sv-date-picker{position:relative;display:inline-block;width:100%}
    .sv-date-input{width:100%;padding:6px 28px 6px 12px;border:1px solid #d1d5db;border-radius:6px;background:#fff;font-size:14px;outline:none;transition:.15s;box-sizing:border-box;font-family:inherit;color:#1e293b}
    .sv-date-input:focus{border-color:#0066ff;box-shadow:0 0 0 2px rgba(0,102,255,.15)}
    .sv-date-clear{position:absolute;right:8px;top:50%;transform:translateY(-50%);cursor:pointer;color:#94a3b8;font-size:14px}
    .sv-date-clear:hover{color:#ef4444}
    .sv-date-small .sv-date-input{padding:3px 24px 3px 10px;font-size:12px}
    .sv-date-large .sv-date-input{padding:10px 28px 10px 16px;font-size:16px}
    .sv-date-disabled .sv-date-input{background:#f1f5f9;cursor:not-allowed}
    `
};