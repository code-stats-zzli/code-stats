/**
 * 表达式引擎（内联实现，配合 ui-code-editor）
 *
 * 修复记录：
 *   原模板 `<span class="expr-var-name">${{k}}</span>` 里的 `${{k}}`
 *   在 JS 模板字符串中会被解析为 JS 插值 `${ {k} }` → 对象简写 `{k: k}`
 *   → ReferenceError: k is not defined（k 是 Vue 循环变量，JS 里不存在）
 *
 *   改为 `{{ '$' + k }}`：完全走 Vue 插值，无任何 `${` 组合
 */
import { get, post } from '../utils/http.js';
import { PageHeader } from './_PageHeader.js';

export const Expression = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="🧮 表达式引擎" sub="支持变量 / 运算符 / 内置函数">
                <button class="cs-btn" @click="fillExample">📝 示例</button>
                <button class="cs-btn primary" @click="evaluate" :disabled="evaluating">▶ 求值</button>
            </page-header>

            <div class="cs-page-body" style="flex-direction:row;gap:16px">
                <aside class="cs-panel" style="width:240px;flex-shrink:0">
                    <div class="cs-muted" style="margin-bottom:8px;font-size:12px">变量</div>
                    <div v-for="(v, k) in variables" :key="k" class="expr-var-item">
                        <span class="expr-var-name">{{ '$' + k }}</span>
                        <ui-input v-model="variables[k]" style="flex:1"></ui-input>
                    </div>
                    <button class="cs-btn" style="margin-top:8px;width:100%" @click="addVariable">+ 变量</button>
                </aside>

                <main class="cs-panel" style="flex:1;min-width:0;display:flex;flex-direction:column;gap:12px">
                    <ui-code-editor v-model="expression" language="javascript" height="180px"
                                    placeholder="输入表达式，如 'Hello, ' + $name"></ui-code-editor>
                    <div class="expr-result"
                         :class="{'expr-ok': resultType==='success','expr-err': resultType==='error'}">
                        <div class="expr-result-header">
                            <span>🎯 求值结果</span>
                            <span class="cs-muted" style="font-size:11px" v-if="duration">{{duration}} ms</span>
                        </div>
                        <pre class="expr-result-body">{{result}}</pre>
                    </div>
                </main>
            </div>
        </div>
    `,
    data() {
        return {
            variables: { name: 'World', age: '18' },
            expression: "'Hello, ' + $name + '! 今年 ' + $age + ' 岁'",
            result: '尚未求值',
            resultType: '',
            duration: 0,
            evaluating: false
        };
    },
    methods: {
        addVariable() {
            const name = prompt('变量名（不含 $ 前缀）');
            if (!name) return;
            this.variables[name] = '';
        },
        fillExample() {
            this.expression =
                "'Hello, ' + $name + '! 今年 ' + $age + ' 岁，明年 ' + ($age + 1) + ' 岁\\n" +
                "// 也可以试试：\\n" +
                "// toUpperCase($name)\\n" +
                "// year(today())";
        },
        async evaluate() {
            if (!this.expression.trim()) return;
            this.evaluating = true;
            this.result = '⏳ 求值中...';
            this.resultType = '';
            try {
                const vars = {};
                Object.entries(this.variables).forEach(([k, v]) => {
                    let parsed = v;
                    if (v === 'true') parsed = true;
                    else if (v === 'false') parsed = false;
                    else if (v === 'null') parsed = null;
                    else if (!isNaN(Number(v)) && v !== '') parsed = Number(v);
                    vars['$' + k] = parsed;
                });
                const data = await post('/expression/api/evaluate', {
                    expression: this.expression,
                    variables: vars
                });
                if (data.success) {
                    this.resultType = 'success';
                    this.result = typeof data.result === 'object'
                        ? JSON.stringify(data.result, null, 2)
                        : String(data.result);
                } else {
                    this.resultType = 'error';
                    this.result = '❌ ' + (data.error || '未知错误');
                }
                this.duration = data.durationMs || 0;
            } catch (e) {
                this.resultType = 'error';
                this.result = '❌ ' + e.message;
            } finally { this.evaluating = false; }
        }
    },
    style: `
    .expr-var-item{display:flex;align-items:center;gap:6px;margin-bottom:6px}
    .expr-var-name{font-family:var(--cs-font-mono);color:var(--cs-accent);font-weight:600;font-size:12px;min-width:60px}
    .expr-result{border:1px solid rgba(0,102,255,.2);border-radius:12px;background:#0a0f1a;overflow:hidden}
    .expr-result-header{display:flex;justify-content:space-between;padding:8px 14px;background:rgba(0,102,255,.1);color:var(--cs-accent);font-size:13px;font-weight:600}
    .expr-result-body{margin:0;padding:12px 16px;color:#a5d6ff;font-family:var(--cs-font-mono);font-size:13px;line-height:1.6;overflow:auto;max-height:240px;white-space:pre-wrap}
    .expr-ok .expr-result-body{color:#22c55e}
    .expr-err .expr-result-body{color:#ef4444}
    `
};