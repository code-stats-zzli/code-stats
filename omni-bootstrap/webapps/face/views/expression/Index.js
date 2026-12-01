/**
 * 表达式引擎（SimpleVue 组件版）
 *
 * 从 codestats 原版 webapps/demo/expression/expression.js 完整移植：
 *  - 变量分组树（新增/重命名/删除分组、变量的增删改、点击插入 $var）
 *  - 运算符面板（点击插入到光标处）
 *  - 函数库（从后端加载分类，支持搜索，点击插入）
 *  - 表达式求值（调用 /expression/api/evaluate，Ctrl+Enter 快捷键）
 *
 * 用 SimpleVue 的响应式数据 + template 替代原版命令式 DOM 操作。
 */
import { get, post } from '../../../vue/shared/http.js';

const OPERATORS = [
    { label: '+', insert: ' + ' }, { label: '-', insert: ' - ' },
    { label: '*', insert: ' * ' }, { label: '/', insert: ' / ' },
    { label: '%', insert: ' % ' }, { label: '(', insert: '(' },
    { label: ')', insert: ')' }, { label: '==', insert: ' == ' },
    { label: '!=', insert: ' != ' }, { label: '>', insert: ' > ' },
    { label: '<', insert: ' < ' }, { label: '>=', insert: ' >= ' },
    { label: '<=', insert: ' <= ' }, { label: '&&', insert: ' && ' },
    { label: '||', insert: ' || ' }, { label: '!', insert: '!' },
    { label: '?:', insert: ' ?  :  ' }, { label: ',', insert: ', ' }
];

