/**
 * 代码类组件：UiCodeEditor / UiCodeBlock / UiTerminal / UiJsonViewer / UiMarkdown
 * 覆盖：dbclient SQL 编辑、expression 表达式、scriptengine 源码、ssh 命令行/文件编辑、
 *       params 预览、cluster 命令展示、converter 结果、questionbank OCR 结果、docs 文档渲染
 */

export const UiCodeEditor = {
    name: 'ui-code-editor',
    props: {
        modelValue: { type: String, default: '' },
        language: { type: String, default: 'plaintext' },
        height: { type: String, default: '320px' },
        readonly: { type: Boolean, default: false },
        showLineNumbers: { type: Boolean, default: true },
        theme: { type: String, default: 'dark' },
        showToolbar: { type: Boolean, default: true }
    },
    data() { return { lineCount: 1 }; },
    watch: {
        modelValue: {
            handler(nv) {
                const ta = this.$el && this.$el.querySelector('.sv-code-textarea');
                if (ta && ta.value !== (nv || '')) {
                    ta.value = nv || '';
                    this._updateNums();
                }
            }
        }
    },
    mounted() { this._init(); },
    methods: {
        _init() {
            const ta = this.$el.querySelector('.sv-code-textarea');
            if (!ta) return;
            ta.value = this.modelValue || '';
            this._updateNums();
            const fireInput = () => {
                this.$emit('change', ta.value);
                this._updateNums();
            };
            ta.addEventListener('input', fireInput);
            ta.addEventListener('scroll', () => {
                const nums = this.$el.querySelector('.sv-code-line-nums');
                if (nums) nums.scrollTop = ta.scrollTop;
            });
            ta.addEventListener('keydown', (e) => {
                if (e.key === 'Tab' && !this.readonly) {
                    e.preventDefault();
                    const s = ta.selectionStart, en = ta.selectionEnd;
                    ta.value = ta.value.substring(0, s) + '  ' + ta.value.substring(en);
                    ta.selectionStart = ta.selectionEnd = s + 2;
                    fireInput();
                }
                if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') {
                    e.preventDefault();
                    this.$emit('execute', ta.value);
                }
            });
        },
        _updateNums() {
            const ta = this.$el.querySelector('.sv-code-textarea');
            if (!ta) return;
            this.lineCount = (ta.value.match(/\n/g) || []).length + 1;
            const nums = this.$el.querySelector('.sv-code-line-nums');
            if (nums) {
                let h = '';
                for (let i = 1; i <= this.lineCount; i++) h += '<div>' + i + '</div>';
                nums.innerHTML = h;
            }
        },
        format() { this.$emit('format', this.getValue()); },
        focus() { const ta = this.$el.querySelector('.sv-code-textarea'); if (ta) ta.focus(); },
        getValue() { const ta = this.$el.querySelector('.sv-code-textarea'); return ta ? ta.value : ''; },
        setValue(v) {
            const ta = this.$el.querySelector('.sv-code-textarea');
            if (ta) { ta.value = v || ''; this._updateNums(); }
        }
    },
    template: `
    <div class="sv-code-editor" :class="'sv-code-' + theme">
        <div v-if="showToolbar" class="sv-code-toolbar">
            <span class="sv-code-lang">{{language}}</span>
            <button class="sv-code-btn" @click="format">✨ 格式化</button>
        </div>
        <div class="sv-code-body" :style="{height}">
            <div v-if="showLineNumbers" class="sv-code-line-nums"></div>
            <textarea class="sv-code-textarea" :readonly="readonly" spellcheck="false"></textarea>
        </div>
    </div>`,
    style: `
    .sv-code-editor{display:flex;flex-direction:column;border-radius:10px;overflow:hidden;border:1px solid rgba(0,102,255,.3);font-family:'JetBrains Mono','Consolas',monospace}
    .sv-code-dark{background:#0a0f1a;color:#e2e8f0}
    .sv-code-light{background:#f8fafc;color:#1e293b}
    .sv-code-toolbar{display:flex;justify-content:space-between;align-items:center;padding:6px 12px;background:rgba(0,102,255,.12);font-size:12px;flex-shrink:0}
    .sv-code-lang{color:#4da6ff;font-weight:600;text-transform:uppercase;font-size:11px}
    .sv-code-btn{background:rgba(0,102,255,.2);border:1px solid rgba(0,102,255,.4);color:#4da6ff;padding:2px 10px;border-radius:10px;cursor:pointer;font-size:11px}
    .sv-code-btn:hover{background:#0066ff;color:#fff}
    .sv-code-body{display:flex;flex:1;min-height:0;overflow:hidden}
    .sv-code-line-nums{padding:10px 8px 10px 12px;background:rgba(255,255,255,.03);color:#475569;text-align:right;user-select:none;font-size:13px;line-height:1.6;overflow:hidden;flex-shrink:0;min-width:44px}
    .sv-code-light .sv-code-line-nums{background:rgba(0,0,0,.03);color:#94a3b8}
    .sv-code-textarea{flex:1;padding:10px 12px;background:transparent;border:none;outline:none;color:inherit;font-family:inherit;font-size:13px;line-height:1.6;resize:none;white-space:pre;overflow:auto;min-height:0;box-sizing:border-box}
    .sv-code-textarea::selection{background:rgba(0,102,255,.4)}
    `
};

