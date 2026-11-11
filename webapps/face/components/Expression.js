/**
 * 表达式引擎
 * 变量树（分组） + 操作符栏 + 编辑器 + 结果面板 + 函数库
 */
import { get, post } from '../utils/http.js';
import { PageShell } from './common/PageShell.js';
import { Message } from '../../vue/ui/feedback.js';

const DEFAULT_GROUPS = [
    {
        id: 'g_default', name: '默认变量', collapsed: false,
        vars: [
            { id: 'v1', name: 'name', raw: 'World' },
            { id: 'v2', name: 'age', raw: '18' }
        ]
    }
];

const OPERATORS = [
    { label: '+', insert: ' + ' }, { label: '-', insert: ' - ' },
    { label: '*', insert: ' * ' }, { label: '/', insert: ' / ' },
    { label: '%', insert: ' % ' }, { label: '(', insert: '(' },
    { label: ')', insert: ')' },
    { label: '==', insert: ' == ' }, { label: '!=', insert: ' != ' },
    { label: '>', insert: ' > ' }, { label: '<', insert: ' < ' },
    { label: '&&', insert: ' && ' }, { label: '||', insert: ' || ' },
    { label: '!', insert: '!' }, { label: '?:', insert: ' ?  :  ' }
];

let _uidCounter = 100;
function nextUid(prefix) { return prefix + '_' + (++_uidCounter); }

