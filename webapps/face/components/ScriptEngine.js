/**
 * 脚本引擎
 * 5 种语言（python / java / c / cpp / rest） × 4 种执行模式
 * 文件上传 / 参数 JSON / 结果终端
 */
import { post } from '../utils/http.js';
import { PageShell } from './common/PageShell.js';
import { Message } from '../../vue/ui/feedback.js';

const LANG_OPTIONS = [
    { value: 'python', label: 'Python' },
    { value: 'java', label: 'Java' },
    { value: 'c', label: 'C' },
    { value: 'cpp', label: 'C++' },
    { value: 'rest', label: 'REST' }
];

const MODE_OPTIONS = [
    { value: 'source', label: '源码（需编译）' },
    { value: 'binary', label: '二进制 / Class' },
    { value: 'jar', label: 'JAR' },
    { value: 'directory', label: '目录' }
];

const EXAMPLES = {
    python: 'import sys, json\nparams = json.loads(sys.argv[1])\nprint("Hello, CodeStats!")\nprint("参数:", params)',
    java: 'public class Main {\n    public static void main(String[] args) {\n        System.out.println("Hello, CodeStats!");\n        for (String arg : args) System.out.println("arg: " + arg);\n    }\n}',
    c: '#include <stdio.h>\nint main(int argc, char *argv[]) {\n    printf("Hello, CodeStats!\\n");\n    return 0;\n}',
    cpp: '#include <iostream>\nusing namespace std;\nint main() {\n    cout << "Hello, CodeStats!" << endl;\n    return 0;\n}',
    rest: 'https://httpbin.org/get'
};

