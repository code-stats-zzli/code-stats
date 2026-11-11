/**
 * 聊天类：UiChat / UiChatMessage / UiChatInput
 * 覆盖：agent、opensource、project-assistant
 */

export const UiChatMessage = {
    name: 'ui-chat-message',
    props: {
        role: { type: String, default: 'assistant' },
        content: { type: String, default: '' },
        avatar: { type: String, default: '' },
        loading: { type: Boolean, default: false }
    },
    computed: {
        displayAvatar() {
            if (this.avatar) return this.avatar;
            return this.role === 'user' ? '🧑‍🚀' : '🧠';
        }
    },
    template: `
    <div class="sv-chat-msg" :class="'sv-chat-' + role">
        <div class="sv-chat-avatar">{{displayAvatar}}</div>
        <div class="sv-chat-bubble">
            <span v-if="loading" class="sv-chat-loading">思考中<span class="sv-chat-dots">...</span></span>
            <span v-else>{{content}}</span>
        </div>
    </div>`,
    style: `
    .sv-chat-msg{display:flex;gap:10px;margin:10px 0;max-width:88%}
    .sv-chat-user{align-self:flex-end;flex-direction:row-reverse}
    .sv-chat-assistant{align-self:flex-start}
    .sv-chat-avatar{width:36px;height:36px;border-radius:50%;background:linear-gradient(135deg,#fff,#f0f4ff);box-shadow:0 2px 8px rgba(0,102,255,.2);display:flex;align-items:center;justify-content:center;font-size:20px;flex-shrink:0}
    .sv-chat-user .sv-chat-avatar{background:linear-gradient(135deg,#ff9800,#ff5722);color:#fff}
    .sv-chat-assistant .sv-chat-avatar{background:linear-gradient(135deg,#0066ff,#7c3aed);color:#fff}
    .sv-chat-bubble{padding:10px 14px;border-radius:16px;font-size:14px;line-height:1.55;background:#fff;color:#1e293b;box-shadow:0 1px 3px rgba(0,0,0,.06);word-break:break-word;white-space:pre-wrap}
    .sv-chat-user .sv-chat-bubble{background:#0066ff;color:#fff;border-top-right-radius:4px}
    .sv-chat-assistant .sv-chat-bubble{background:#f1f5f9;color:#1e293b;border-top-left-radius:4px}
    .sv-chat-loading{color:#0066ff;font-style:italic}
    .sv-chat-dots{animation:sv-chat-dots 1.5s steps(4,end) infinite}
    @keyframes sv-chat-dots{0%,20%{opacity:0}40%{opacity:.5}60%{opacity:.8}80%,100%{opacity:1}}
    `
};

export const UiChatInput = {
    name: 'ui-chat-input',
    props: {
        modelValue: { type: String, default: '' },
        placeholder: { type: String, default: '输入你的问题...' },
        disabled: { type: Boolean, default: false },
        loading: { type: Boolean, default: false }
    },
    methods: {
        onInput(e) { this.$emit('change', e.target.value); },
        onKeydown(e) {
            if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault();
                this.send();
            }
        },
        send() {
            if (this.loading || this.disabled) return;
            if (!String(this.modelValue || '').trim()) return;
            this.$emit('send', this.modelValue);
        }
    },
    template: `
    <div class="sv-chat-input">
        <textarea class="sv-chat-textarea" :value="modelValue" :placeholder="placeholder" :disabled="disabled || loading" @input="onInput" @keydown="onKeydown" rows="2"></textarea>
        <button class="sv-chat-send" :disabled="disabled || loading" @click="send">{{loading ? '⏳' : '发送'}}</button>
    </div>`,
    style: `
    .sv-chat-input{display:flex;gap:10px;padding:12px 16px;border-top:1px solid rgba(0,102,255,.15);background:rgba(255,255,255,.6)}
    .sv-chat-textarea{flex:1;padding:8px 12px;border:1px solid rgba(0,102,255,.3);border-radius:12px;background:#fff;font-size:14px;font-family:inherit;resize:none;outline:none;transition:.15s;box-sizing:border-box}
    .sv-chat-textarea:focus{border-color:#0066ff;box-shadow:0 0 0 3px rgba(0,102,255,.1)}
    .sv-chat-textarea:disabled{background:#f8fafc;cursor:not-allowed}
    .sv-chat-send{padding:0 22px;background:#0066ff;color:#fff;border:none;border-radius:24px;cursor:pointer;font-size:14px;font-weight:500;transition:.15s;flex-shrink:0}
    .sv-chat-send:hover:not(:disabled){background:#0050cc}
    .sv-chat-send:disabled{opacity:.5;cursor:not-allowed}
    `
};

export const UiChat = {
    name: 'ui-chat',
    props: {
        messages: { type: Array, default: () => [] },
        loading: { type: Boolean, default: false },
        readonly: { type: Boolean, default: false },
        placeholder: { type: String, default: '输入你的问题...' },
        height: { type: String, default: '100%' }
    },
    data() { return { inputText: '' }; },
    watch: {
        messages: {
            handler() { this.$nextTick(() => this.scrollToBottom()); },
            deep: true
        }
    },
    mounted() { this.scrollToBottom(); },
    methods: {
        scrollToBottom() {
            const el = this.$el.querySelector('.sv-chat-messages');
            if (el) el.scrollTop = el.scrollHeight;
        },
        onInputChange(v) { this.inputText = v; },
        onSend() {
            const txt = this.inputText;
            if (!txt || !txt.trim()) return;
            this.inputText = '';
            this.$emit('send', txt);
        }
    },
    template: `
    <div class="sv-chat" :style="{height}">
        <div class="sv-chat-messages">
            <div v-for="(m, i) in messages" :key="i">
                <ui-chat-message :role="m.role || 'assistant'" :content="m.content || ''" :avatar="m.avatar || ''"></ui-chat-message>
            </div>
            <div v-if="loading"><ui-chat-message role="assistant" :loading="true"></ui-chat-message></div>
            <div v-if="!messages.length && !loading" class="sv-chat-empty">💬 开始你的对话吧</div>
        </div>
        <ui-chat-input v-if="!readonly" :model-value="inputText" :placeholder="placeholder" :loading="loading" @change="onInputChange" @send="onSend"></ui-chat-input>
    </div>`,
    style: `
    .sv-chat{display:flex;flex-direction:column;background:rgba(255,255,255,.4);border-radius:12px;overflow:hidden;min-height:300px}
    .sv-chat-messages{flex:1;overflow-y:auto;padding:16px 20px;display:flex;flex-direction:column}
    .sv-chat-empty{text-align:center;color:#94a3b8;padding:40px 20px;font-size:14px}
    `
};