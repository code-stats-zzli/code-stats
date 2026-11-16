export const IdeConsole = {
    name: 'ide-console',
    props: {
        visible: { type: Boolean, default: false },
        lines:   { type: Array,   default: () => [] }
    },
    watch: {
        lines() { setTimeout(() => this.scrollBottom(), 10); },
        visible(v) { if (v) setTimeout(() => this.scrollBottom(), 60); }
    },
    methods: {
        scrollBottom() {
            const el = this.$refs.body;
            if (el) el.scrollTop = el.scrollHeight;
        },
        formatTs(ts) {
            if (!ts) return '';
            const d = new Date(ts);
            const pad = n => (n < 10 ? '0' + n : '' + n);
            return pad(d.getHours()) + ':' + pad(d.getMinutes()) + ':' + pad(d.getSeconds());
        },
        onClear() { this.$emit('clear'); },
        onToggle() { this.$emit('toggle'); }
    },
    template: `
        <div class="ide-console" :class="{ 'is-collapsed': !visible }">
            <div class="ide-console-head" @click="onToggle">
                <span class="ide-console-arrow">{{ visible ? '▼' : '▲' }}</span>
                <span class="ide-console-title">🖥️ 控制台</span>
                <span class="ide-console-count">{{ lines.length }} 行</span>
                <span class="ide-console-spacer"></span>
                <button class="ide-console-btn" @click.stop="onClear">🗑️ 清空</button>
            </div>
            <div class="ide-console-body" ref="body" v-show="visible">
                <div v-if="!lines.length" class="ide-console-empty">暂无输出</div>
                <div v-for="(l, i) in lines" :key="i"
                     :class="['ide-console-line', 'lv-' + (l.level || 'info')]">
                    <span class="ide-console-ts">{{ formatTs(l.ts) }}</span>
                    <span class="ide-console-text">{{ l.text }}</span>
                </div>
            </div>
        </div>
    `,
    style: `
        .ide-console{flex-shrink:0;background:#0a0f1a;
            border-top:1px solid rgba(0,102,255,.3);
            display:flex;flex-direction:column;overflow:hidden;
            transition:height .18s ease}
        .ide-console.is-collapsed{height:36px}
        .ide-console:not(.is-collapsed){height:220px}
        .ide-console-head{display:flex;align-items:center;gap:8px;
            padding:0 14px;height:36px;flex-shrink:0;
            background:#0f172a;cursor:pointer;user-select:none;
            border-bottom:1px solid rgba(0,102,255,.2)}
        .ide-console-arrow{color:#0066ff;font-size:10px;width:12px}
        .ide-console-title{font-size:12.5px;color:#a5d6ff;font-weight:600}
        .ide-console-count{font-size:11.5px;color:#64748b;
            font-family:'JetBrains Mono',monospace}
        .ide-console-spacer{flex:1}
        .ide-console-btn{background:transparent;border:none;color:#64748b;
            cursor:pointer;font-size:11.5px;padding:2px 8px;border-radius:6px}
        .ide-console-btn:hover{background:rgba(0,102,255,.15);color:#a5d6ff}
        .ide-console-body{flex:1;overflow-y:auto;padding:8px 14px;
            font-family:'JetBrains Mono',monospace;font-size:12px;
            line-height:1.5}
        .ide-console-body::-webkit-scrollbar{width:6px}
        .ide-console-body::-webkit-scrollbar-thumb{background:rgba(0,102,255,.3);
            border-radius:4px}
        .ide-console-empty{color:#64748b;text-align:center;padding:20px;
            font-style:italic}
        .ide-console-line{display:flex;gap:10px;margin-bottom:2px;
            color:#a5d6ff;white-space:pre-wrap;word-break:break-all}
        .ide-console-line.lv-error{color:#ef4444}
        .ide-console-line.lv-ok{color:#22c55e}
        .ide-console-line.lv-warn{color:#f59e0b}
        .ide-console-ts{flex-shrink:0;color:#475569;font-size:11px}
    `
};