export const Expression = {
    components: { PageShell },
    template: `
        <page-shell title="🧮 表达式引擎" sub="支持变量 / 运算符 / 内置函数">
            <template #actions>
                <button class="cs-btn" @click="fillExample">📝 示例</button>
                <button class="cs-btn" @click="editor=''; result='';">🗑 清空</button>
                <button class="cs-btn primary" :disabled="evaluating" @click="evaluate">
                    {{evaluating ? '⏳ 求值中...' : '▶ 求值'}}
                </button>
            </template>

            <div style="flex:1;display:flex;min-height:0;overflow:hidden;">
                <!-- 左：变量树 -->
                <aside class="expr-var-panel">
                    <div class="panel-title">📦 变量树<span class="panel-sub">以 $ 开头</span></div>
                    <div class="expr-var-scroll">
                        <div v-for="(g, gi) in groups" :key="g.id" class="var-group">
                            <div class="var-group-head" @click="g.collapsed = !g.collapsed">
                                <span class="toggle">{{g.collapsed ? '▶' : '▼'}}</span>
                                <span class="group-name">{{g.name}}</span>
                                <span class="group-actions" @click.stop>
                                    <button class="mini" @click="addVar(gi)">＋</button>
                                    <button class="mini" @click="renameGroup(gi)">✎</button>
                                    <button class="mini" @click="delGroup(gi)">×</button>
                                </span>
                            </div>
                            <div v-if="!g.collapsed" class="var-list">
                                <div v-for="(v, vi) in g.vars" :key="v.id" class="var-item"
                                     @click="insertText('$' + v.name)">
                                    <span class="var-name">\${{v.name}}</span>
                                    <span class="var-value">= {{v.raw}}</span>
                                    <span class="var-actions" @click.stop>
                                        <button class="mini" @click="editVar(gi, vi)">✎</button>
                                        <button class="mini" @click="delVar(gi, vi)">×</button>
                                    </span>
                                </div>
                                <div v-if="!g.vars.length" class="var-empty">空分组</div>
                            </div>
                        </div>
                    </div>
                    <div class="panel-footer">
                        <button class="cs-btn" @click="addGroup">＋ 分组</button>
                    </div>
                </aside>

                <!-- 中：编辑器 + 结果 -->
                <main class="expr-main">
                    <div class="op-bar">
                        <button v-for="(op, i) in operators" :key="i"
                                class="op-btn"
                                @click="insertText(op.insert)">{{op.label}}</button>
                    </div>
                    <textarea class="expr-editor" v-model="editor"
                              spellcheck="false"
                              placeholder="输入表达式，如：&#10;  'Hello, ' + $name + '! 今年 ' + $age + ' 岁&#10;  substring($name, 0, 3)&#10;  year(today())"></textarea>
                    <div class="expr-result">
                        <div class="expr-result-head">
                            <span>🎯 求值结果</span>
                            <span v-if="duration != null" style="font-size:11px;color:#64748b;">{{duration}}ms</span>
                        </div>
                        <pre :class="'expr-result-body ' + (resultType === 'success' ? 'ok' : (resultType === 'error' ? 'err' : ''))">{{result || '尚未求值'}}</pre>
                    </div>
                </main>

                <!-- 右：函数库 -->
                <aside class="expr-fn-panel">
                    <div class="panel-title">
                        📚 函数库
                        <input class="cs-input" style="width:120px;height:26px;" v-model="fnSearch"
                               placeholder="搜索函数..." />
                    </div>
                    <div class="expr-fn-scroll">
                        <div v-for="(cat, ci) in filteredFunctions" :key="ci" class="fn-cat">
                            <div class="fn-cat-title">{{cat.title}}</div>
                            <div v-for="(f, fi) in cat.functions" :key="fi"
                                 class="fn-item"
                                 @click="insertText(f.name + '(')">
                                <div class="fn-name">{{f.signature}}</div>
                                <div class="fn-desc">{{f.desc}}</div>
                                <div v-if="f.example" class="fn-example">例：{{f.example}}</div>
                            </div>
                        </div>
                        <div v-if="!filteredFunctions.length" class="var-empty">无匹配函数</div>
                    </div>
                </aside>
            </div>
        </page-shell>
    `,
    data() {
        return {
            groups: JSON.parse(JSON.stringify(DEFAULT_GROUPS)),
            editor: "'Hello, ' + $name + '! 今年 ' + $age + ' 岁'",
            operators: OPERATORS,
            fnSearch: '',
            functions: [],
            result: '',
            resultType: '',
            duration: null,
            evaluating: false,
            _editorEl: null
        };
    },
    computed: {
        filteredFunctions() {
            const kw = this.fnSearch.trim().toLowerCase();
            if (!kw) return this.functions;
            return this.functions.map(cat => ({
                ...cat,
                functions: (cat.functions || []).filter(f =>
                    (f.name || '').toLowerCase().includes(kw) ||
                    (f.desc || '').toLowerCase().includes(kw) ||
                    (f.signature || '').toLowerCase().includes(kw)
                )
            })).filter(cat => cat.functions.length);
        }
    },
    methods: {
        insertText(text) {
            const ta = this.$el.querySelector('.expr-editor');
            if (!ta) { this.editor += text; return; }
            const start = ta.selectionStart;
            const end = ta.selectionEnd;
            const before = this.editor.substring(0, start);
            const after = this.editor.substring(end);
            this.editor = before + text + after;
            this.$nextTick(() => {
                ta.focus();
                ta.selectionStart = ta.selectionEnd = start + text.length;
            });
        },
        addGroup() {
            const name = prompt('新分组名称', '变量组');
            if (!name) return;
            this.groups.push({
                id: nextUid('g'), name, collapsed: false, vars: []
            });
        },
        renameGroup(gi) {
            const g = this.groups[gi];
            const name = prompt('分组名称', g.name);
            if (name) g.name = name;
        },
        async delGroup(gi) {
            if (!confirm('删除分组及其中所有变量？')) return;
            this.groups.splice(gi, 1);
        },
        addVar(gi) {
            const g = this.groups[gi];
            const name = prompt('变量名（不用加 $）', 'myVar');
            if (!name) return;
            const cleanName = String(name).trim().replace(/^\$/, '');
            if (!/^[A-Za-z_]\w*$/.test(cleanName)) {
                alert('变量名只能包含字母/数字/下划线，且不能以数字开头');
                return;
            }
            if (g.vars.some(v => v.name === cleanName)) {
                alert('该分组已存在同名变量');
                return;
            }
            const raw = prompt('变量 $' + cleanName + ' 的值', '');
            if (raw === null) return;
            g.vars.push({ id: nextUid('v'), name: cleanName, raw });
        },
        editVar(gi, vi) {
            const v = this.groups[gi].vars[vi];
            const raw = prompt('变量 $' + v.name + ' 的值（支持 null / true / false / 数字 / JSON）', v.raw);
            if (raw !== null) v.raw = raw;
        },
        delVar(gi, vi) {
            this.groups[gi].vars.splice(vi, 1);
        },
        collectVariables() {
            const map = {};
            this.groups.forEach(g => {
                g.vars.forEach(v => {
                    map['$' + v.name] = this.parseValue(v.raw);
                });
            });
            return map;
        },
        parseValue(raw) {
            if (raw == null) return null;
            const s = String(raw).trim();
            if (s === '') return '';
            if (s === 'null') return null;
            if (s === 'true') return true;
            if (s === 'false') return false;
            if (/^-?\d+$/.test(s)) return Number(s);
            if (/^-?\d+\.\d+$/.test(s)) return Number(s);
            if (/^[\[{]/.test(s)) {
                try { return JSON.parse(s); } catch (e) { /* fallthrough */ }
            }
            return raw;
        },
        async loadFunctions() {
            try {
                const d = await get('/expression/api/functions');
                if (Array.isArray(d)) this.functions = d;
            } catch (e) {
                this.functions = [];
            }
        },
        async evaluate() {
            if (!this.editor.trim()) {
                Message.warning('请输入表达式');
                return;
            }
            this.evaluating = true;
            this.result = '求值中...';
            this.resultType = '';
            this.duration = null;
            try {
                const d = await post('/expression/api/evaluate', {
                    expression: this.editor,
                    variables: this.collectVariables()
                });
                if (d && d.success) {
                    this.resultType = 'success';
                    const v = d.result;
                    this.result = (typeof v === 'object') ? JSON.stringify(v, null, 2) : String(v);
                    this.duration = d.durationMs || 0;
                } else {
                    this.resultType = 'error';
                    this.result = '❌ ' + (d && d.error || '未知错误');
                    this.duration = d && d.durationMs;
                }
            } catch (e) {
                this.resultType = 'error';
                this.result = '❌ ' + e.message;
            } finally {
                this.evaluating = false;
            }
        },
        fillExample() {
            this.editor = [
                "'Hello, ' + $name + '! 今年 ' + $age + ' 岁，明年 ' + ($age + 1) + ' 岁",
                "// 试试这些：",
                "// substring($name, 0, 3)",
                "// toUpperCase($name) + ' / ' + length($name)",
                "// year(today()) + ' 年 ' + month(today()) + ' 月'",
                "// round(3.14159, 2)"
            ].join('\n');
        }
    },
    mounted() { this.loadFunctions(); },
    style: `
        .expr-var-panel {
            width: 240px; flex-shrink: 0;
            display: flex; flex-direction: column;
            border-right: 1px solid rgba(0,102,255,0.15);
            background: rgba(255,255,255,0.4);
        }
        .expr-fn-panel {
            width: 300px; flex-shrink: 0;
            display: flex; flex-direction: column;
            border-left: 1px solid rgba(0,102,255,0.15);
            background: rgba(255,255,255,0.4);
        }
        .expr-main {
            flex: 1; min-width: 0;
            display: flex; flex-direction: column;
            padding: 10px 14px; gap: 8px;
        }
        .panel-title {
            padding: 10px 14px; font-weight: 600;
            color: #0066ff; font-size: 13px;
            display: flex; justify-content: space-between;
            align-items: center;
            border-bottom: 1px solid rgba(0,102,255,0.15);
        }
        .panel-sub { font-size: 11px; color: #94a3b8; font-weight: normal; }
        .panel-footer {
            padding: 8px 12px;
            border-top: 1px solid rgba(0,102,255,0.15);
        }
        .expr-var-scroll, .expr-fn-scroll {
            flex: 1; overflow-y: auto; padding: 8px;
        }
        .var-group { margin-bottom: 6px; }
        .var-group-head {
            display: flex; align-items: center; gap: 6px;
            padding: 6px 8px; border-radius: 8px;
            cursor: pointer; font-size: 13px;
            font-weight: 600;
        }
        .var-group-head:hover { background: rgba(0,102,255,0.08); }
        .var-group-head .toggle {
            font-size: 10px; color: #94a3b8; width: 12px;
        }
        .var-group-head .group-name { flex: 1; }
        .var-group-head .group-actions { display: flex; gap: 2px; }
        .var-list { padding-left: 12px; }
        .var-item {
            display: flex; align-items: center; gap: 6px;
            padding: 4px 8px; border-radius: 6px;
            font-size: 12px; font-family: monospace;
            cursor: pointer;
        }
        .var-item:hover { background: rgba(0,102,255,0.08); }
        .var-name { color: #0066ff; font-weight: 600; }
        .var-value {
            color: #64748b; flex: 1;
            overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
        }
        .var-actions { display: flex; gap: 2px; }
        .var-empty { color: #94a3b8; font-size: 12px; padding: 8px; text-align: center; }
        .mini {
            background: transparent; border: none;
            color: #64748b; cursor: pointer;
            font-size: 12px; padding: 0 2px;
            font-family: inherit;
        }
        .mini:hover { color: #ef4444; }

        .op-bar {
            display: flex; gap: 3px; flex-wrap: wrap;
            padding-bottom: 8px;
            border-bottom: 1px solid rgba(0,102,255,0.1);
        }
        .op-btn {
            background: rgba(0,102,255,0.08);
            border: 1px solid rgba(0,102,255,0.25);
            color: #0066ff;
            border-radius: 6px;
            padding: 3px 9px;
            font-size: 13px;
            font-family: monospace;
            cursor: pointer;
            min-width: 26px;
        }
        .op-btn:hover { background: #0066ff; color: #fff; }
        .expr-editor {
            flex: 1;
            min-height: 180px;
            padding: 14px 16px;
            background: #0a0f1a;
            color: #e2e8f0;
            border: 1px solid rgba(0,102,255,0.25);
            border-radius: 12px;
            font-family: 'JetBrains Mono', monospace;
            font-size: 14px;
            line-height: 1.7;
            resize: vertical;
            outline: none;
            box-sizing: border-box;
        }
        .expr-editor:focus { border-color: #0066ff; box-shadow: 0 0 0 3px rgba(0,102,255,0.15); }
        .expr-result {
            height: 200px;
            background: #0a0f1a;
            border: 1px solid rgba(0,102,255,0.25);
            border-radius: 12px;
            display: flex; flex-direction: column;
            overflow: hidden;
            flex-shrink: 0;
        }
        .expr-result-head {
            padding: 8px 14px;
            background: rgba(0,102,255,0.1);
            color: #4da6ff; font-size: 13px; font-weight: 600;
            display: flex; justify-content: space-between;
        }
        .expr-result-body {
            flex: 1; margin: 0;
            padding: 12px 16px;
            color: #a5d6ff;
            font-family: 'JetBrains Mono', monospace;
            font-size: 13px;
            line-height: 1.6;
            overflow: auto;
            white-space: pre-wrap; word-break: break-all;
        }
        .expr-result-body.ok { color: #22c55e; }
        .expr-result-body.err { color: #ef4444; }

        .fn-cat { margin-bottom: 12px; }
        .fn-cat-title {
            font-size: 12.5px; font-weight: 600;
            color: #0066ff; margin-bottom: 6px;
        }
        .fn-item {
            padding: 6px 10px;
            border-radius: 8px;
            margin-bottom: 2px;
            cursor: pointer;
            border: 1px solid transparent;
        }
        .fn-item:hover {
            background: rgba(0,102,255,0.06);
            border-color: rgba(0,102,255,0.2);
        }
        .fn-name {
            font-family: monospace; font-size: 12px;
            color: #0066ff; font-weight: 600;
        }
        .fn-desc { font-size: 11px; color: #64748b; margin-top: 2px; }
        .fn-example {
            font-family: monospace; font-size: 10.5px;
            color: #94a3b8; margin-top: 3px;
            padding: 2px 6px;
            background: rgba(0,0,0,0.04);
            border-radius: 4px;
        }
    `
};