export const UiCodeBlock = {
    name: 'ui-code-block',
    props: {
        code: { type: String, default: '' },
        language: { type: String, default: '' },
        showLineNumbers: { type: Boolean, default: false },
        copyable: { type: Boolean, default: true },
        maxHeight: { type: String, default: '400px' },
        theme: { type: String, default: 'dark' }
    },
    data() { return { copied: false }; },
    computed: {
        lines() { return String(this.code || '').split('\n'); }
    },
    methods: {
        async copy() {
            try {
                if (navigator.clipboard && navigator.clipboard.writeText) {
                    await navigator.clipboard.writeText(this.code || '');
                } else {
                    const ta = document.createElement('textarea');
                    ta.value = this.code || '';
                    ta.style.position = 'fixed'; ta.style.left = '-9999px';
                    document.body.appendChild(ta); ta.select();
                    document.execCommand('copy');
                    document.body.removeChild(ta);
                }
                this.copied = true;
                this.$emit('copy', this.code);
                setTimeout(() => { this.copied = false; }, 1500);
            } catch (e) { console.warn('[UiCodeBlock] 复制失败', e); }
        }
    },
    template: `
    <div class="sv-codeblock" :class="'sv-cb-' + theme">
        <div class="sv-cb-header" v-if="copyable || language">
            <span class="sv-cb-lang" v-if="language">{{language}}</span>
            <button v-if="copyable" class="sv-cb-copy" @click="copy">{{copied ? '✅ 已复制' : '📋 复制'}}</button>
        </div>
        <div class="sv-cb-body" :style="{maxHeight}">
            <div v-if="showLineNumbers" class="sv-cb-nums">
                <div v-for="(l, i) in lines" :key="i">{{i + 1}}</div>
            </div>
            <pre class="sv-cb-pre"><code>{{code}}</code></pre>
        </div>
    </div>`,
    style: `
    .sv-codeblock{border-radius:10px;overflow:hidden;font-family:'JetBrains Mono','Consolas',monospace;border:1px solid rgba(0,102,255,.2)}
    .sv-cb-dark{background:#0a0f1a;color:#a5d6ff}
    .sv-cb-light{background:#f8fafc;color:#1e293b}
    .sv-cb-header{display:flex;justify-content:space-between;align-items:center;padding:6px 12px;background:rgba(0,102,255,.12);font-size:11px;flex-shrink:0}
    .sv-cb-lang{color:#4da6ff;font-weight:600;text-transform:uppercase}
    .sv-cb-copy{background:rgba(0,102,255,.2);border:1px solid rgba(0,102,255,.4);color:#4da6ff;padding:2px 10px;border-radius:10px;cursor:pointer;font-size:11px}
    .sv-cb-copy:hover{background:#0066ff;color:#fff}
    .sv-cb-body{display:flex;overflow:auto}
    .sv-cb-nums{padding:10px 8px 10px 12px;color:#475569;text-align:right;user-select:none;font-size:12px;line-height:1.6;flex-shrink:0;border-right:1px solid rgba(255,255,255,.08)}
    .sv-cb-pre{margin:0;padding:10px 14px;font-size:12.5px;line-height:1.6;white-space:pre;overflow:auto;flex:1;color:inherit}
    .sv-cb-pre code{font-family:inherit;color:inherit}
    `
};

