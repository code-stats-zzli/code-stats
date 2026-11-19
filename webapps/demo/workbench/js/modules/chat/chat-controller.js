/* ============================================================
 * OmniCode · controllers/chat-controller.js
 * 负责：消息流渲染（含流式打字机）、会话打开/新建/切换、发送编排。
 * 监听 SEND_REQUEST 发起对话；不直接绑定输入框（由 composer 负责）。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function ChatController() {
        this.messagesEl = U.$('ocMessages');
        this.activeStream = null;   // 当前进行中的流式句柄
        this.streamBody = null;     // 当前正在写入的助手消息正文节点
        this.streamRaw = '';        // 当前累积的原文
    }

    ChatController.prototype.init = function () {
        var self = this;
        bus.on(E.BOOTSTRAP_OK, function () { self._restore(); });
        bus.on(E.SESSION_LIST_CHANGED, function () { self.renderSessionMeta(); });
        bus.on(E.SESSION_CHANGED, function () { self.renderSessionMeta(); });
        bus.on(E.MESSAGE_APPEND, function (p) { self.append(p.role, p.content, p.raw); });
        bus.on(E.SEND_REQUEST, function (p) { self.send(p.text); });
        bus.on(E.STOP_REQUEST, function () { self.stop(); });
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
        this.stop(true);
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
        this.stop(true);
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

    /** 创建一条消息节点并返回 {wrap, body, contentEl} */
    ChatController.prototype._createMsg = function (role, content, raw) {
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
        return { wrap: wrap, body: body, contentEl: contentEl };
    };

    ChatController.prototype.append = function (role, content, raw) {
        var node = this._createMsg(role, content, raw);
        this._scrollBottom();
        return node.wrap;
    };

    ChatController.prototype._scrollBottom = function () {
        var el = this.messagesEl;
        // 仅在用户接近底部时自动滚动，避免打断向上阅读
        var nearBottom = (el.scrollHeight - el.scrollTop - el.clientHeight) < 140;
        if (nearBottom || this._forceScroll) el.scrollTop = el.scrollHeight;
    };

    /** 创建“正在生成”的助手气泡（带流式光标） */
    ChatController.prototype._streamingBubble = function () {
        var node = this._createMsg('assistant', '', false);
        node.contentEl.classList.add('oc-streaming');
        node.contentEl.innerHTML = '<span class="oc-stream-cursor"><i></i><i></i><i></i></span>';
        this._forceScroll = true;
        this._scrollBottom();
        return node;
    };

    /** 中止当前生成 */
    ChatController.prototype.stop = function (silent) {
        if (!this.activeStream) return;
        try { this.activeStream.abort(); } catch (e) {}
        this.activeStream = null;
        store.set('sending', false, true);
        this._setSendState(false);
        if (!silent) {
            U.setStatus('已停止', true);
            if (this.streamBody) {
                var tail = this.streamRaw ? '\n\n_[已停止生成]_' : '_[已停止生成]_';
                this.streamBody.innerHTML = U.renderMarkdown(this.streamRaw + tail);
                this._persistPartial(this.streamRaw + tail);
            }
        }
        this.streamBody = null;
        this._forceScroll = false;
    };

    ChatController.prototype._setSendState = function (sending) {
        var sendBtn = U.$('ocSend');
        var stopBtn = U.$('ocStop');
        if (sendBtn) { sendBtn.disabled = !!sending; sendBtn.hidden = !!sending; }
        if (stopBtn) { stopBtn.hidden = !sending; }
        var input = U.$('ocInput');
        if (input) input.classList.toggle('is-busy', !!sending);
    };

    ChatController.prototype._persistPartial = function (text) {
        store.get('messages').push({ role: 'assistant', content: text });
        this._persist();
        S.usage && S.usage.refresh && S.usage.refresh();
    };

    ChatController.prototype.send = function (text) {
        var self = this;
        text = (text || '').trim();
        if (!text || store.get('sending')) return;

        store.set('sending', true, true);
        this._forceScroll = true;
        // 先展示用户消息（右对齐）
        var sent = S.chat.buildBody(text).sentQuestion;
        store.get('messages').push({ role: 'user', content: sent });
        this.append('user', sent, true);

        // 流式助手气泡
        var node = this._streamingBubble();
        this.streamBody = node.contentEl;
        this.streamRaw = '';
        this._setSendState(true);
        U.setStatus('生成中…', true);

        var result = S.chat.sendStream(text, {
            onOpen: function () {},
            onDelta: function (delta, full) {
                self.streamRaw = full || (self.streamRaw + (delta || ''));
                if (!self.streamBody) return;
                self.streamBody.classList.remove('oc-streaming');
                self.streamBody.innerHTML = U.renderMarkdown(self.streamRaw) +
                    '<span class="oc-caret" aria-hidden="true"></span>';
                self._scrollBottom();
            },
            onDone: function (fullText, durationMs) {
                var finalText = (typeof fullText === 'string' && fullText.length) ? fullText : self.streamRaw;
                if (!self.streamBody) return;
                self.streamBody.classList.remove('oc-streaming');
                self.streamBody.innerHTML = finalText
                    ? U.renderMarkdown(finalText)
                    : '<span class="oc-msg-empty">（未返回内容）</span>';
                store.get('messages').push({ role: 'assistant', content: finalText });
                self._finish(durationMs);
            },
            onError: function (msg) {
                if (!self.streamBody) return;
                self.streamBody.classList.remove('oc-streaming');
                self.streamBody.innerHTML = '<span class="oc-msg-error">请求失败：' +
                    U.escapeHtml(msg || '未知错误') + '</span>';
                store.get('messages').push({ role: 'assistant', content: '请求失败：' + (msg || '未知错误') });
                self._finish(undefined, true);
            }
        });

        this.activeStream = result.stream;
        result.stream.promise.then(function () {
            // 兜底：若未触发 onDone（异常连接关闭），确保状态复位
            if (store.get('sending')) self._finish(undefined, true);
        });
    };

    ChatController.prototype._finish = function (durationMs, isError) {
        this.activeStream = null;
        this.streamBody = null;
        this._forceScroll = false;
        store.set('sending', false, true);
        this._setSendState(false);
        U.setStatus(isError ? '请求失败' : '就绪', !isError);
        this._persist();
        bus.emit(E.CHAT_DONE, { durationMs: durationMs });
        S.usage && S.usage.refresh && S.usage.refresh();
        this._scrollBottom();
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