function parseValue(raw) {
    if (raw == null) return null;
    const s = String(raw).trim();
    if (s === '') return '';
    if (s === 'null') return null;
    if (s === 'true') return true;
    if (s === 'false') return false;
    if (/^-?\d+(\.\d+)?$/.test(s)) return Number(s);
    if (/^[\[{]/.test(s)) { try { return JSON.parse(s); } catch (e) { /* ignore */ } }
    return String(raw);
}

let seq = 100;
const nextId = (p) => p + (++seq);

export const ExpressionModule = {
    name: 'expression-module',

    data() {
        return {
            groups: [
                { id: 'g1', name: '默认变量', collapsed: false, vars: [
                    { id: 'v1', name: 'name', raw: 'World' },
                    { id: 'v2', name: 'age', raw: '18' }
                ] }
            ],
            operators: OPERATORS,
            functionMeta: [],
            fnKeyword: '',
            expression: "'Hello, ' + $name + '! 今年 ' + $age + ' 岁'",
            result: '',
            resultKind: '',
            resultMeta: '',
            evaluating: false,
            error: ''
        };
    },

    computed: {
        filteredFunctions() {
            const kw = (this.fnKeyword || '').trim().toLowerCase();
            const out = [];
            (this.functionMeta || []).forEach(cat => {
                const matched = (cat.functions || []).filter(f =>
                    !kw ||
                    (f.name || '').toLowerCase().includes(kw) ||
                    (f.signature || '').toLowerCase().includes(kw) ||
                    (f.desc || '').toLowerCase().includes(kw));
                if (matched.length) out.push({ title: cat.title, functions: matched });
            });
            return out;
        }
    },

    mounted() {
        this.loadFunctions();
    },

    methods: {
        async loadFunctions() {
            try {
                const data = await get('/expression/api/functions');
                if (Array.isArray(data)) this.functionMeta = data;
                else this.error = '函数库加载失败：格式错误';
            } catch (e) {
                this.error = '函数库加载失败：' + (e.message || e);
            }
        },

        insertAtCursor(text) {
            const editor = this.$refs.exprEditor;
            if (!editor) { this.expression += text; return; }
            const start = editor.selectionStart != null ? editor.selectionStart : this.expression.length;
            const end = editor.selectionEnd != null ? editor.selectionEnd : start;
            const before = this.expression.substring(0, start);
            const after = this.expression.substring(end);
            this.expression = before + text + after;
            this.$nextTick(() => {
                editor.focus();
                const pos = start + text.length;
                try { editor.setSelectionRange(pos, pos); } catch (e) { /* ignore */ }
            });
        },

        onEditorKeydown(e) {
            if (e.ctrlKey && e.key === 'Enter') { e.preventDefault(); this.evaluate(); }
            else if (e.key === 'Tab') { e.preventDefault(); this.insertAtCursor('  '); }
        },

        toggleGroup(g) { g.collapsed = !g.collapsed; },

        addGroup() {
            const name = window.prompt('新分组名称', '变量组');
            if (!name || !name.trim()) return;
            this.groups.push({ id: nextId('g'), name: name.trim(), collapsed: false, vars: [] });
        },

        renameGroup(g) {
            const name = window.prompt('分组名称', g.name);
            if (name && name.trim()) g.name = name.trim();
        },

        delGroup(g) {
            if (!window.confirm('确定删除该分组及其中所有变量？')) return;
            const i = this.groups.indexOf(g);
            if (i >= 0) this.groups.splice(i, 1);
        },

        addVar(g) {
            if (!g) {
                if (!this.groups.length) this.groups.push({ id: nextId('g'), name: '默认变量', collapsed: false, vars: [] });
                g = this.groups[this.groups.length - 1];
            }
            const name = window.prompt('变量名（会自动加 $ 前缀）', 'myVar');
            if (!name) return;
            const clean = name.trim().replace(/^\$/, '');
            if (!/^[A-Za-z_]\w*$/.test(clean)) { window.alert('变量名只能包含字母、数字、下划线，且不能以数字开头'); return; }
            if (g.vars.some(v => v.name === clean)) { window.alert('该分组已存在同名变量'); return; }
            const raw = window.prompt('变量 $' + clean + ' 的值', '');
            if (raw === null) return;
            g.vars.push({ id: nextId('v'), name: clean, raw });
        },

        editVar(v) {
            const raw = window.prompt('变量 $' + v.name + ' 的值\n（支持 null / true / false / 数字 / JSON / 字符串）', v.raw);
            if (raw !== null) v.raw = raw;
        },

        delVar(g, v) {
            const i = g.vars.indexOf(v);
            if (i >= 0) g.vars.splice(i, 1);
        },

        insertVar(v) { this.insertAtCursor('$' + v.name); },
        truncate(s, n) { s = String(s == null ? '' : s); return s.length > n ? s.substring(0, n) + '…' : s; },

        collectVariables() {
            const map = {};
            this.groups.forEach(g => g.vars.forEach(v => { map['$' + v.name] = parseValue(v.raw); }));
            return map;
        },

        prettyPrint(value, type) {
            if (value === null || value === undefined) return '(null)';
            if (type === 'string') return value;
            if (typeof value === 'object') return JSON.stringify(value, null, 2);
            return String(value);
        },

        async evaluate() {
            const expr = (this.expression || '').trim();
            if (!expr) { this.result = '请输入表达式'; this.resultKind = 'error'; return; }
            this.evaluating = true;
            this.result = '求值中...';
            this.resultKind = '';
            this.resultMeta = '';
            this.error = '';
            try {
                const data = await post('/expression/api/evaluate', {
                    expression: expr,
                    variables: this.collectVariables()
                });
                if (data && data.success) {
                    this.result = this.prettyPrint(data.result, data.resultType);
                    this.resultKind = 'success';
                    this.resultMeta = '类型: ' + (data.resultType || '-') + ' · 耗时: ' + (data.durationMs ?? '-') + 'ms';
                } else {
                    this.result = '❌ ' + ((data && data.error) || '未知错误');
                    this.resultKind = 'error';
                    this.resultMeta = data && data.durationMs != null ? '耗时: ' + data.durationMs + 'ms' : '';
                }
            } catch (e) {
                this.result = '❌ 请求失败: ' + (e.message || e);
                this.resultKind = 'error';
            } finally {
                this.evaluating = false;
            }
        },

        clear() {
            this.expression = '';
            this.result = '尚未求值';
            this.resultKind = '';
            this.resultMeta = '';
        },

        example() {
            this.expression =
                "'Hello, ' + $name + '! 今年 ' + $age + ' 岁，明年 ' + ($age + 1) + ' 岁\n" +
                "// 试试这些（把下面任意一行取消注释）\n" +
                "// substring($name, 0, 3)\n" +
                "// toUpperCase($name) + ' / ' + length($name)\n" +
                "// round(3.14159, 2)\n" +
                "// ifNull($name, '匿名用户')";
        }
    },

    template: `
        <div class="expr-page">
            <div class="expr-grid">
                <div class="expr-panel expr-vars">
                    <div class="expr-panel-head">
                        <span>变量</span>
                        <span class="expr-head-btns">
                            <button class="face-btn xs" @click="addGroup">+ 组</button>
                            <button class="face-btn xs primary" @click="addVar(null)">+ 变量</button>
                        </span>
                    </div>
                    <div class="expr-var-tree">
                        <div class="expr-var-group" v-for="g in groups" :key="g.id">
                            <div class="expr-group-head" @click="toggleGroup(g)">
                                <span class="expr-toggle">{{ g.collapsed ? '▶' : '▼' }}</span>
                                <span class="expr-group-name">{{ g.name }}</span>
                                <span class="expr-group-actions">
                                    <button title="新增变量" @click.stop="addVar(g)">+</button>
                                    <button title="重命名" @click.stop="renameGroup(g)">✎</button>
                                    <button title="删除" @click.stop="delGroup(g)">×</button>
                                </span>
                            </div>
                            <div class="expr-var-list" v-show="!g.collapsed">
                                <div class="expr-var-item" v-for="v in g.vars" :key="v.id" @click="insertVar(v)" title="点击插入">
                                    <span class="expr-var-name">\${{ v.name }}</span>
                                    <span class="expr-var-value">= {{ truncate(v.raw, 18) }}</span>
                                    <span class="expr-var-actions">
                                        <button title="编辑值" @click.stop="editVar(v)">✎</button>
                                        <button title="删除" @click.stop="delVar(g, v)">×</button>
                                    </span>
                                </div>
                            </div>
                        </div>
                        <div v-if="!groups.length" class="expr-empty">暂无变量，点击"+ 变量"添加</div>
                    </div>
                    <div class="expr-panel-head expr-op-head"><span>运算符</span></div>
                    <div class="expr-ops">
                        <button v-for="(op, i) in operators" :key="i" @click="insertAtCursor(op.insert)">{{ op.label }}</button>
                    </div>
                </div>

                <div class="expr-panel expr-main">
                    <div class="expr-panel-head">
                        <span>表达式</span>
                        <span class="expr-head-btns">
                            <button class="face-btn xs" @click="example">示例</button>
                            <button class="face-btn xs" @click="clear">清空</button>
                            <button class="face-btn xs primary" :disabled="evaluating" @click="evaluate">{{ evaluating ? '求值中...' : '▶ 求值' }}</button>
                        </span>
                    </div>
                    <textarea ref="exprEditor" class="expr-editor" v-model="expression"
                              @keydown="onEditorKeydown" spellcheck="false"
                              placeholder="输入表达式，Ctrl+Enter 求值"></textarea>
                    <div class="expr-result-head">
                        <span>结果</span>
                        <span class="expr-result-meta">{{ resultMeta }}</span>
                    </div>
                    <pre class="expr-result" :class="resultKind">{{ result || '尚未求值' }}</pre>
                </div>

                <div class="expr-panel expr-fns">
                    <div class="expr-panel-head"><span>函数库</span></div>
                    <input class="expr-fn-search" v-model="fnKeyword" placeholder="搜索函数..." />
                    <div class="expr-fn-list">
                        <div class="expr-fn-cat" v-for="(cat, ci) in filteredFunctions" :key="ci">
                            <div class="expr-fn-cat-title">{{ cat.title }}</div>
                            <div class="expr-fn-item" v-for="(f, fi) in cat.functions" :key="fi"
                                 @click="insertAtCursor(f.name + '(')" :title="'点击插入 ' + f.name">
                                <div class="expr-fn-sig">{{ f.signature }}</div>
                                <div class="expr-fn-desc">{{ f.desc }}</div>
                                <div class="expr-fn-ex" v-if="f.example">例：{{ f.example }}</div>
                            </div>
                        </div>
                        <div v-if="!filteredFunctions.length" class="expr-empty">没有匹配的函数</div>
                    </div>
                </div>
            </div>
            <div class="expr-error" v-if="error">{{ error }}</div>
        </div>
    `,

    style: `
        .expr-page { padding: 4px; }
        .expr-grid { display: grid; grid-template-columns: 280px 1fr 300px; gap: 12px; min-height: 560px; }
        .expr-panel { background: var(--bg-card, #141922); border: 1px solid var(--border, #2a3441); border-radius: 12px; display: flex; flex-direction: column; overflow: hidden; }
        .expr-panel-head { display: flex; align-items: center; justify-content: space-between; padding: 10px 12px; font-weight: 600; border-bottom: 1px solid var(--border, #2a3441); background: var(--bg-head, #1a2230); }
        .expr-head-btns { display: flex; gap: 6px; }
        .face-btn.xs { padding: 4px 9px; font-size: 12px; border-radius: 6px; border: 1px solid var(--border, #2a3441); background: var(--bg-btn, #222c3a); color: var(--text, #dbe4f0); cursor: pointer; }
        .face-btn.xs.primary { background: var(--accent, #3b82f6); border-color: var(--accent, #3b82f6); color: #fff; }
        .face-btn.xs:disabled { opacity: .5; cursor: not-allowed; }
        .expr-var-tree { flex: 1; overflow: auto; padding: 8px; min-height: 160px; }
        .expr-var-group { margin-bottom: 8px; }
        .expr-group-head { display: flex; align-items: center; gap: 6px; padding: 6px 8px; cursor: pointer; background: var(--bg-head, #1a2230); border-radius: 6px; }
        .expr-toggle { width: 12px; color: var(--text-dim, #8b9bb0); }
        .expr-group-name { flex: 1; font-size: 13px; }
        .expr-group-actions button, .expr-var-actions button { border: none; background: transparent; color: var(--text-dim, #8b9bb0); cursor: pointer; padding: 0 5px; font-size: 13px; }
        .expr-group-actions button:hover, .expr-var-actions button:hover { color: var(--accent, #3b82f6); }
        .expr-var-list { padding: 4px 0 0 10px; }
        .expr-var-item { display: flex; align-items: center; gap: 6px; padding: 5px 8px; cursor: pointer; border-radius: 5px; font-size: 12px; }
        .expr-var-item:hover { background: var(--bg-hover, #232f3e); }
        .expr-var-name { color: var(--accent, #3b82f6); font-weight: 600; }
        .expr-var-value { flex: 1; color: var(--text-dim, #8b9bb0); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
        .expr-op-head { border-top: 1px solid var(--border, #2a3441); }
        .expr-ops { display: flex; flex-wrap: wrap; gap: 4px; padding: 10px; }
        .expr-ops button { min-width: 30px; height: 28px; border: 1px solid var(--border, #2a3441); border-radius: 5px; background: var(--bg-btn, #222c3a); color: var(--text, #dbe4f0); cursor: pointer; font-size: 12px; }
        .expr-ops button:hover { border-color: var(--accent, #3b82f6); color: var(--accent, #3b82f6); }
        .expr-main { min-width: 0; }
        .expr-editor { flex: 1; margin: 12px; padding: 12px; resize: none; border: 1px solid var(--border, #2a3441); border-radius: 8px; background: var(--bg-input, #0f1420); color: var(--text, #dbe4f0); font: 14px/1.6 ui-monospace, Consolas, monospace; min-height: 200px; }
        .expr-result-head { display: flex; justify-content: space-between; padding: 8px 12px; font-weight: 600; border-top: 1px solid var(--border, #2a3441); }
        .expr-result-meta { font-weight: 400; font-size: 12px; color: var(--text-dim, #8b9bb0); }
        .expr-result { margin: 0 12px 12px; padding: 12px; background: var(--bg-input, #0f1420); border-radius: 8px; min-height: 120px; max-height: 260px; overflow: auto; white-space: pre-wrap; word-break: break-all; font: 13px/1.6 ui-monospace, Consolas, monospace; }
        .expr-result.success { color: #4ade80; }
        .expr-result.error { color: #f87171; }
        .expr-fn-search { margin: 10px; padding: 8px 10px; border: 1px solid var(--border, #2a3441); border-radius: 6px; background: var(--bg-input, #0f1420); color: var(--text, #dbe4f0); }
        .expr-fn-list { flex: 1; overflow: auto; padding: 0 10px 10px; }
        .expr-fn-cat-title { font-size: 12px; font-weight: 600; color: var(--accent, #3b82f6); padding: 8px 0 4px; }
        .expr-fn-item { padding: 6px 8px; border-radius: 5px; cursor: pointer; border: 1px solid transparent; }
        .expr-fn-item:hover { background: var(--bg-hover, #232f3e); border-color: var(--border, #2a3441); }
        .expr-fn-sig { font: 12px ui-monospace, Consolas, monospace; color: var(--text, #dbe4f0); }
        .expr-fn-desc { font-size: 11px; color: var(--text-dim, #8b9bb0); }
        .expr-fn-ex { font-size: 11px; color: var(--accent-glow, #60a5fa); }
        .expr-empty { padding: 16px; text-align: center; color: var(--text-dim, #8b9bb0); font-size: 12px; }
        .expr-error { margin-top: 8px; color: #f87171; font-size: 12px; }
        @media (max-width: 1100px) { .expr-grid { grid-template-columns: 1fr; } }
    `
};