export const UiTerminal = {
    name: 'ui-terminal',
    props: {
        content: { type: String, default: '' },
        autoScroll: { type: Boolean, default: true },
        height: { type: String, default: '300px' },
        title: { type: String, default: '终端输出' }
    },
    data() { return { lines: [] }; },
    watch: {
        content: {
            handler() { this._parse(); }
        }
    },
    mounted() { this._parse(); },
    methods: {
        _parse() {
            const raw = String(this.content || '');
            const parts = raw.split('\n');
            this.lines = parts.map(line => this._colorize(line));
            this.$nextTick(() => { if (this.autoScroll) this._scrollToBottom(); });
        },
        _escHtml(s) {
            return String(s).replace(/[&<>]/g, m => ({'&':'&amp;','<':'&lt;','>':'&gt;'}[m]));
        },
        _colorize(line) {
            const map = {
                '\x1b[30m': '#000000', '\x1b[31m': '#ef4444', '\x1b[32m': '#22c55e',
                '\x1b[33m': '#f59e0b', '\x1b[34m': '#3b82f6', '\x1b[35m': '#a855f7',
                '\x1b[36m': '#06b6d4', '\x1b[37m': '#ffffff', '\x1b[90m': '#64748b'
            };
            const reset = '\x1b[0m';
            let html = '';
            let inColor = false;
            let i = 0;
            while (i < line.length) {
                if (line[i] === '\x1b' && line[i + 1] === '[') {
                    const end = line.indexOf('m', i + 2);
                    if (end > -1) {
                        const code = line.substring(i, end + 1);
                        if (code === reset || code === '\x1b[39m' || code === '\x1b[0m') {
                            if (inColor) { html += '</span>'; inColor = false; }
                        } else if (map[code]) {
                            if (inColor) html += '</span>';
                            html += '<span style="color:' + map[code] + '">';
                            inColor = true;
                        }
                        i = end + 1;
                        continue;
                    }
                }
                html += this._escHtml(line[i]);
                i++;
            }
            if (inColor) html += '</span>';
            return html;
        },
        _scrollToBottom() {
            const el = this.$el.querySelector('.sv-terminal-body');
            if (el) el.scrollTop = el.scrollHeight;
        }
    },
    template: `
    <div class="sv-terminal">
        <div class="sv-terminal-header">
            <span class="sv-terminal-dot red"></span>
            <span class="sv-terminal-dot yellow"></span>
            <span class="sv-terminal-dot green"></span>
            <span class="sv-terminal-title">{{title}}</span>
        </div>
        <div class="sv-terminal-body" :style="{height, overflow: 'auto'}">
            <div v-for="(l, i) in lines" :key="i" class="sv-terminal-line"><span v-html="l"></span></div>
            <div v-if="!lines.length" class="sv-terminal-empty">（空）</div>
        </div>
    </div>`,
    style: `
    .sv-terminal{border-radius:10px;overflow:hidden;background:#0a0f1a;border:1px solid rgba(0,102,255,.25);font-family:'JetBrains Mono','Consolas',monospace}
    .sv-terminal-header{display:flex;align-items:center;gap:6px;padding:8px 12px;background:#050810;border-bottom:1px solid rgba(0,102,255,.15)}
    .sv-terminal-dot{width:10px;height:10px;border-radius:50%}
    .sv-terminal-dot.red{background:#ef4444}
    .sv-terminal-dot.yellow{background:#f59e0b}
    .sv-terminal-dot.green{background:#22c55e}
    .sv-terminal-title{color:#94a3b8;font-size:12px;margin-left:auto}
    .sv-terminal-body{padding:10px 14px;color:#22c55e;font-size:12.5px;line-height:1.55;white-space:pre-wrap;word-break:break-all}
    .sv-terminal-line{min-height:1.55em}
    .sv-terminal-empty{color:#475569;text-align:center;padding:20px;font-style:italic}
    `
};