export const ScriptEngine = {
    components: { PageShell },
    template: `
        <page-shell title="⚙️ 脚本引擎" sub="Python / Java / C / C++ / REST">
            <template #actions>
                <button class="cs-btn" @click="fillExample">📋 示例</button>
                <button class="cs-btn" @click="clearAll">🗑 清空</button>
                <button class="cs-btn" @click="pickFile">📂 上传文件</button>
                <button class="cs-btn primary" :disabled="running" @click="execute">
                    {{running ? '⏳ 执行中...' : '▶ 执行'}}
                </button>
                <button class="cs-btn" @click="copyResult">📋 复制结果</button>
                <input type="file" ref="fileInput" style="display:none;"
                       accept=".py,.java,.c,.cpp,.jar,.txt" @change="onFileUpload" />
            </template>

            <div style="flex:1;display:flex;min-height:0;overflow:hidden;">
                <!-- 左侧配置 -->
                <aside class="se-config">
                    <div class="se-field">
                        <label>语言</label>
                        <select class="cs-input" v-model="language" @change="onLangChange">
                            <option v-for="o in langOptions" :key="o.value" :value="o.value">{{o.label}}</option>
                        </select>
                    </div>
                    <div class="se-field">
                        <label>执行模式</label>
                        <select class="cs-input" v-model="mode">
                            <option v-for="o in modeOptions" :key="o.value" :value="o.value">{{o.label}}</option>
                        </select>
                    </div>
                    <div v-if="language === 'java'" class="se-field">
                        <label>类名</label>
                        <input class="cs-input" v-model="className" placeholder="如 com.example.Main" />
                    </div>
                    <div v-if="language === 'java'" class="se-field">
                        <label>方法名</label>
                        <input class="cs-input" v-model="methodName" placeholder="默认 main" />
                    </div>
                    <div class="se-field">
                        <label>参数 (JSON)</label>
                        <textarea class="cs-input se-params" v-model="paramsJson"
                                  rows="5" placeholder='{"scriptParam":{"name":"hello"}}'></textarea>
                        <button class="cs-btn" style="margin-top:6px;" @click="formatJson">🎨 格式化</button>
                    </div>
                </aside>

                <!-- 右侧编辑器 + 结果 -->
                <main class="se-main">
                    <div class="se-editor-wrap">
                        <div class="se-editor-head">
                            <span>{{language}}</span>
                            <span v-if="uploadedFile" style="font-size:11px;color:#22c55e;">📎 {{uploadedFile}}</span>
                        </div>
                        <textarea class="se-editor" v-model="script" spellcheck="false"
                                  placeholder="在此输入或上传脚本源码..."></textarea>
                    </div>
                    <div class="se-result">
                        <div class="se-result-head">
                            <span>📄 执行结果</span>
                            <span v-if="duration != null" style="font-size:11px;color:#64748b;">{{duration}}ms</span>
                        </div>
                        <pre :class="'se-result-body ' + (resultType === 'success' ? 'ok' : (resultType === 'error' ? 'err' : ''))">{{output || '等待执行...'}}</pre>
                    </div>
                </main>
            </div>
        </page-shell>
    `,
    data() {
        return {
            language: 'python',
            mode: 'source',
            className: '',
            methodName: '',
            paramsJson: '{}',
            script: '',
            uploadedFile: '',
            running: false,
            output: '',
            resultType: '',
            duration: null,
            langOptions: LANG_OPTIONS,
            modeOptions: MODE_OPTIONS
        };
    },
    methods: {
        onLangChange() {
            // 切换语言时如果没有内容，自动填充示例
            if (!this.script.trim() || this._isExample(this.script)) {
                this.script = EXAMPLES[this.language] || '';
            }
        },
        _isExample(s) {
            return Object.values(EXAMPLES).some(ex => ex === s);
        },
        fillExample() {
            this.script = EXAMPLES[this.language] || '';
            this.uploadedFile = '';
        },
        clearAll() {
            this.script = '';
            this.output = '';
            this.resultType = '';
            this.duration = null;
            this.uploadedFile = '';
        },
        formatJson() {
            try {
                const parsed = JSON.parse(this.paramsJson);
                this.paramsJson = JSON.stringify(parsed, null, 2);
            } catch (e) {
                Message.warning('JSON 格式错误：' + e.message);
            }
        },
        pickFile() {
            const inp = this.$el.querySelector('input[type="file"]');
            if (inp) inp.click();
        },
        onFileUpload(e) {
            const f = e.target.files && e.target.files[0];
            if (!f) return;
            const reader = new FileReader();
            reader.onload = (ev) => {
                this.script = ev.target.result || '';
                this.uploadedFile = f.name;
                // 根据扩展名推断语言
                if (f.name.endsWith('.py')) this.language = 'python';
                else if (f.name.endsWith('.java')) this.language = 'java';
                else if (f.name.endsWith('.c')) this.language = 'c';
                else if (f.name.endsWith('.cpp')) this.language = 'cpp';
                else if (f.name.endsWith('.jar')) this.mode = 'jar';
                Message.success('已加载: ' + f.name);
            };
            reader.readAsText(f, 'UTF-8');
            e.target.value = '';
        },
        async execute() {
            if (!this.script.trim()) {
                Message.warning('请先在编辑器输入或上传脚本');
                return;
            }
            let params = {};
            try {
                const parsed = JSON.parse(this.paramsJson || '{}');
                params = parsed.scriptParam || parsed;
            } catch (e) {
                Message.error('参数 JSON 解析失败：' + e.message);
                return;
            }
            this.running = true;
            this.output = '⏳ 执行中...';
            this.resultType = '';
            this.duration = null;
            const t0 = Date.now();
            try {
                const body = {
                    scriptContent: this.script,
                    language: this.language,
                    executionMode: this.mode,
                    params
                };
                if (this.language === 'java') {
                    if (this.className) body.className = this.className;
                    if (this.methodName) body.methodName = this.methodName;
                }
                const d = await post('/script/api/execute', body);
                if (d && d.success) {
                    this.resultType = 'success';
                    this.output = '✅ 执行成功\n\n' + (d.output || '');
                } else {
                    this.resultType = 'error';
                    this.output = '❌ 执行失败\n\n' + (d && d.error || '未知错误');
                }
                this.duration = Date.now() - t0;
            } catch (e) {
                this.resultType = 'error';
                this.output = '❌ 请求异常：' + e.message;
                this.duration = Date.now() - t0;
            } finally {
                this.running = false;
            }
        },
        async copyResult() {
            if (!this.output) {
                Message.warning('无结果可复制');
                return;
            }
            try {
                if (navigator.clipboard && navigator.clipboard.writeText) {
                    await navigator.clipboard.writeText(this.output);
                    Message.success('已复制');
                } else {
                    const ta = document.createElement('textarea');
                    ta.value = this.output;
                    ta.style.cssText = 'position:fixed;left:-9999px;';
                    document.body.appendChild(ta);
                    ta.select();
                    document.execCommand('copy');
                    document.body.removeChild(ta);
                    Message.success('已复制');
                }
            } catch (e) {
                Message.error('复制失败');
            }
        }
    },
    mounted() {
        this.script = EXAMPLES[this.language] || '';
    },
    style: `
        .se-config {
            width: 300px; flex-shrink: 0;
            display: flex; flex-direction: column;
            padding: 14px 16px;
            gap: 12px;
            border-right: 1px solid rgba(0,102,255,0.15);
            background: rgba(255,255,255,0.4);
            overflow-y: auto;
        }
        .se-field label {
            display: block; font-size: 12.5px;
            font-weight: 600; color: #1e293b;
            margin-bottom: 4px;
        }
        .se-params {
            font-family: 'JetBrains Mono', monospace;
            font-size: 12px;
            resize: vertical;
        }
        .se-main {
            flex: 1; min-width: 0;
            display: flex; flex-direction: column;
            padding: 10px 14px; gap: 10px;
        }
        .se-editor-wrap {
            flex: 1; min-height: 0;
            display: flex; flex-direction: column;
            border-radius: 12px;
            overflow: hidden;
            border: 1px solid rgba(0,102,255,0.25);
        }
        .se-editor-head {
            padding: 6px 14px;
            background: rgba(0,102,255,0.08);
            display: flex; justify-content: space-between;
            align-items: center;
            font-size: 12px;
            color: #0066ff;
            font-family: monospace;
            font-weight: 600;
            text-transform: uppercase;
        }
        .se-editor {
            flex: 1; min-height: 0;
            padding: 12px 16px;
            background: #0a0f1a;
            color: #e2e8f0;
            border: none;
            outline: none;
            font-family: 'JetBrains Mono', monospace;
            font-size: 13px;
            line-height: 1.6;
            resize: none;
        }
        .se-result {
            height: 220px;
            display: flex; flex-direction: column;
            border-radius: 12px;
            overflow: hidden;
            border: 1px solid rgba(0,102,255,0.25);
        }
        .se-result-head {
            padding: 8px 14px;
            background: rgba(0,102,255,0.1);
            display: flex; justify-content: space-between;
            color: #4da6ff; font-size: 13px; font-weight: 600;
        }
        .se-result-body {
            flex: 1; min-height: 0;
            margin: 0;
            padding: 12px 16px;
            background: #0a0f1a;
            color: #a5d6ff;
            font-family: 'JetBrains Mono', monospace;
            font-size: 12.5px;
            line-height: 1.55;
            overflow: auto;
            white-space: pre-wrap; word-break: break-all;
        }
        .se-result-body.ok { color: #22c55e; }
        .se-result-body.err { color: #ef4444; }
    `
};