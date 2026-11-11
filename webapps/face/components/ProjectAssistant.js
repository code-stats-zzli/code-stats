/**
 * 项目助手：全局浮动按钮 + 聊天面板
 * 由 main.js 挂载到 document.body
 */
import { post } from '../utils/http.js';

export const ProjectAssistant = {
    template: `
        <div>
            <div class="cs-assistant-fab" @click="open = true">
                <span>🤖</span>
            </div>
            <div v-if="open" class="pa-panel">
                <div class="pa-header">
                    <span>📖 CodeStats 项目助手</span>
                    <button class="pa-close" @click="open = false">✖</button>
                </div>
                <div class="pa-quick">
                    <button @click="ask('什么是 CodeStats？')">📌 简介</button>
                    <button @click="ask('如何启动项目？')">🚀 启动</button>
                    <button @click="ask('框架核心组件有哪些？')">⚙️ 组件</button>
                </div>
                <div class="pa-messages" ref="msgs">
                    <div v-for="(m, i) in messages" :key="i"
                         class="pa-msg" :class="'pa-' + m.role">
                        <div class="pa-avatar">{{m.role === 'user' ? '🧑' : '📘'}}</div>
                        <div class="pa-bubble">{{m.content}}</div>
                    </div>
                    <div v-if="loading" class="pa-msg pa-assistant">
                        <div class="pa-avatar">📘</div>
                        <div class="pa-bubble">思考中...</div>
                    </div>
                </div>
                <div class="pa-input">
                    <textarea v-model="input" placeholder="询问关于 CodeStats 的问题..."
                              @keydown.enter.exact.prevent="send" rows="2"></textarea>
                    <button @click="send" :disabled="loading">发送</button>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            open: false,
            input: '',
            loading: false,
            messages: [
                { role: 'assistant', content: '你好！我是 CodeStats 项目助手，可以点击页面中的关键词向我提问。' }
            ]
        };
    },
    methods: {
        async ask(q) { this.input = q; this.send(); },
        async send() {
            if (!this.input.trim() || this.loading) return;
            const text = this.input.trim();
            this.input = '';
            this.messages.push({ role: 'user', content: text });
            this.loading = true;
            this.scrollBottom();
            try {
                const d = await post('/agent/api/chat', {
                    messages: this.messages.slice(),
                    backend: 'project'
                });
                const reply = d.response || d.message || '（无回复）';
                this.messages.push({ role: 'assistant', content: reply });
            } catch (e) {
                this.messages.push({ role: 'assistant', content: '❌ ' + e.message });
            } finally {
                this.loading = false;
                this.scrollBottom();
            }
        },
        scrollBottom() {
            this.$nextTick(() => {
                const el = this.$refs.msgs;
                if (el) el.scrollTop = el.scrollHeight;
            });
        }
    },
    style: `
    .pa-panel{position:fixed;right:24px;bottom:90px;width:380px;height:520px;
        background:var(--cs-bg-card);backdrop-filter:blur(20px);
        border-radius:20px;border:1px solid rgba(0,102,255,.3);
        display:flex;flex-direction:column;overflow:hidden;z-index:1001;
        box-shadow:0 12px 28px rgba(0,0,0,.2)}
    .pa-header{display:flex;justify-content:space-between;align-items:center;
        padding:12px 16px;background:rgba(0,102,255,.1);border-bottom:1px solid rgba(0,102,255,.2);
        color:var(--cs-accent);font-weight:600;font-size:14px}
    .pa-close{background:none;border:none;font-size:16px;cursor:pointer;color:var(--cs-text-muted)}
    .pa-close:hover{color:#ef4444}
    .pa-quick{display:flex;gap:6px;padding:8px 12px;flex-wrap:wrap;background:rgba(255,255,255,.3);border-bottom:1px solid rgba(0,102,255,.1)}
    .pa-quick button{background:rgba(0,102,255,.08);border:1px solid rgba(0,102,255,.2);
        padding:3px 10px;border-radius:16px;font-size:11px;color:var(--cs-accent);cursor:pointer}
    .pa-quick button:hover{background:var(--cs-accent);color:#fff}
    .pa-messages{flex:1;overflow-y:auto;padding:12px;display:flex;flex-direction:column;gap:8px}
    .pa-msg{display:flex;gap:8px;max-width:88%}
    .pa-user{align-self:flex-end;flex-direction:row-reverse}
    .pa-avatar{width:28px;height:28px;border-radius:50%;background:#0066ff;color:#fff;
        display:flex;align-items:center;justify-content:center;font-size:14px;flex-shrink:0}
    .pa-user .pa-avatar{background:#ff9800}
    .pa-bubble{padding:8px 12px;border-radius:14px;background:#f1f5f9;font-size:13px;line-height:1.5;white-space:pre-wrap}
    .pa-user .pa-bubble{background:#0066ff;color:#fff}
    .pa-input{display:flex;gap:8px;padding:10px 12px;border-top:1px solid rgba(0,102,255,.15);background:rgba(255,255,255,.5)}
    .pa-input textarea{flex:1;padding:6px 10px;border:1px solid rgba(0,102,255,.3);border-radius:12px;
        font-family:inherit;font-size:13px;resize:none;outline:none}
    .pa-input button{background:#0066ff;color:#fff;border:none;border-radius:20px;
        padding:0 18px;cursor:pointer;font-size:13px}
    .pa-input button:disabled{opacity:.5;cursor:not-allowed}
    `
};