export const UiJsonViewer = {
    name: 'ui-json-viewer',
    props: {
        value: { type: [Object, Array, String, Number, Boolean], default: null },
        indent: { type: Number, default: 2 },
        maxHeight: { type: String, default: '400px' },
        theme: { type: String, default: 'dark' }
    },
    computed: {
        parsed() {
            if (typeof this.value === 'string') {
                try { return JSON.parse(this.value); } catch (e) { return this.value; }
            }
            return this.value;
        },
        rendered() {
            try { return JSON.stringify(this.parsed, null, this.indent); }
            catch (e) { return String(this.parsed); }
        }
    },
    template: `
    <div class="sv-json" :class="'sv-json-' + theme" :style="{maxHeight, overflow: 'auto'}">
        <pre class="sv-json-pre">{{rendered}}</pre>
    </div>`,
    style: `
    .sv-json{border-radius:10px;font-family:'JetBrains Mono','Consolas',monospace;border:1px solid rgba(0,102,255,.2)}
    .sv-json-dark{background:#0a0f1a;color:#a5d6ff}
    .sv-json-light{background:#f8fafc;color:#1e293b}
    .sv-json-pre{margin:0;padding:12px 16px;font-size:12.5px;line-height:1.6;white-space:pre-wrap;word-break:break-all;color:inherit}
    `
};

export const UiMarkdown = {
    name: 'ui-markdown',
    props: { content: { type: String, default: '' } },
    computed: {
        html() {
            let md = String(this.content || '');
            md = md.replace(/```([\w-]*)\n([\s\S]*?)```/g, (_, lang, code) => {
                const esc = code.replace(/[&<>]/g, m => ({'&':'&amp;','<':'&lt;','>':'&gt;'}[m]));
                return '<pre class="md-pre"><code class="md-code-' + lang + '">' + esc + '</code></pre>';
            });
            md = md.replace(/^###### (.+)$/gm, '<h6>$1</h6>');
            md = md.replace(/^##### (.+)$/gm, '<h5>$1</h5>');
            md = md.replace(/^#### (.+)$/gm, '<h4>$1</h4>');
            md = md.replace(/^### (.+)$/gm, '<h3>$1</h3>');
            md = md.replace(/^## (.+)$/gm, '<h2>$1</h2>');
            md = md.replace(/^# (.+)$/gm, '<h1>$1</h1>');
            md = md.replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>');
            md = md.replace(/\*(.+?)\*/g, '<em>$1</em>');
            md = md.replace(/~~(.+?)~~/g, '<del>$1</del>');
            md = md.replace(/`([^`]+)`/g, '<code class="md-inline">$1</code>');
            md = md.replace(/\[([^\]]+)\]\(([^)]+)\)/g, '<a href="$2" target="_blank">$1</a>');
            md = md.replace(/^- (.+)$/gm, '<li>$1</li>');
            md = md.replace(/(<li>[\s\S]*?<\/li>)(?!\s*<li>)/g, '<ul>$1</ul>');
            md = md.split(/\n\n+/).map(p => {
                p = p.trim();
                if (!p) return '';
                if (/^<(h\d|ul|pre|blockquote|table)/.test(p)) return p;
                return '<p>' + p.replace(/\n/g, '<br>') + '</p>';
            }).join('\n');
            return md;
        }
    },
    template: `<div class="sv-markdown" v-html="html"></div>`,
    style: `
    .sv-markdown{font-size:14px;line-height:1.7;color:#1e293b;word-break:break-word}
    .sv-markdown h1,.sv-markdown h2,.sv-markdown h3,.sv-markdown h4,.sv-markdown h5,.sv-markdown h6{color:#0066ff;margin:16px 0 8px;font-weight:600}
    .sv-markdown h1{font-size:24px}.sv-markdown h2{font-size:20px}.sv-markdown h3{font-size:18px}.sv-markdown h4{font-size:16px}
    .sv-markdown p{margin:8px 0}
    .sv-markdown ul,.sv-markdown ol{padding-left:24px;margin:8px 0}
    .sv-markdown li{margin:4px 0}
    .sv-markdown code.md-inline{background:rgba(0,102,255,.1);color:#0066ff;padding:1px 6px;border-radius:4px;font-family:'JetBrains Mono',monospace;font-size:12px}
    .sv-markdown pre.md-pre{background:#0a0f1a;color:#a5d6ff;padding:12px 16px;border-radius:10px;overflow-x:auto;margin:12px 0;font-family:'JetBrains Mono',monospace;font-size:12.5px;line-height:1.6}
    .sv-markdown pre.md-pre code{color:inherit;background:none;padding:0}
    .sv-markdown a{color:#0066ff;text-decoration:none}
    .sv-markdown a:hover{text-decoration:underline}
    .sv-markdown strong{color:#1e293b;font-weight:600}
    .sv-markdown blockquote{border-left:3px solid #0066ff;padding-left:12px;color:#64748b;margin:12px 0}
    `
};