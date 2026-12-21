/**
 * 开源组件 · DeepSeek 聊天（SimpleVue 标准组件版）
 */
import { deepseekApi, unwrap } from '../_api/index.js';
import demoCss from './demo.js';

export const OpenSourceModule = {
    name: 'opensource-module',
    data() { return { messages: [], input: '', busy: false, status: '准备就绪' }; },
    methods: {
        async send() {
            const text = this.input.trim();
            if (!text || this.busy) return;
            this.messages.push({ role: 'user', text });
            this.input = ''; this.busy = true; this.status = '思考中…';
            try {
                const d = await unwrap(deepseekApi.chat({ message: text, messages: this.messages.slice() }));
                const reply = typeof d === 'string' ? d : (d && (d.reply || d.content || d.message || d.answer)) || JSON.stringify(d);
                this.messages.push({ role: 'assistant', text: reply });
                this.status = '就绪';
            } catch (e) {
                this.messages.push({ role: 'assistant', text: '请求失败：' + e.message });
                this.status = '错误';
            } finally { this.busy = false; }
        },
        clear() { this.messages = []; this.status = '已清空'; }
    },
    template: `
        <div class="os-chat">
            <div class="os-head"><h2>🤖 DeepSeek 开源模型</h2>
                <span class="os-status">{{ status }}</span>
                <button class="face-btn" @click="clear">清空</button></div>
            <div class="os-messages">
                <div class="os-msg" v-for="(m,i) in messages" :key="i" :class="m.role">
                    <b>{{ m.role === 'user' ? '我' : 'DeepSeek' }}</b>
                    <pre>{{ m.text }}</pre>
                </div>
                <div class="os-empty" v-if="!messages.length">输入问题，开始与 DeepSeek 对话。</div>
            </div>
            <div class="os-input">
                <textarea v-model="input" rows="3" placeholder="输入问题…（Ctrl+Enter 发送）"
                          @keydown.ctrl.enter.prevent="send"></textarea>
                <button class="face-btn primary" :disabled="busy" @click="send">{{ busy ? '发送中…' : '发送' }}</button>
            </div>
        </div>
    `,
    style: demoCss + `
        .os-chat { padding:16px; height:100%; box-sizing:border-box; display:flex; flex-direction:column; }
        .os-head { display:flex; align-items:center; gap:12px; margin-bottom:12px; }
        .os-head h2 { margin:0; font-size:18px; flex:1; }
        .os-status { font-size:12px; opacity:.65; }
        .os-messages { flex:1; overflow:auto; border:1px solid var(--ui-border,#333); border-radius:8px; padding:12px; }
        .os-msg { margin-bottom:12px; } .os-msg b { font-size:12px; opacity:.7; }
        .os-msg pre { margin:4px 0 0; white-space:pre-wrap; word-break:break-word; font-size:13px;
            padding:8px 10px; background:var(--ui-surface-2,#222); border-radius:6px; }
        .os-msg.user pre { background:rgba(60,120,220,.12); }
        .os-empty { text-align:center; opacity:.6; padding:40px; }
        .os-input { display:flex; gap:10px; margin-top:12px; align-items:flex-end; }
        .os-input textarea { flex:1; padding:10px; border:1px solid var(--ui-border,#444); border-radius:6px;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); font-family:inherit; }
    `
};
