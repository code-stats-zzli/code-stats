/**
 * 脚本引擎模块（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + UiSelect + vue/shared/http
 */
import { ModulePage } from '../_shared/index.js';
import { scriptApi } from '../_api/index.js';

export const ScriptModule = {
    name: 'face-script-module',
    components: { 'module-page': ModulePage },
    data() {
        return {
            loading: false,
            error: '',
            language: 'python',
            languages: [
                { value: 'python', label: 'Python' },
                { value: 'java', label: 'Java' },
                { value: 'javascript', label: 'JavaScript' },
                { value: 'c', label: 'C' },
                { value: 'cpp', label: 'C++' },
                { value: 'rest', label: 'REST API' }
            ],
            code: 'print("Hello, CodeStats!")',
            output: '',
            elapsed: 0
        };
    },
    computed: {
        actions() {
            return [
                { key: 'run', label: this.loading ? '执行中' : '运行', icon: '▶', primary: true, disabled: this.loading || !this.code.trim() },
                { key: 'clear', label: '清空', icon: '🗑️' }
            ];
        }
    },
    methods: {
        onAction(key) {
            if (key === 'run') this.run();
            else if (key === 'clear') this.clear();
        },
        async run() {
            if (!this.code.trim()) return;
            this.loading = true; this.error = ''; this.output = '';
            const start = Date.now();
            try {
                const data = await scriptApi.execute({ language: this.language, code: this.code });
                this.output = typeof data === 'string' ? data : (data.output || data.result || JSON.stringify(data, null, 2));
                this.elapsed = Date.now() - start;
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        clear() { this.code = ''; this.output = ''; this.error = ''; this.elapsed = 0; }
    },
    template: `
        <module-page title="脚本引擎" sub="在线执行 Python / Java / JavaScript / C / C++"
                     icon="⚡" :actions="actions" :loading="loading" :error="error"
                     @action="onAction" @retry="run">

            <div class="sc-grid">
                <div class="sc-pane">
                    <div class="sc-pane-head">
                        <span>代码输入</span>
                        <select v-model="language" class="sc-lang">
                            <option v-for="l in languages" :key="l.value" :value="l.value">{{ l.label }}</option>
                        </select>
                    </div>
                    <textarea v-model="code" class="sc-code" spellcheck="false"
                              placeholder="在此输入脚本代码..."></textarea>
                </div>
                <div class="sc-pane">
                    <div class="sc-pane-head">执行输出</div>
                    <pre class="sc-output" v-if="output">{{ output }}</pre>
                    <div class="sc-output-empty" v-else>点击「运行」查看输出</div>
                </div>
            </div>
        </module-page>
    `,
    style: ''
};
