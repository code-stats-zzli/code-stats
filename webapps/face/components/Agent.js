import { apiUrl } from '../api.js';

export const Agent = {
    template: `
        <div class="card">
            <h2 style="margin-bottom:16px; color:#0066ff;">🧠 AI Agent</h2>
            <div style="display:flex; gap:20px; flex-wrap:wrap;">
                <div style="flex:1; min-width:280px;">
                    <h3 style="margin-bottom:12px;">⚙️ 部署配置</h3>
                    <div class="form-row"><label>模型</label><ui-input v-model="modelName" class="field"/></div>
                    <div class="form-row"><label>状态</label><span>{{statusMsg || '未检测'}}</span></div>
                    <div style="display:flex; gap:8px; margin-top:12px;">
                        <ui-button size="small" @click="checkStatus">检查状态</ui-button>
                        <ui-button size="small" @click="pullModel">下载模型</ui-button>
                        <ui-button size="small" @click="runModel">运行</ui-button>
                    </div>
                </div>
                <div style="flex:2; min-width:320px;">
                    <h3 style="margin-bottom:12px;">💬 对话</h3>
                    <div style="display:flex; gap:8px; margin-bottom:12px;">
                        <ui-select v-model="selectedModel" :options="[{value:'deepseek-r1:7b', label:'DeepSeek-R1 7B'}, {value:'deepseek-coder:6.7b', label:'DeepSeek-Coder 6.7B'}]"/>
                        <ui-input-number v-model="temperature" :step="0.1" :min="0" :max="2"/>
                        <ui-select v-model="backend" :options="[{value:'ollama', label:'Ollama'}, {value:'deepseek', label:'DeepSeek API'}]"/>
                    </div>
                    <div class="chat-area">
                        <div v-for="(msg, i) in messages" :key="i" :class="['msg', 'msg-' + msg.role]">{{msg.content}}</div>
                        <div v-if="loading" style="color:#0066ff; font-size:13px;">🤖 正在思考...</div>
                    </div>
                    <div style="display:flex; gap:8px; margin-top:12px;">
                        <ui-textarea v-model="inputText" placeholder="输入问题..." :rows="2" style="flex:1;"/>
                        <ui-button type="primary" @click="send">发送</ui-button>
                    </div>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            modelName: 'deepseek-r1:7b',
            selectedModel: 'deepseek-r1:7b',
            temperature: 0.7,
            backend: 'ollama',
            messages: [{ role: 'assistant', content: '你好！我是 DeepSeek AI 助手。' }],
            inputText: '', loading: false, statusMsg: ''
        };
    },
    methods: {
        async checkStatus() {
            try {
                const r = await fetch(apiUrl('/agent/api/ollama/status'));
                const d = await r.json();
                this.statusMsg = d.status === 'ok' ? `✅ 正常 v${d.version}` : `❌ ${d.message}`;
            } catch (e) { this.statusMsg = `❌ ${e.message}`; }
        },
        async pullModel() {
            try {
                const r = await fetch(apiUrl('/agent/api/ollama/pull'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ model: this.modelName }) });
                const d = await r.json();
                Message[d.success ? 'success' : 'error'](d.success ? '模型下载完成' : d.message);
            } catch (e) { Message.error(e.message); }
        },
        async runModel() {
            try {
                const r = await fetch(apiUrl('/agent/api/ollama/run'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ model: this.modelName }) });
                const d = await r.json();
                this.statusMsg = d.success ? `✅ ${d.message}` : `❌ ${d.message}`;
            } catch (e) { this.statusMsg = `❌ ${e.message}`; }
        },
        async send() {
            if (!this.inputText.trim()) return;
            const q = this.inputText;
            this.messages.push({ role: 'user', content: q });
            this.inputText = '';
            this.loading = true;
            try {
                const r = await fetch(apiUrl('/agent/api/chat'), {
                    method: 'POST', headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ model: this.selectedModel, messages: this.messages.slice(), temperature: this.temperature, backend: this.backend })
                });
                const d = await r.json();
                this.messages.push({ role: 'assistant', content: d.response || d.message || '无回复' });
            } catch (e) {
                this.messages.push({ role: 'assistant', content: '❌ ' + e.message });
            } finally { this.loading = false; }
        }
    },
    mounted() { this.checkStatus(); }
};