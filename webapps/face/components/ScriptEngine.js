/**
 * 脚本引擎（整合原参数配置 + 源码编辑 + 结果）
 */
import { post } from '../utils/http.js';
import { PageHeader } from './_PageHeader.js';

export const ScriptEngine = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="⚙️ 脚本引擎" sub="Python / Java / C / C++ / REST">
                <button class="cs-btn primary" @click="execute" :disabled="running">▶ 执行</button>
                <button class="cs-btn" @click="copyResult">📋 复制结果</button>
            </page-header>

            <div class="cs-page-body" style="flex-direction:row;gap:16px">
                <aside class="cs-panel" style="width:320px;flex-shrink:0;gap:10px">
                    <ui-form-item label="语言">
                        <ui-select v-model="language" :options="langOptions"></ui-select>
                    </ui-form-item>
                    <ui-form-item label="执行模式">
                        <ui-select v-model="mode" :options="modeOptions"></ui-select>
                    </ui-form-item>
                    <ui-form-item label="参数 (JSON)">
                        <ui-textarea v-model="params" :rows="4"></ui-textarea>
                    </ui-form-item>
                </aside>

                <main class="cs-panel" style="flex:1;min-width:0;display:flex;flex-direction:column;gap:12px">
                    <ui-code-editor v-model="script" :language="editorLang" height="320px"></ui-code-editor>
                    <ui-terminal :content="output" title="执行结果"></ui-terminal>
                </main>
            </div>
        </div>
    `,
    data() {
        return {
            language: 'python',
            mode: 'source',
            params: '{}',
            script: '',
            output: '点击「执行」查看结果',
            running: false,
            langOptions: [
                { value: 'python', label: 'Python' },
                { value: 'java',   label: 'Java' },
                { value: 'c',      label: 'C' },
                { value: 'cpp',    label: 'C++' },
                { value: 'rest',   label: 'REST' }
            ],
            modeOptions: [
                { value: 'source',    label: '源码' },
                { value: 'binary',    label: '二进制 / Class' },
                { value: 'jar',       label: 'JAR' },
                { value: 'directory', label: '目录' }
            ]
        };
    },
    computed: {
        editorLang() {
            return { python:'python', java:'java', c:'c', cpp:'cpp', rest:'plaintext' }[this.language] || 'plaintext';
        }
    },
    watch: {
        language(v) { this.fillExample(v); }
    },
    methods: {
        fillExample(lang) {
            const ex = {
                python: 'import sys, json\nparams = json.loads(sys.argv[1])\nprint("Hello, CodeStats!")\nprint("参数:", params)',
                java: 'public class Main {\n    public static void main(String[] args) {\n        System.out.println("Hello, CodeStats!");\n    }\n}',
                c: '#include <stdio.h>\nint main(int argc, char *argv[]) {\n    printf("Hello, CodeStats!\\n");\n    return 0;\n}',
                cpp: '#include <iostream>\nusing namespace std;\nint main() {\n    cout << "Hello, CodeStats!" << endl;\n    return 0;\n}',
                rest: 'https://httpbin.org/get'
            };
            this.script = ex[lang] || '';
        },
        async execute() {
            if (!this.script.trim()) { this.output = '❌ 请先输入脚本内容'; return; }
            this.running = true;
            this.output = '⏳ 执行中...';
            try {
                let parsedParams = {};
                try { parsedParams = JSON.parse(this.params || '{}'); } catch (e) { parsedParams = {}; }
                const data = await post('/script/api/execute', {
                    scriptContent: this.script,
                    language: this.language,
                    executionMode: this.mode,
                    params: parsedParams.scriptParam || parsedParams
                });
                if (data.success) {
                    this.output = '✅ 执行成功\n\n' + (data.output || '');
                } else {
                    this.output = '❌ 执行失败\n\n' + (data.error || '');
                }
            } catch (e) {
                this.output = '❌ 请求异常：' + e.message;
            } finally { this.running = false; }
        },
        async copyResult() {
            try {
                await navigator.clipboard.writeText(this.output);
                alert('已复制');
            } catch (e) { alert('复制失败'); }
        }
    },
    mounted() { this.fillExample('python'); }
};