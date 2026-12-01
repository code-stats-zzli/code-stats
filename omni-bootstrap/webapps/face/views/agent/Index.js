/**
 * AI Agent 聊天模块（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + vue/shared/http (get/post)
 */
import { ModulePage } from '../_shared/index.js';
import { agentApi } from '../_api/index.js';

export const AgentModule = {
    name: 'face-agent-module',
    components: { 'module-page': ModulePage },
    data() {
        return {
            loading: false,
            error: '',
            messages: [],
            input: '',
            backend: 'ollama',
            backends: [
                { value: 'ollama', label: 'Ollama 本地' },
                { value: 'deepseek', label: 'DeepSeek' },
                { value: 'custom', label: '自定义 API' },
                { value: 'project', label: '项目助手' }
            ],
            ollamaStatus: null,
            sending: false
        };
    },
    computed: {
        actions() {
            return [{ key: 'clear', label: '清空', icon: '🗑️' }];
        }
    },
    mounted() { this.checkStatus(); },
    methods: {
        onAction(key) { if (key === 'clear') this.clear(); },
        async checkStatus() {
            try {
                this.ollamaStatus = await agentApi.ollamaStatus();
            } catch (e) { this.ollamaStatus = { running: false }; }
        },
        async send() {
            const text = this.input.trim();
            if (!text || this.sending) return;
            this.messages.push({ role: 'user', content: text });
            this.input = '';
            this.sending = true; this.error = '';
            const reply = { role: 'assistant', content: '', pending: true };
            this.messages.push(reply);
            try {
                const data = await agentApi.chat({ message: text, backend: this.backend });
                reply.content = typeof data === 'string' ? data
                    : (data.content || data.answer || data.reply || JSON.stringify(data));
                reply.pending = false;
            } catch (e) {
                reply.content = '（调用失败：' + (e.message || String(e)) + '）';
                reply.pending = false;
                this.error = '';
            } finally { this.sending = false; }
        },
        onKeydown(e) {
            if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); this.send(); }
        },
        clear() {
            this.messages = [];
            if (this.backend === 'project') agentApi.close().catch(() => {});
        }
    },
    template: `
        <module-page title="AI Agent" sub="多后端聊天 / 项目助手 / 本地模型"
                     icon="🤖" :actions="actions" :loading="loading" :error="error"
                     @action="onAction" @retry="checkStatus">

            <div class="ag-toolbar">
                <select v-model="backend" class="ag-backend">
                    <option v-for="b in backends" :key="b.value" :value="b.value">{{ b.label }}</option>
                </select>
                <span class="ag-status" :class="{online: ollamaStatus && ollamaStatus.running}">
                    {{ ollamaStatus && ollamaStatus.running ? '● 服务正常' : '○ 服务未就绪' }}
                </span>
            </div>

            <div class="ag-chat">
                <div class="ag-messages">
                    <div class="ag-empty" v-if="!messages.length">
                        <div style="font-size:44px;margin-bottom:10px;">🤖</div>
                        <div>输入消息开始对话</div>
                        <div class="ag-hint">Enter 发送 · Shift+Enter 换行</div>
                    </div>
                    <div v-for="(m,i) in messages" :key="i"
                         class="ag-msg" :class="m.role === 'user' ? 'ag-user' : 'ag-bot'">
                        <div class="ag-avatar">{{ m.role === 'user' ? '👤' : '🤖' }}</div>
                        <div class="ag-bubble">
                            <span v-if="m.pending" class="ag-typing">思考中<span class="ag-dot">...</span></span>
                            <span v-else>{{ m.content }}</span>
                        </div>
                    </div>
                </div>
                <div class="ag-composer">
                    <textarea v-model="input" @keydown="onKeydown" rows="2"
                              placeholder="输入消息...（Enter 发送）"></textarea>
                    <button class="face-btn primary" @click="send" :disabled="sending || !input.trim">
                        {{ sending ? '发送中...' : '发送' }}
                    </button>
                </div>
            </div>
        </module-page>
    `,
    style: ''
};
