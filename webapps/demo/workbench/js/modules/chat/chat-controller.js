/* ============================================================
 * OmniCode · controllers/chat-controller.js
 * 负责：消息流渲染、会话打开/新建/切换、发送编排。
 * 监听 SEND_REQUEST 发起对话；不直接绑定输入框（由 composer 负责）。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function ChatController() { this.messagesEl = U.$('ocMessages'); }

    ChatController.prototype.init = function () {
        var self = this;
        bus.on(E.BOOTSTRAP_OK, function () { self._restore(); });
        bus.on(E.SESSION_LIST_CHANGED, function () { self.renderSessionMeta(); });
        bus.on(E.SESSION_CHANGED, function () { self.renderSessionMeta(); });
        bus.on(E.MESSAGE_APPEND, function (p) { self.append(p.role, p.content, p.raw); });
        bus.on(E.SEND_REQUEST, function (p) { self.send(p.text); });
    };

    ChatController.prototype._restore = function () {
        var cfg = store.get('config') || {};
        var sessions = store.get('sessions') || [];
        var target = cfg.lastSessionId
            ? sessions.find(function (s) { return s.id === cfg.lastSessionId; })
            : sessions[0];
        if (target) this.openSession(target.id, true); else this.newSession(true);
    };

    ChatController.prototype.renderSessionMeta = function () {
        var s = store.get('currentSession');
        if (U.$('ocChatTitle')) U.$('ocChatTitle').textContent = s ? (s.title || '新会话') : '新会话';
        if (U.$('ocChatMeta')) U.$('ocChatMeta').textContent = s && s.updatedAt ? U.fmtTime(s.updatedAt) : '';
    };

    ChatController.prototype.openSession = function (id, silent) {
        var s = (store.get('sessions') || []).find(function (x) { return x.id === id; });
        if (!s) return;
        store.set('currentSession', s, true);
        var msgs = (s.messages || []).slice();
        store.set('messages', msgs, true);
        this._renderAll(msgs);
        this.renderSessionMeta();
        if (!silent) S.config.save();
    };

    ChatController.prototype.newSession = function (silent) {
        var s = { id: U.uid(), title: '新会话', createdAt: Date.now(), updatedAt: Date.now(), messages: [] };
        store.set('currentSession', s, true);
        store.set('messages', [], true);
        this._renderAll([]);
        this.renderSessionMeta();
        if (!silent) S.config.save();
    };

    ChatController.prototype.deleteSession = function (id) {
        var self = this;
        if (!window.confirm('确定删除该会话？')) return;
        S.session.remove(id).then(function () {
            if (store.get('currentSession') && store.get('currentSession').id === id) self.newSession(true);
            U.toast('会话已删除');
        });
    };

    ChatController.prototype.renameSession = function () {
        var s = store.get('currentSession');
        if (!s) return;
        var name = window.prompt('重命名会话', s.title || '');
        if (!name || !name.trim()) return;
        S.session.rename(s.id, name.trim());
        this.renderSessionMeta();
    };

    ChatController.prototype._renderAll = function (msgs) {
        this.messagesEl.innerHTML = '';
        var welcome = U.qs('[data-welcome]', this.messagesEl);
        if (welcome) welcome.remove();
        if (!msgs.length) {
            this.append('assistant',
                '新会话已就绪。输入需求，或从左侧项目目录选择文件加入上下文开始。', true);
            return;
        }
        var self = this;
        msgs.forEach(function (m) { self.append(m.role, m.content, true); });
    };

    ChatController.prototype.append = function (role, content, raw) {
        var wrap = document.createElement('div');
        wrap.className = 'oc-msg ' + (role === 'user' ? 'oc-msg-user' : 'oc-msg-assistant');
        var avatar = document.createElement('div');
        avatar.className = 'oc-avatar';
        avatar.textContent = role === 'user' ? '我' : '◈';
        var body = document.createElement('div');
        body.className = 'oc-msg-body';
        var author = document.createElement('div');
        author.className = 'oc-msg-author';
        author.textContent = role === 'user' ? '我' : 'OmniCode';
        var contentEl = document.createElement('div');
        contentEl.className = 'oc-msg-content oc-md';
        contentEl.innerHTML = raw ? U.renderMarkdown(content || '') : U.escapeHtml(content || '');
        body.appendChild(author); body.appendChild(contentEl);
        wrap.appendChild(avatar); wrap.appendChild(body);
        this.messagesEl.appendChild(wrap);
        this.messagesEl.scrollTop = this.messagesEl.scrollHeight;
        return wrap;
    };

    ChatController.prototype._loading = function () {
        var wrap = document.createElement('div');
        wrap.className = 'oc-msg oc-msg-assistant';
        wrap.innerHTML = '<div class="oc-avatar">◈</div><div class="oc-msg-body">' +
            '<div class="oc-msg-author">OmniCode</div>' +
            '<div class="oc-msg-content oc-typing">思考中</div></div>';
        this.messagesEl.appendChild(wrap);
        this.messagesEl.scrollTop = this.messagesEl.scrollHeight;
        return wrap;
    };

    ChatController.prototype.send = function (text) {
        var self = this;
        text = (text || '').trim();
        if (!text || store.get('sending')) return;

        store.set('sending', true, true);
        // 先展示用户消息
        var sent = S.chat.buildBody(text).sentQuestion;
        store.get('messages').push({ role: 'user', content: sent });
        this.append('user', sent, true);

        var loading = this._loading();
        U.setStatus('生成中…', true);

        S.chat.send(text).then(function (res) {
            loading.remove();
            store.set('sending', false, true);
            U.setStatus('就绪', true);
            var d = res.data;
            if (d.success === false) {
                self.append('assistant', '请求失败：' + (d.error || '未知错误'), false);
                return;
            }
            var reply = d.response || '';
            store.get('messages').push({ role: 'assistant', content: reply });
            self.append('assistant', reply, true);
            bus.emit(E.CHAT_DONE, { reply: reply, durationMs: d.durationMs });
            self._persist();
            S.usage.refresh();
        }).catch(function (e) {
            loading.remove();
            store.set('sending', false, true);
            U.setStatus('请求失败', false);
            self.append('assistant', '请求异常：' + (e.message || e), false);
        });
    };

    ChatController.prototype._persist = function () {
        var s = store.get('currentSession');
        if (!s) return;
        s.messages = store.get('messages').slice(-40);
        s.updatedAt = Date.now();
        var firstUser = s.messages.find(function (m) { return m.role === 'user'; });
        if (firstUser && (!s.title || s.title === '新会话')) {
            var t = firstUser.content.replace(/\n/g, ' ').trim();
            s.title = t.length > 20 ? t.substring(0, 20) + '…' : t;
        }
        S.session.save(s);
    };

    OC.controllers.chat = new ChatController();
})(window.OC);
