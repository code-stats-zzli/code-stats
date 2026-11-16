export const IdeEditor = {
    name: 'ide-editor',
    props: {
        file: { type: Object, default: null }
    },
    data() {
        return {
            content: '',
            dirty: false,
            lineCount: 1,
            maxGutterLines: 5000
        };
    },
    watch: {
        file(f) {
            if (f) {
                // ★ 修复：兼容后端直接返回字符串的情况
                const text = typeof f === 'string' ? f : f.content;
                if (text != null && text !== this.content) {
                    this.content = text;
                    this.dirty = false;
                    this.updateLineCount();
                }
            }
        }
    },
    methods: {
        updateLineCount() {
            const n = (this.content.match(/\n/g) || []).length + 1;
            this.lineCount = Math.min(n, this.maxGutterLines);
        },
        onInput(e) {
            this.content = e.target.value;
            this.dirty = true;
            this.updateLineCount();
        },
        onSave() {
            if (!this.file) return;
            this.$emit('save', { path: this.file.path, content: this.content });
            this.dirty = false;
        },
        onKeydown(e) {
            if ((e.ctrlKey || e.metaKey) && (e.key === 's' || e.key === 'S')) {
                e.preventDefault();
                this.onSave();
                return;
            }
            if (e.key === 'Tab') {
                e.preventDefault();
                const ta = e.target;
                const start = ta.selectionStart;
                const end = ta.selectionEnd;
                const val = ta.value;
                ta.value = val.substring(0, start) + '    ' + val.substring(end);
                ta.selectionStart = ta.selectionEnd = start + 4;
                this.onInput({ target: ta });
            }
        }
    },
    template: `
        <div class="ide-editor">
            <div class="ide-editor-tabbar" v-if="file">
                <span class="ide-editor-tab active">
                    <span class="ide-editor-tab-icon">📄</span>
                    {{ file.path }}
                    <span v-if="dirty" class="ide-editor-dirty">●</span>
                </span>
                <button class="ide-btn small" @click="onSave">💾 保存 (Ctrl+S)</button>
            </div>
            <div class="ide-editor-empty" v-else>
                <div style="font-size:52px;margin-bottom:10px;">📝</div>
                <div>从左侧目录树选择文件开始编辑</div>
                <div style="font-size:11.5px;color:#94a3b8;margin-top:6px">
                    Ctrl+S 保存 · Tab 缩进
                </div>
            </div>
            <div class="ide-editor-content" v-if="file">
                <div class="ide-editor-gutter">
                    <div v-for="n in lineCount" :key="n" class="ide-editor-line-num">{{ n }}</div>
                </div>
                <textarea class="ide-editor-textarea"
                          :value="content"
                          @input="onInput"
                          @keydown="onKeydown"
                          spellcheck="false"
                          wrap="off"></textarea>
            </div>
        </div>
    `,
    style: `
        .ide-editor{flex:1;min-height:0;display:flex;flex-direction:column;
            background:#fff;border:1px solid rgba(0,102,255,.18);
            border-radius:16px;overflow:hidden}
        .ide-editor-tabbar{display:flex;align-items:center;gap:8px;
            padding:6px 10px;border-bottom:1px solid rgba(0,102,255,.12);
            flex-shrink:0;background:rgba(0,102,255,.03)}
        .ide-editor-tab{flex:1;display:flex;align-items:center;gap:6px;
            padding:6px 12px;border-radius:8px 8px 0 0;
            font-size:12.5px;color:#1e293b;
            font-family:'JetBrains Mono',monospace;
            white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
        .ide-editor-tab.active{background:#fff;color:#0066ff;font-weight:600}
        .ide-editor-tab-icon{font-size:12px}
        .ide-editor-dirty{color:#ef4444;font-size:16px;line-height:1}
        .ide-editor-empty{flex:1;display:flex;flex-direction:column;
            align-items:center;justify-content:center;
            color:#94a3b8;font-size:13px;gap:6px}
        .ide-editor-content{flex:1;min-height:0;display:flex;overflow:hidden}
        .ide-editor-gutter{width:54px;flex-shrink:0;
            background:#f8fafc;border-right:1px solid rgba(0,102,255,.1);
            overflow:hidden;padding:10px 0;
            font-family:'JetBrains Mono',monospace;font-size:12.5px;
            color:#94a3b8;text-align:right}
        .ide-editor-line-num{padding:0 10px;height:19px;line-height:19px}
        .ide-editor-textarea{flex:1;padding:10px 14px;border:none;outline:none;
            resize:none;font-family:'JetBrains Mono',monospace;
            font-size:12.5px;line-height:19px;color:#1e293b;
            background:transparent;overflow:auto;tab-size:4}
    `
};


