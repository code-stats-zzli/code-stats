/**
 * 智能工作台 OmniCode（SimpleVue 标准组件版）
 *
 * 按 demo/workbench 真实功能，用 SimpleVue 组件 + 真实后端 API 实现：
 *   - 对话 Chat（/workbench/api/chat）+ 模型选择（bootstrap.models）
 *   - 命令执行 Exec（/workbench/api/exec，参数 cmd）
 *   - 会话列表 / 项目列表 / 用量统计 / 能力矩阵
 * 不使用 iframe 承载外壳。
 */
import { workbenchApi, unwrap } from '../_api/index.js';

export const WorkbenchModule = {
    name: 'workbench-module',
    data() {
        return {
            tab: 'chat',
            tabs: [
                { id: 'chat', label: '💬 对话' },
                { id: 'exec', label: '⌨️ 命令' },
                { id: 'sessions', label: '🗂️ 会话' },
                { id: 'projects', label: '📁 项目' },
                { id: 'usage', label: '📊 用量' }
            ],
            // chat
            models: [],
            model: '',
            input: '',
            messages: [],
            chatting: false,
            // exec
            cmd: '',
            cmdOutput: '',
            cmdExit: null,
            cmdRunning: false,
            // data
            sessions: [],
            projects: [],
            usage: null,
            capabilities: {},
            // common
            loading: false,
            error: '',
            toast: ''
        };
    },
    mounted() {
        this.bootstrap();
        this.loadSessions();
        this.loadProjects();
        this.loadUsage();
    },
    methods: {
        async bootstrap() {
            try {
                const d = await unwrap(workbenchApi.config());
                this.models = d.models || [];
                this.capabilities = d.capabilities || {};
                this.usage = d.usage || this.usage;
                if (!this.model) {
                    const def = this.models.find(m => m.isDefault) || this.models[0];
                    this.model = def ? (def.value || def.id || def.name) : '';
                }
                if (d.sessions) this.sessions = d.sessions;
            } catch (e) { this.error = e.message || String(e); }
        },
        async loadSessions() {
            try {
                const d = await unwrap(workbenchApi.sessions());
                this.sessions = Array.isArray(d) ? d : (d && d.sessions) || [];
            } catch (e) { /* ignore */ }
        },
        async loadProjects() {
            try {
                const d = await unwrap(workbenchApi.projects());
                this.projects = Array.isArray(d) ? d : (d && d.projects) || [];
            } catch (e) { /* ignore */ }
        },
        async loadUsage() {
            try { this.usage = await unwrap(workbenchApi.usage()); } catch (e) { /* ignore */ }
        },
        switchTab(id) { this.tab = id; this.error = ''; },
        async send() {
            if (!this.input.trim() || this.chatting) return;
            const text = this.input.trim();
            this.input = '';
            this.messages.push({ role: 'user', content: text });
            this.chatting = true; this.error = '';
            this.messages.push({ role: 'assistant', content: '思考中…', pending: true });
            try {
                const body = { message: text };
                if (this.model) body.model = this.model;
                const d = await unwrap(workbenchApi.chat(body));
                const reply = d && (d.response || d.reply || d.content || d.message)
                    || (typeof d === 'string' ? d : JSON.stringify(d));
                this.messages[this.messages.length - 1] = { role: 'assistant', content: String(reply) };
            } catch (e) {
                this.messages[this.messages.length - 1] = { role: 'assistant', content: '调用失败：' + (e.message || String(e)) };
            } finally { this.chatting = false; }
            this.$nextTick(() => {
                const box = this.$el && this.$el.querySelector('.wb-chat-log');
                if (box) box.scrollTop = box.scrollHeight;
            });
        },
        clearChat() { this.messages = []; },
        async runCmd() {
            if (!this.cmd.trim() || this.cmdRunning) return;
            this.cmdRunning = true; this.error = ''; this.cmdOutput = '';
            try {
                const d = await unwrap(workbenchApi.exec({ cmd: this.cmd }));
                this.cmdExit = d && d.exitCode;
                this.cmdOutput = d && (d.output != null ? d.output : (d.stdout || '')) || '';
                if (d && d.error) this.cmdOutput += '\n[错误] ' + d.error;
            } catch (e) {
                this.cmdExit = -1;
                this.cmdOutput = '执行失败：' + (e.message || String(e));
            } finally { this.cmdRunning = false; }
        },
        async openSession(s) {
            this.tab = 'chat';
            this.toast = '已切换到会话 ' + (s.id || s.name || '').toString().slice(0, 12);
            const self = this; setTimeout(() => { self.toast = ''; }, 2200);
        },
        async openProject(p) {
            this.tab = 'exec';
            this.cmd = 'cd ' + JSON.stringify(p.path || p.name || '') + ' && dir';
            this.toast = '已载入项目命令';
            const self = this; setTimeout(() => { self.toast = ''; }, 2200);
        },
        fmtTime(t) {
            if (!t) return '';
            try { return new Date(t).toLocaleString(); } catch (e) { return String(t); }
        },
        capList() { return Object.keys(this.capabilities).filter(k => this.capabilities[k]); }
    },
    template: `
        <div class="wb-app">
            <div class="wb-sidebar">
                <div class="wb-logo">🛠️ OmniCode</div>
                <button v-for="t in tabs" :key="t.id" class="wb-nav"
                        :class="{ active: tab===t.id }" @click="switchTab(t.id)">{{ t.label }}</button>
                <div class="wb-model-box">
                    <div class="wb-model-label">模型</div>
                    <select v-model="model" class="wb-model-select">
                        <option v-for="m in models" :key="m.value || m.id" :value="m.value || m.id">{{ m.label || m.value }}</option>
                    </select>
                </div>
                <div class="wb-cap-box">
                    <span v-for="c in capList()" :key="c" class="wb-cap">{{ c }}</span>
                </div>
            </div>
            <div class="wb-main">
                <div v-if="error" class="wb-error">{{ error }}</div>
                <div v-if="toast" class="wb-toast">{{ toast }}</div>

                <div v-if="tab==='chat'" class="wb-chat">
                    <div class="wb-chat-head">
                        <h2>💬 智能对话</h2>
                        <button class="face-btn small" @click="clearChat">清空</button>
                    </div>
                    <div class="wb-chat-log">
                        <div v-if="!messages.length" class="wb-empty">输入问题开始对话。支持代码、架构、数据库等上下文问答。</div>
                        <div v-for="(m,i) in messages" :key="i" class="wb-msg" :class="'wb-msg-'+m.role">
                            <div class="wb-msg-role">{{ m.role==='user' ? '我' : '助手' }}</div>
                            <div class="wb-msg-body">{{ m.content }}</div>
                        </div>
                    </div>
                    <div class="wb-chat-input">
                        <textarea v-model="input" rows="3" placeholder="输入问题，Ctrl+Enter 发送"
                                  @keydown.ctrl.enter="send"></textarea>
                        <button class="face-btn primary" @click="send" :disabled="chatting || !input.trim()">{{ chatting ? '发送中…' : '发送' }}</button>
                    </div>
                </div>

                <div v-else-if="tab==='exec'" class="wb-exec">
                    <h2>⌨️ 命令执行</h2>
                    <div class="wb-exec-bar">
                        <input type="text" v-model="cmd" placeholder="输入命令，如 dir / echo hello" @keydown.enter="runCmd">
                        <button class="face-btn primary" @click="runCmd" :disabled="cmdRunning">{{ cmdRunning ? '执行中…' : '执行' }}</button>
                    </div>
                    <div class="wb-exec-out" v-if="cmdOutput">
                        <div class="wb-exec-meta">退出码：{{ cmdExit }}</div>
                        <pre>{{ cmdOutput }}</pre>
                    </div>
                    <div class="wb-empty" v-else>暂无输出</div>
                </div>

                <div v-else-if="tab==='sessions'" class="wb-list">
                    <h2>🗂️ 会话列表</h2>
                    <div v-if="sessions.length" class="wb-cards">
                        <div class="wb-card" v-for="s in sessions" :key="s.id || s.name" @click="openSession(s)">
                            <div class="wb-card-title">{{ s.title || s.name || s.id }}</div>
                            <div class="wb-card-meta">{{ fmtTime(s.updatedAt || s.createdAt) }}</div>
                        </div>
                    </div>
                    <div class="wb-empty" v-else>暂无会话，去「对话」创建新会话</div>
                </div>

                <div v-else-if="tab==='projects'" class="wb-list">
                    <h2>📁 项目列表</h2>
                    <div v-if="projects.length" class="wb-cards">
                        <div class="wb-card" v-for="p in projects" :key="p.id" @click="openProject(p)">
                            <div class="wb-card-title">{{ p.name || p.shortName }}</div>
                            <div class="wb-card-meta">{{ p.path }}</div>
                        </div>
                    </div>
                    <div class="wb-empty" v-else>暂无项目</div>
                </div>

                <div v-else class="wb-usage">
                    <h2>📊 用量统计</h2>
                    <div v-if="usage" class="wb-stats">
                        <div class="wb-stat"><div class="wb-stat-v">{{ usage.totalRequests || 0 }}</div><div class="wb-stat-l">总请求</div></div>
                        <div class="wb-stat"><div class="wb-stat-v">{{ usage.totalPromptChars || 0 }}</div><div class="wb-stat-l">提示字符</div></div>
                        <div class="wb-stat"><div class="wb-stat-v">{{ usage.totalReplyChars || 0 }}</div><div class="wb-stat-l">回复字符</div></div>
                        <div class="wb-stat"><div class="wb-stat-v">{{ usage.totalDurationMs || 0 }}ms</div><div class="wb-stat-l">总耗时</div></div>
                    </div>
                    <div class="wb-empty" v-else>暂无用量数据</div>
                </div>
            </div>
        </div>
    `,
    style: `
        .wb-app { display:flex; height:100%; gap:14px; box-sizing:border-box; }
        .wb-sidebar { width:190px; flex-shrink:0; display:flex; flex-direction:column; gap:4px;
            border-right:1px solid var(--ui-border,#333); padding-right:12px; }
        .wb-logo { font-size:16px; font-weight:600; padding:8px 6px 14px; color:var(--ui-ink,#ddd); }
        .wb-nav { text-align:left; padding:9px 12px; border:none; border-radius:6px; cursor:pointer;
            background:transparent; color:var(--ui-ink-2,#aaa); font-size:13px; }
        .wb-nav:hover { background:var(--ui-surface-3,#2a2a2a); }
        .wb-nav.active { background:var(--ui-accent,#0066ff); color:#fff; }
        .wb-model-box { margin-top:auto; padding-top:14px; border-top:1px solid var(--ui-border,#333); }
        .wb-model-label { font-size:11px; color:var(--ui-ink-2,#888); margin-bottom:4px; }
        .wb-model-select { width:100%; padding:6px 8px; border:1px solid var(--ui-border,#444); border-radius:6px;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); font-size:12px; }
        .wb-cap-box { display:flex; flex-wrap:wrap; gap:4px; margin-top:10px; }
        .wb-cap { font-size:10px; padding:2px 6px; border-radius:10px; background:var(--ui-surface-3,#2a2a2a); color:var(--ui-ink-2,#aaa); }
        .wb-main { flex:1; min-width:0; display:flex; flex-direction:column; overflow:hidden; }
        .wb-main h2 { margin:0 0 12px; font-size:17px; color:var(--ui-ink,#ddd); }
        .wb-error { padding:8px 12px; background:rgba(192,57,43,.12); color:#e57373; border-radius:6px; font-size:12px; margin-bottom:8px; }
        .wb-toast { padding:8px 12px; background:rgba(0,102,255,.12); color:#6ab; border-radius:6px; font-size:12px; margin-bottom:8px; }
        .wb-chat { display:flex; flex-direction:column; flex:1; min-height:0; }
        .wb-chat-head { display:flex; align-items:center; justify-content:space-between; }
        .wb-chat-log { flex:1; min-height:0; overflow:auto; border:1px solid var(--ui-border,#333); border-radius:8px;
            padding:12px; background:var(--ui-surface-1,#1a1a1a); margin-bottom:10px; }
        .wb-empty { padding:24px; text-align:center; color:var(--ui-ink-2,#888); font-size:13px; }
        .wb-msg { margin-bottom:12px; }
        .wb-msg-role { font-size:11px; color:var(--ui-ink-2,#888); margin-bottom:3px; }
        .wb-msg-body { padding:8px 12px; border-radius:8px; font-size:13px; line-height:1.6; white-space:pre-wrap;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); }
        .wb-msg-user .wb-msg-body { background:rgba(0,102,255,.15); }
        .wb-chat-input { display:flex; gap:10px; align-items:flex-end; }
        .wb-chat-input textarea { flex:1; padding:8px 10px; border:1px solid var(--ui-border,#444); border-radius:8px;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); font-size:13px; resize:vertical; }
        .wb-exec-bar { display:flex; gap:8px; margin-bottom:12px; }
        .wb-exec-bar input { flex:1; padding:8px 10px; border:1px solid var(--ui-border,#444); border-radius:6px;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); font-size:13px; }
        .wb-exec-out { border:1px solid var(--ui-border,#333); border-radius:8px; overflow:auto; background:var(--ui-surface-1,#1a1a1a); }
        .wb-exec-meta { padding:6px 12px; font-size:11px; color:var(--ui-ink-2,#888); border-bottom:1px solid var(--ui-border,#333); }
        .wb-exec-out pre { padding:12px; margin:0; font-size:12px; color:var(--ui-ink,#ddd); white-space:pre-wrap; }
        .wb-cards { display:grid; grid-template-columns:repeat(auto-fill,minmax(220px,1fr)); gap:10px; }
        .wb-card { padding:12px; border:1px solid var(--ui-border,#333); border-radius:8px; cursor:pointer; background:var(--ui-surface-2,#222); }
        .wb-card:hover { border-color:var(--ui-accent,#0066ff); }
        .wb-card-title { font-size:13px; color:var(--ui-ink,#ddd); margin-bottom:4px; }
        .wb-card-meta { font-size:11px; color:var(--ui-ink-2,#888); word-break:break-all; }
        .wb-stats { display:grid; grid-template-columns:repeat(auto-fill,minmax(140px,1fr)); gap:12px; }
        .wb-stat { padding:16px; border:1px solid var(--ui-border,#333); border-radius:8px; text-align:center; background:var(--ui-surface-2,#222); }
        .wb-stat-v { font-size:22px; font-weight:600; color:var(--ui-accent,#0066ff); }
        .wb-stat-l { font-size:12px; color:var(--ui-ink-2,#888); margin-top:6px; }
    `
};
