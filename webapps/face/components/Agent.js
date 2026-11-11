/**
 * AI Agent：整合「部署 + 对话 + 开源工具」三个子 Tab
 */
import { get, post } from '../utils/http.js';
import { PageHeader } from './_PageHeader.js';

export const Agent = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="🧠 AI Agent" sub="对话 / 部署 / 开源工具">
                <button class="cs-btn" :class="{active: tab==='chat'}" @click="tab='chat'">💬 对话</button>
                <button class="cs-btn" :class="{active: tab==='deploy'}" @click="tab='deploy'">⚙️ 部署</button>
                <button class="cs-btn" :class="{active: tab==='opensource'}" @click="tab='opensource'">🧰 开源工具</button>
            </page-header>

            <div class="cs-page-body">
                <!-- 对话 Tab -->
                <div v-if="tab==='chat'" class="agent-chat-wrap">
                    <div class="cs-panel agent-config-panel">
                        <div class="agent-config-row">
                            <label>模型</label>
                            <ui-select v-model="model" :options="modelOptions"></ui-select>
                        </div>
                        <div class="agent-config-row">
                            <label>温度</label>
                            <ui-input-number v-model="temperature" :min="0" :max="2" :step="0.1"></ui-input-number>
                        </div>
                        <div class="agent-config-row">
                            <label>后端</label>
                            <ui-select v-model="backend" :options="backendOptions"></ui-select>
                        </div>
                        <div class="agent-config-row" v-if="backend==='custom'">
                            <label>URL</label>
                            <ui-input v-model="customUrl" placeholder="https://..."></ui-input>
                        </div>
                        <div class="agent-config-row" v-if="backend==='custom'">
                            <label>Key</label>
                            <ui-input v-model="customKey" type="password"></ui-input>
                        </div>
                    </div>
                    <div class="cs-panel agent-chat-panel">
                        <ui-chat :messages="messages" :loading="loading" @send="send"></ui-chat>
                    </div>
                </div>

                <!-- 部署 Tab -->
                <div v-if="tab==='deploy'" class="cs-panel" style="overflow:auto">
                    <h3 style="color:var(--cs-accent);margin-top:0">🚀 本地部署 DeepSeek</h3>
                    <p class="cs-muted">通过 Ollama 部署 DeepSeek 系列模型</p>

                    <div class="deploy-step">
                        <h4>1️⃣ 安装 Ollama</h4>
                        <div style="display:flex;gap:8px;flex-wrap:wrap">
                            <a class="cs-btn" target="_blank" href="https://ollama.com/download/windows">Windows</a>
                            <a class="cs-btn" target="_blank" href="https://ollama.com/download/mac">macOS</a>
                            <a class="cs-btn" target="_blank" href="https://ollama.com/download/linux">Linux</a>
                        </div>
                    </div>

                    <div class="deploy-step">
                        <h4>2️⃣ 检查状态</h4>
                        <button class="cs-btn" @click="checkStatus">🔍 检查服务</button>
                        <div v-if="statusMsg" class="deploy-status">{{statusMsg}}</div>
                    </div>

                    <div class="deploy-step">
                        <h4>3️⃣ 下载模型</h4>
                        <div style="display:flex;gap:8px;flex-wrap:wrap;align-items:center">
                            <ui-input v-model="modelName" placeholder="deepseek-r1:7b"></ui-input>
                            <button class="cs-btn primary" @click="pullModel">📥 下载</button>
                        </div>
                        <pre v-if="pullLog" class="deploy-log">{{pullLog}}</pre>
                    </div>

                    <div class="deploy-step">
                        <h4>4️⃣ 运行测试</h4>
                        <button class="cs-btn" @click="runModel">▶️ 运行</button>
                        <div v-if="runMsg" class="deploy-status">{{runMsg}}</div>
                    </div>
                </div>

                <!-- 开源工具 Tab -->
                <div v-if="tab==='opensource'" class="cs-page-body" style="margin:0">
                    <iframe class="agent-iframe" src="../opensource/opensource.html" title="开源工具"></iframe>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            tab: 'chat',
            // 对话
            model: 'deepseek-r1:7b',
            temperature: 0.7,
            backend: 'ollama',
            customUrl: '',
            customKey: '',
            messages: [{ role: 'assistant', content: '你好！我是 DeepSeek AI 助手。请问有什么可以帮助你的？' }],
            loading: false,
            // 部署
            modelName: 'deepseek-r1:7b',
            statusMsg: '',
            pullLog: '',
            runMsg: '',
            modelOptions: [
                { value: 'deepseek-r1:1.5b', label: 'DeepSeek-R1 1.5B' },
                { value: 'deepseek-r1:7b',   label: 'DeepSeek-R1 7B (推荐)' },
                { value: 'deepseek-r1:8b',   label: 'DeepSeek-R1 8B' },
                { value: 'deepseek-r1:14b',  label: 'DeepSeek-R1 14B' },
                { value: 'deepseek-coder:6.7b', label: 'DeepSeek-Coder 6.7B' }
            ],
            backendOptions: [
                { value: 'ollama',    label: '本地 Ollama' },
                { value: 'deepseek',  label: 'DeepSeek 官方' },
                { value: 'custom',    label: '自定义 API' },
                { value: 'project',   label: '📖 项目助手' }
            ]
        };
    },
    methods: {
        async send(text) {
            if (!text || !text.trim()) return;
            this.messages.push({ role: 'user', content: text });
            this.loading = true;
            try {
                const body = {
                    model: this.model,
                    messages: this.messages.slice(),
                    temperature: this.temperature,
                    backend: this.backend
                };
                if (this.backend === 'custom') {
                    body.customUrl = this.customUrl;
                    body.customKey = this.customKey;
                }
                const data = await post('/agent/api/chat', body);
                if (data.error) throw new Error(data.error);
                this.messages.push({
                    role: 'assistant',
                    content: data.response || data.message || '（无回复）'
                });
            } catch (e) {
                this.messages.push({ role: 'assistant', content: '❌ ' + e.message });
            } finally {
                this.loading = false;
            }
        },
        async checkStatus() {
            this.statusMsg = '⏳ 检查中...';
            try {
                const d = await get('/agent/api/ollama/status');
                this.statusMsg = d.status === 'ok'
                    ? `✅ 正常 v${d.version || '?'} @ ${d.url || 'localhost'}`
                    : `❌ ${d.message || '未运行'}`;
            } catch (e) { this.statusMsg = '❌ ' + e.message; }
        },
        async pullModel() {
            this.pullLog = '⏳ 正在拉取 ' + this.modelName + '...';
            try {
                const d = await post('/agent/api/ollama/pull', { model: this.modelName });
                this.pullLog = d.success ? '✅ 模型下载完成！' : `❌ ${d.message}`;
            } catch (e) { this.pullLog = '❌ ' + e.message; }
        },
        async runModel() {
            this.runMsg = '⏳ 启动中...';
            try {
                const d = await post('/agent/api/ollama/run', { model: this.modelName });
                this.runMsg = d.success ? `✅ ${d.message}` : `❌ ${d.message}`;
            } catch (e) { this.runMsg = '❌ ' + e.message; }
        }
    },
    style: `
    .agent-chat-wrap{display:flex;gap:16px;flex:1;min-height:0}
    .agent-config-panel{width:260px;flex-shrink:0;gap:12px}
    .agent-config-row{display:flex;flex-direction:column;gap:4px}
    .agent-config-row label{font-size:12px;color:var(--cs-text-muted);font-weight:600}
    .agent-chat-panel{flex:1;min-width:0;display:flex;flex-direction:column;padding:0}
    .agent-iframe{width:100%;height:100%;border:none;border-radius:16px;background:transparent}
    .deploy-step{margin:16px 0;padding:12px 14px;background:rgba(0,102,255,.04);border-radius:12px;border-left:3px solid var(--cs-accent)}
    .deploy-step h4{margin:0 0 8px;font-size:14px;color:var(--cs-accent)}
    .deploy-status{margin-top:8px;font-family:var(--cs-font-mono);font-size:12px;color:var(--cs-text-muted)}
    .deploy-log{background:#0a0f1a;color:#a5d6ff;padding:10px 14px;border-radius:10px;font-size:12px;max-height:200px;overflow:auto;margin:8px 0 0;font-family:var(--cs-font-mono)}
    `
};