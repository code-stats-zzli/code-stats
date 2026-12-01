/**
 * 格式转换（SimpleVue 组件版）
 *
 * 从 codestats 原版 webapps/demo/converter 移植：
 *  - 展示支持的转换类型 (/converter/api/supported)
 *  - 数据格式互转：JSON / XML / CSV / YAML / Properties / HTML / TXT
 *    (/converter/api/text)
 */
import { get, post, apiUrl } from '../../../vue/shared/http.js';

const API = '/converter/api';
const SAMPLE = {
    json: '{\n  "name": "Tom",\n  "age": 18,\n  "skills": ["Java", "Python"]\n}',
    xml: '<?xml version="1.0"?>\n<root>\n  <name>Tom</name>\n  <age>18</age>\n</root>',
    csv: 'name,age,skill\nTom,18,Java\nJerry,20,Python',
    yaml: 'name: Tom\nage: 18\nskills:\n  - Java\n  - Python',
    properties: 'name=Tom\nage=18\nskill=Java',
    html: '<html><body><h1>Hello</h1></body></html>',
    md: '# Hello\n\nThis is **markdown**.',
    txt: 'Hello, World!'
};

export const ConverterModule = {
    name: 'converter-module',

    data() {
        return {
            converters: [],
            sourceType: 'json',
            target: 'xml',
            source: SAMPLE.json,
            result: '',
            converting: false,
            error: '',
            activeTab: 'convert'
        };
    },

    computed: {
        allSourceTypes() {
            const s = new Set();
            (this.converters || []).forEach(c => (c.sources || []).forEach(x => s.add(x)));
            return Array.from(s).sort();
        },
        targetTypes() {
            const conv = (this.converters || []).find(c => (c.sources || []).includes(this.sourceType));
            return conv ? conv.targets : [];
        }
    },

    mounted() { this.loadSupported(); },

    methods: {
        async loadSupported() {
            try {
                const res = await get(API + '/supported');
                if (res && Array.isArray(res.converters)) this.converters = res.converters;
            } catch (e) {
                this.error = '加载格式列表失败：' + (e.message || e);
            }
        },

        changeSource() {
            if (this.targetTypes.length && !this.targetTypes.includes(this.target)) {
                this.target = this.targetTypes[0];
            }
            if (SAMPLE[this.sourceType] && !this.source) this.source = SAMPLE[this.sourceType];
        },

        loadSample() {
            this.source = SAMPLE[this.sourceType] || '';
            this.result = '';
            this.error = '';
        },

        swap() {
            const oldSrc = this.sourceType;
            this.sourceType = this.target;
            this.source = this.result || this.source;
            this.target = oldSrc;
            this.result = '';
        },

        clear() { this.source = ''; this.result = ''; this.error = ''; },

        async convert() {
            if (!this.source.trim()) { this.error = '请输入源内容'; return; }
            this.converting = true;
            this.error = '';
            this.result = '';
            try {
                const res = await post(API + '/text', {
                    source: this.source,
                    sourceType: this.sourceType,
                    target: this.target
                });
                if (res && res.success) this.result = res.text || '';
                else this.error = (res && res.error) || '转换失败';
            } catch (e) {
                this.error = '转换失败：' + (e.message || e);
            } finally {
                this.converting = false;
            }
        },

        async copyResult() {
            if (!this.result) return;
            try { await navigator.clipboard.writeText(this.result); } catch (e) { /* ignore */ }
        },

        downloadResult() {
            if (!this.result) return;
            const blob = new Blob([this.result], { type: 'text/plain;charset=utf-8' });
            const a = document.createElement('a');
            a.href = URL.createObjectURL(blob);
            a.download = 'converted.' + this.target;
            document.body.appendChild(a);
            a.click();
            document.body.removeChild(a);
            URL.revokeObjectURL(a.href);
        }
    },

    template: `
        <div class="cv-page">
            <div class="cv-toolbar">
                <div class="cv-tabs">
                    <button class="cv-tab" :class="{active:activeTab==='convert'}" @click="activeTab='convert'">文本转换</button>
                    <button class="cv-tab" :class="{active:activeTab==='support'}" @click="activeTab='support'">支持格式</button>
                </div>
            </div>
            <div class="cv-error" v-if="error">{{ error }}</div>
            <div v-if="activeTab==='convert'">
                <div class="cv-controls">
                    <label>源格式
                        <select v-model="sourceType" @change="changeSource">
                            <option v-for="t in allSourceTypes" :key="t" :value="t">{{ t.toUpperCase() }}</option>
                        </select>
                    </label>
                    <button class="face-btn xs" @click="swap" title="交换源和目标">⇄</button>
                    <label>目标格式
                        <select v-model="target">
                            <option v-for="t in targetTypes" :key="t" :value="t">{{ t.toUpperCase() }}</option>
                        </select>
                    </label>
                    <div class="cv-spacer"></div>
                    <button class="face-btn xs" @click="loadSample">示例</button>
                    <button class="face-btn xs" @click="clear">清空</button>
                    <button class="face-btn xs primary" :disabled="converting" @click="convert">{{ converting?'转换中...':'▶ 转换' }}</button>
                </div>
                <div class="cv-grid">
                    <div class="cv-pane">
                        <div class="cv-pane-head"><span>源内容 ({{ sourceType.toUpperCase() }})</span></div>
                        <textarea class="cv-editor" v-model="source" spellcheck="false" placeholder="输入源内容..."></textarea>
                    </div>
                    <div class="cv-pane">
                        <div class="cv-pane-head">
                            <span>转换结果 ({{ target.toUpperCase() }})</span>
                            <span class="cv-result-btns" v-if="result">
                                <button @click="copyResult">复制</button>
                                <button @click="downloadResult">下载</button>
                            </span>
                        </div>
                        <pre class="cv-result">{{ result || '尚未转换' }}</pre>
                    </div>
                </div>
            </div>
            <div v-else class="cv-support">
                <div class="cv-support-card" v-for="c in converters" :key="c.name">
                    <div class="cv-support-name">{{ c.name }}</div>
                    <div class="cv-support-row"><span>源格式</span><span>{{ (c.sources||[]).join(', ') }}</span></div>
                    <div class="cv-support-row"><span>目标格式</span><span>{{ (c.targets||[]).join(', ') }}</span></div>
                </div>
            </div>
        </div>
    `,

    style: `
        .cv-page { padding:4px; }
        .cv-toolbar { border-bottom:1px solid var(--border,#2a3441); margin-bottom:12px; }
        .cv-tabs { display:flex; gap:6px; }
        .cv-tab { padding:8px 16px; border:none; background:transparent; color:var(--text-dim,#8b9bb0); cursor:pointer; border-radius:6px; }
        .cv-tab.active { color:var(--accent,#3b82f6); border-bottom:2px solid var(--accent,#3b82f6); font-weight:600; }
        .cv-error { padding:10px; margin-bottom:10px; border-radius:8px; background:rgba(248,113,113,.12); color:#f87171; }
        .cv-controls { display:flex; align-items:center; gap:10px; padding:10px; background:var(--bg-head,#1a2230); border-radius:8px; margin-bottom:12px; flex-wrap:wrap; }
        .cv-controls label { display:flex; align-items:center; gap:6px; font-size:13px; }
        .cv-controls select { padding:6px 10px; background:var(--bg-input,#0f1420); border:1px solid var(--border,#2a3441); border-radius:6px; color:var(--text,#dbe4f0); }
        .cv-spacer { flex:1; }
        .face-btn.xs { padding:6px 12px; font-size:12px; border-radius:6px; border:1px solid var(--border,#2a3441); background:var(--bg-btn,#222c3a); color:var(--text,#dbe4f0); cursor:pointer; }
        .face-btn.xs.primary { background:var(--accent,#3b82f6); border-color:var(--accent,#3b82f6); color:#fff; }
        .face-btn.xs:disabled { opacity:.5; cursor:not-allowed; }
        .cv-grid { display:grid; grid-template-columns:1fr 1fr; gap:12px; min-height:480px; }
        .cv-pane { border:1px solid var(--border,#2a3441); border-radius:10px; overflow:hidden; display:flex; flex-direction:column; background:var(--bg-card,#141922); }
        .cv-pane-head { display:flex; justify-content:space-between; align-items:center; padding:10px 12px; font-weight:600; border-bottom:1px solid var(--border,#2a3441); }
        .cv-result-btns button { border:none; background:transparent; color:var(--accent,#3b82f6); cursor:pointer; font-size:12px; margin-left:8px; }
        .cv-editor { flex:1; margin:10px; padding:12px; resize:none; border:1px solid var(--border,#2a3441); border-radius:8px; background:var(--bg-input,#0f1420); color:var(--text,#dbe4f0); font:13px/1.6 ui-monospace,Consolas,monospace; }
        .cv-result { flex:1; margin:10px; padding:12px; background:var(--bg-input,#0f1420); border-radius:8px; overflow:auto; white-space:pre-wrap; word-break:break-all; font:13px/1.6 ui-monospace,Consolas,monospace; }
        .cv-support { display:grid; grid-template-columns:repeat(auto-fill,minmax(300px,1fr)); gap:12px; }
        .cv-support-card { border:1px solid var(--border,#2a3441); border-radius:10px; padding:14px; background:var(--bg-card,#141922); }
        .cv-support-name { font-size:18px; font-weight:700; color:var(--accent,#3b82f6); margin-bottom:10px; }
        .cv-support-row { display:flex; justify-content:space-between; padding:5px 0; font-size:12px; border-bottom:1px dashed var(--border,#2a3441); }
        .cv-support-row span:first-child { color:var(--text-dim,#8b9bb0); }
        @media (max-width:1000px) { .cv-grid { grid-template-columns:1fr; } }
    `
};
