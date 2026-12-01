/**
 * 脚本引擎（SimpleVue 组件版）
 *
 * 从 codestats 原版 webapps/demo/scriptengine 移植：
 *  - 语言选择（Python / Java / C / C++ / REST）
 *  - 代码编辑器（示例、清空、字符统计）
 *  - 执行脚本 (/script/api/execute)，显示输出/错误
 *  - 上传脚本文件执行 (/script/api/upload)
 */
import { post, postForm, apiUrl } from '../../../vue/shared/http.js';

const EXAMPLES = {
    python: '# Python 示例\nprint("Hello, Omni!")\n\nnumbers = [1, 2, 3, 4, 5]\nprint("总和:", sum(numbers))',
    java: 'public class Main {\n    public static void main(String[] args) {\n        System.out.println("Hello, Omni!");\n    }\n}',
    c: '#include <stdio.h>\nint main() {\n    printf("Hello, Omni!\\n");\n    return 0;\n}',
    cpp: '#include <iostream>\nint main() {\n    std::cout << "Hello, Omni!" << std::endl;\n    return 0;\n}',
    rest: 'GET https://httpbin.org/get'
};

export const ScriptEngineModule = {
    name: 'scriptengine-module',

    data() {
        return {
            language: 'python',
            languages: [
                { value: 'python', label: 'Python' },
                { value: 'java', label: 'Java' },
                { value: 'c', label: 'C' },
                { value: 'cpp', label: 'C++' },
                { value: 'rest', label: 'REST' }
            ],
            scriptContent: EXAMPLES.python,
            output: '',
            error: '',
            running: false,
            startTime: 0,
            duration: 0,
            uploadedName: ''
        };
    },

    computed: {
        charCount() { return (this.scriptContent || '').length; },
        lineCount() { return (this.scriptContent || '').split('\n').length; }
    },

    methods: {
        changeLanguage() {
            this.scriptContent = EXAMPLES[this.language] || '';
            this.output = '';
            this.error = '';
        },

        loadExample() {
            this.scriptContent = EXAMPLES[this.language] || '';
            this.output = '';
            this.error = '';
        },

        clear() { this.scriptContent = ''; this.output = ''; this.error = ''; },

        async run() {
            if (!this.scriptContent.trim()) { this.error = '脚本内容为空'; return; }
            this.running = true;
            this.error = '';
            this.output = '';
            this.startTime = Date.now();
            try {
                const payload = {
                    language: this.language,
                    scriptContent: this.scriptContent
                };
                // Java 支持 source/binary/jar/directory 执行模式，其余语言用默认执行器
                if (this.language === 'java' || this.language === 'c' || this.language === 'cpp') {
                    payload.executorType = 'source';
                }
                const res = await post('/script/api/execute', payload);
                this.duration = Date.now() - this.startTime;
                if (res && res.success) this.output = res.output == null ? '(无输出)' : String(res.output);
                else this.error = (res && res.error) || '执行失败';
            } catch (e) {
                this.duration = Date.now() - this.startTime;
                this.error = '执行失败：' + (e.message || e);
            } finally {
                this.running = false;
            }
        },

        async onUpload(e) {
            const file = e.target.files && e.target.files[0];
            if (!file) return;
            this.running = true;
            this.error = '';
            this.output = '';
            this.uploadedName = file.name;
            const fd = new FormData();
            fd.append('file', file);
            fd.append('language', this.language);
            try {
                const res = await postForm('/script/api/upload', fd);
                if (res && res.success) this.output = res.output == null ? '(无输出)' : String(res.output);
                else this.error = (res && res.error) || '执行失败';
            } catch (err) {
                this.error = '上传执行失败：' + (err.message || err);
            } finally {
                this.running = false;
            }
        },

        onEditorKeydown(e) {
            if (e.ctrlKey && e.key === 'Enter') { e.preventDefault(); this.run(); }
            if (e.key === 'Tab') {
                e.preventDefault();
                const el = e.target;
                const s = el.selectionStart, en = el.selectionEnd;
                this.scriptContent = this.scriptContent.substring(0, s) + '    ' + this.scriptContent.substring(en);
                this.$nextTick(() => { try { el.setSelectionRange(s + 4, s + 4); } catch (err) {} });
            }
        }
    },

    template: `
        <div class="se-page">
            <div class="se-toolbar">
                <label>语言
                    <select v-model="language" @change="changeLanguage">
                        <option v-for="l in languages" :key="l.value" :value="l.value">{{ l.label }}</option>
                    </select>
                </label>
                <label class="se-file">
                    上传脚本 <input type="file" @change="onUpload">
                </label>
                <span class="se-file-name" v-if="uploadedName">{{ uploadedName }}</span>
                <div class="se-spacer"></div>
                <button class="face-btn xs" @click="loadExample">示例</button>
                <button class="face-btn xs" @click="clear">清空</button>
                <button class="face-btn xs primary" :disabled="running" @click="run">{{ running?'执行中...':'▶ 执行 (Ctrl+Enter)' }}</button>
            </div>
            <div class="se-grid">
                <div class="se-editor-wrap">
                    <div class="se-pane-head">
                        <span>代码编辑器</span>
                        <span class="se-muted">{{ lineCount }} 行 · {{ charCount }} 字符</span>
                    </div>
                    <textarea class="se-editor" v-model="scriptContent" @keydown="onEditorKeydown" spellcheck="false" placeholder="输入脚本代码..."></textarea>
                </div>
                <div class="se-output-wrap">
                    <div class="se-pane-head">
                        <span>执行结果</span>
                        <span class="se-muted" v-if="duration">耗时 {{ duration }}ms</span>
                    </div>
                    <pre class="se-output" :class="{error:!!error}">{{ error || output || '尚未执行' }}</pre>
                </div>
            </div>
        </div>
    `,

    style: `
        .se-page { padding:4px; }
        .se-toolbar { display:flex; align-items:center; gap:12px; margin-bottom:12px; padding:10px; background:var(--bg-head,#1a2230); border-radius:8px; flex-wrap:wrap; }
        .se-toolbar label { display:flex; align-items:center; gap:6px; font-size:13px; }
        .se-toolbar select { padding:6px 10px; background:var(--bg-input,#0f1420); border:1px solid var(--border,#2a3441); border-radius:6px; color:var(--text,#dbe4f0); }
        .se-file input { font-size:12px; }
        .se-file-name { color:var(--accent,#3b82f6); font-size:12px; }
        .se-spacer { flex:1; }
        .face-btn.xs { padding:6px 12px; font-size:12px; border-radius:6px; border:1px solid var(--border,#2a3441); background:var(--bg-btn,#222c3a); color:var(--text,#dbe4f0); cursor:pointer; }
        .face-btn.xs.primary { background:var(--accent,#3b82f6); border-color:var(--accent,#3b82f6); color:#fff; }
        .face-btn.xs:disabled { opacity:.5; cursor:not-allowed; }
        .se-grid { display:grid; grid-template-columns:1fr 1fr; gap:12px; min-height:520px; }
        .se-editor-wrap, .se-output-wrap { border:1px solid var(--border,#2a3441); border-radius:10px; overflow:hidden; display:flex; flex-direction:column; background:var(--bg-card,#141922); }
        .se-pane-head { display:flex; justify-content:space-between; padding:10px 12px; font-weight:600; border-bottom:1px solid var(--border,#2a3441); }
        .se-muted { color:var(--text-dim,#8b9bb0); font-weight:400; font-size:12px; }
        .se-editor { flex:1; margin:10px; padding:12px; resize:none; border:1px solid var(--border,#2a3441); border-radius:8px; background:var(--bg-input,#0f1420); color:var(--text,#dbe4f0); font:13px/1.6 ui-monospace,Consolas,monospace; }
        .se-output { flex:1; margin:10px; padding:12px; background:var(--bg-input,#0f1420); border-radius:8px; overflow:auto; white-space:pre-wrap; word-break:break-all; font:13px/1.6 ui-monospace,Consolas,monospace; }
        .se-output.error { color:#f87171; }
        @media (max-width:1000px) { .se-grid { grid-template-columns:1fr; } }
    `
};
