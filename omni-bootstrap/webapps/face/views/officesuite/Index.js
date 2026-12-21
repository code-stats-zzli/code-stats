/**
 * Office / PDF 处理套件（SimpleVue 标准组件版）
 * 按 demo/officesuite 真实功能：生成导出（元素编辑器）/ 解析文档 / 格式转换。
 */
import { officeApi, unwrap } from '../_api/index.js';
import demoCss from './demo.js';

const BLOCK_TYPES = [
    { key: 'title', label: '标题' }, { key: 'heading', label: '小标题' },
    { key: 'paragraph', label: '段落' }, { key: 'list', label: '列表' },
    { key: 'table', label: '表格' }, { key: 'code', label: '代码块' }, { key: 'quote', label: '引用' }
];

export const OfficeSuiteModule = {
    name: 'officesuite-module',
    data() {
        return {
            tab: 'export',
            docTitle: 'OmniCode 文档', fileName: '',
            blocks: [], addMenu: false,
            exportTarget: 'pdf', exportFont: '微软雅黑', exportFontSize: 11,
            parseFile: '', parseResult: '',
            convertSource: '', convertFrom: '', convertTo: '', convertResult: '',
            capabilities: '', result: '', error: '', busy: false,
            blockTypes: BLOCK_TYPES
        };
    },
    computed: {
        blockCount() { return this.blocks.length; }
    },
    mounted() { this.loadCapabilities(); },
    methods: {
        async loadCapabilities() {
            try {
                const d = await unwrap(officeApi.capabilities());
                this.capabilities = typeof d === 'string' ? d : JSON.stringify(d, null, 2);
                const fmts = (d && (d.formats || d.targets)) || [];
                if (fmts.length) this.exportTarget = fmts[0];
            } catch (e) { this.capabilities = '能力加载中（后端 /officesuite/api 未提供 capabilities）'; }
        },
        addBlock(type) {
            const def = BLOCK_TYPES.find(b => b.key === type);
            this.blocks.push({ type, label: def ? def.label : type, text: '' });
            this.addMenu = false;
        },
        removeBlock(i) { this.blocks.splice(i, 1); },
        clearBlocks() { this.blocks = []; },
        async doExport() {
            this.busy = true; this.error = ''; this.result = '';
            try {
                const d = await unwrap(officeApi.export({
                    title: this.docTitle, fileName: this.fileName,
                    format: this.exportTarget, font: this.exportFont, fontSize: this.exportFontSize,
                    blocks: this.blocks
                }));
                this.result = typeof d === 'string' ? d : JSON.stringify(d, null, 2);
            } catch (e) { this.error = '导出失败：' + e.message; }
            finally { this.busy = false; }
        },
        async doParse() {
            if (!this.parseFile.trim()) { this.error = '请填写文件路径'; return; }
            this.busy = true; this.error = '';
            try {
                const d = await unwrap(officeApi.parse({ path: this.parseFile }));
                this.parseResult = typeof d === 'string' ? d : JSON.stringify(d, null, 2);
            } catch (e) { this.error = '解析失败：' + e.message; }
            finally { this.busy = false; }
        },
        async doConvert() {
            if (!this.convertSource.trim()) { this.error = '请填写源文件'; return; }
            this.busy = true; this.error = '';
            try {
                const d = await unwrap(officeApi.convert({
                    source: this.convertSource, from: this.convertFrom, to: this.convertTo
                }));
                this.convertResult = typeof d === 'string' ? d : JSON.stringify(d, null, 2);
            } catch (e) { this.error = '转换失败：' + e.message; }
            finally { this.busy = false; }
        },
        setTab(t) { this.tab = t; this.error = ''; }
    },
    template: `
        <div class="os-app">
            <header class="os-header">
                <div class="os-brand"><div class="os-brand-mark">📄</div>
                    <div><h1>Office / PDF 处理套件</h1><p>生成导出 · 解析文档 · 格式转换</p></div></div>
                <div class="os-cap">{{ capabilities }}</div>
            </header>
            <nav class="os-tabs">
                <button class="os-tab" :class="{ active: tab==='export' }" @click="setTab('export')">① 生成 / 导出</button>
                <button class="os-tab" :class="{ active: tab==='parse' }" @click="setTab('parse')">② 解析文档</button>
                <button class="os-tab" :class="{ active: tab==='convert' }" @click="setTab('convert')">③ 格式转换</button>
            </nav>
            <div class="os-error" v-if="error">{{ error }}</div>

            <!-- 生成导出 -->
            <section class="os-view" v-show="tab==='export'">
                <aside class="os-side">
                    <div class="os-side-head"><h2>元素编辑器</h2>
                        <button class="btn-secondary" @click="addMenu=!addMenu">＋ 添加元素</button></div>
                    <div class="os-add-menu" v-if="addMenu">
                        <button v-for="b in blockTypes" :key="b.key" @click="addBlock(b.key)">{{ b.label }}</button>
                    </div>
                    <div class="os-doc-meta">
                        <label>文档标题 <input type="text" v-model="docTitle"></label>
                        <label>文件名称 <input type="text" v-model="fileName" placeholder="留空用标题"></label>
                    </div>
                    <div class="os-block-list">
                        <div class="os-block" v-for="(b,i) in blocks" :key="i">
                            <div class="os-block-head"><b>{{ b.label }}</b><button @click="removeBlock(i)">✕</button></div>
                            <textarea v-model="b.text" rows="2" :placeholder="'输入' + b.label + '内容'"></textarea>
                        </div>
                        <div class="os-empty" v-if="!blocks.length">点击「添加元素」开始编辑</div>
                    </div>
                    <button class="btn-secondary" @click="clearBlocks">清空（{{ blockCount }} 个元素）</button>
                </aside>
                <div class="os-work">
                    <h2>生成文件</h2>
                    <div class="os-field"><label>目标格式 <select v-model="exportTarget">
                        <option value="pdf">PDF</option><option value="docx">DOCX</option>
                        <option value="html">HTML</option><option value="md">Markdown</option></select></label></div>
                    <div class="os-field"><label>字体 <input type="text" v-model="exportFont"></label>
                        <label>字号 <input type="number" v-model.number="exportFontSize" min="8" max="24"></label></div>
                    <button class="btn-primary" :disabled="busy" @click="doExport">生成并导出</button>
                    <pre class="os-result" v-if="result">{{ result }}</pre>
                </div>
            </section>

            <!-- 解析文档 -->
            <section class="os-view" v-show="tab==='parse'">
                <div class="os-form-card">
                    <h2>解析文档</h2>
                    <label>文件路径 <input type="text" v-model="parseFile" placeholder="如 D:/docs/report.pdf"></label>
                    <button class="btn-primary" :disabled="busy" @click="doParse">解析</button>
                    <pre class="os-result" v-if="parseResult">{{ parseResult }}</pre>
                </div>
            </section>

            <!-- 格式转换 -->
            <section class="os-view" v-show="tab==='convert'">
                <div class="os-form-card">
                    <h2>格式转换</h2>
                    <label>源文件 <input type="text" v-model="convertSource"></label>
                    <label>源格式 <input type="text" v-model="convertFrom" placeholder="如 pdf"></label>
                    <label>目标格式 <input type="text" v-model="convertTo" placeholder="如 docx"></label>
                    <button class="btn-primary" :disabled="busy" @click="doConvert">转换</button>
                    <pre class="os-result" v-if="convertResult">{{ convertResult }}</pre>
                </div>
            </section>
        </div>
    `,
    style: demoCss + `
        .os-app { padding:12px; } .os-header { display:flex; justify-content:space-between; align-items:center; padding:8px 0; }
        .os-brand { display:flex; gap:12px; align-items:center; } .os-brand-mark { font-size:28px; }
        .os-header h1 { margin:0; font-size:18px; } .os-header p { margin:2px 0 0; font-size:12px; opacity:.6; }
        .os-cap { font-size:12px; opacity:.65; max-width:40%; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
        .os-tabs { display:flex; gap:6px; margin:12px 0; }
        .os-tab { padding:8px 16px; border:1px solid var(--ui-border,#444); background:transparent; color:var(--ui-ink,#ddd);
            border-radius:6px; cursor:pointer; } .os-tab.active { background:var(--ui-brand,#3b6fd4); color:#fff; }
        .os-error { color:#d94848; padding:8px; }
        .os-view { display:flex; gap:16px; } .os-side { width:320px; flex-shrink:0; padding:12px;
            border:1px solid var(--ui-border,#333); border-radius:8px; }
        .os-side-head { display:flex; justify-content:space-between; align-items:center; }
        .os-side-head h2 { font-size:15px; margin:0; }
        .os-add-menu { display:flex; flex-wrap:wrap; gap:4px; margin:8px 0; }
        .os-add-menu button { padding:4px 8px; font-size:12px; cursor:pointer; border:1px solid var(--ui-border,#444);
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); border-radius:4px; }
        .os-doc-meta label, .os-field label, .os-form-card label { display:block; font-size:12px; margin:8px 0; }
        .os-doc-meta input, .os-field input, .os-field select, .os-form-card input { width:100%; box-sizing:border-box;
            padding:7px 9px; margin-top:3px; border:1px solid var(--ui-border,#444); border-radius:5px;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); }
        .os-block { padding:8px; margin-bottom:8px; border:1px solid var(--ui-border,#333); border-radius:6px; }
        .os-block-head { display:flex; justify-content:space-between; font-size:12px; }
        .os-block textarea { width:100%; box-sizing:border-box; margin-top:6px; padding:6px; font-family:inherit;
            border:1px solid var(--ui-border,#333); border-radius:4px; background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); }
        .os-work { flex:1; padding:12px; border:1px solid var(--ui-border,#333); border-radius:8px; }
        .os-work h2, .os-form-card h2 { font-size:15px; margin:0 0 10px; }
        .os-form-card { flex:1; padding:16px; border:1px solid var(--ui-border,#333); border-radius:8px; }
        .os-result { margin-top:12px; padding:10px; background:var(--ui-surface-2,#222); border-radius:6px;
            font-size:12px; white-space:pre-wrap; max-height:300px; overflow:auto; }
        .os-empty { padding:20px; opacity:.6; text-align:center; }
        .btn-primary, .btn-secondary { padding:7px 16px; border-radius:5px; cursor:pointer; border:1px solid var(--ui-border,#444); margin-top:8px; }
        .btn-primary { background:var(--ui-brand,#3b6fd4); color:#fff; } .btn-secondary { background:transparent; color:var(--ui-ink,#ddd); }
    `,
};
