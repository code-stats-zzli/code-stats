/* ============================================================
 * OmniCode · controllers/chat-controller.js
 * 负责：消息流渲染（流式 / Agent 卡片）、会话切换、发送编排、
 *       消息级操作（复制、重新提问、折叠长提问、代码块直接运行）。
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
        this._welcomeHtml = this.messagesEl ? this.messagesEl.innerHTML : '';
    }

    ChatController.prototype.init = function () {
        var self = this;
        bus.on(E.BOOTSTRAP_OK, function () { self._restore(); });
        bus.on(E.SESSION_LIST_CHANGED, function () { self.renderSessionMeta(); });
        bus.on(E.SESSION_CHANGED, function () { self.renderSessionMeta(); });
        bus.on(E.SEND_REQUEST, function (p) { self.send(p.text); });
        bus.on(E.STOP_REQUEST, function () { self.stop(); });
        bus.on('agent:run-code', function (p) { self.runCodeBlock(p.cmd, p.lang); });

        this._bindWelcome();
    };

    ChatController.prototype._bindWelcome = function () {
        var self = this;
        U.qsa('[data-welcome-go]', this.messagesEl).forEach(function (card) {
            card.addEventListener('click', function () {
                bus.emit(E.MODE_CHANGED, { mode: card.getAttribute('data-welcome-go'), fromBus: true });
            });
        });
        // 预制提示词：点击填入输入框并立即发送
        U.qsa('[data-prompt]', this.messagesEl).forEach(function (chip) {
            chip.addEventListener('click', function () {
                var text = chip.getAttribute('data-prompt') || '';
                if (!text || store.get('sending')) return;
                if (OC.controllers.composer && OC.controllers.composer.fillInput) {
                    OC.controllers.composer.fillInput(text);
                }
                bus.emit(E.SEND_REQUEST, { text: text });
            });
        });
    };

    // ==================== 会话 ====================

    ChatController.prototype._restore = function () {
        var cfg = store.get('config') || {};
        var sessions = store.get('sessions') || [];
        var target = cfg.lastSessionId
            ? sessions.filter(function (s) { return s.id === cfg.lastSessionId; })[0]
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
        var s = (store.get('sessions') || []).filter(function (x) { return x.id === id; })[0];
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

    // ==================== 渲染 ====================

    ChatController.prototype._renderAll = function (msgs) {
        this.messagesEl.innerHTML = '';
        if (!msgs.length) {
            this.messagesEl.innerHTML = this._welcomeHtml;
            this._bindWelcome();
            return;
        }
        var self = this;
        msgs.forEach(function (m) {
            if (m.meta && m.meta.agent) {
                self.appendAgent(m.content, m.meta.agent);
            } else {
                self.append(m.role, m.content, true);
            }
        });
    };

    /** 创建一条消息节点并返回 {wrap, body, contentEl, actions} */
    ChatController.prototype._createMsg = function (role, content, opts) {
        opts = opts || {};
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
        contentEl.innerHTML = opts.html != null ? opts.html
            : (opts.raw ? U.renderMarkdown(content || '') : U.escapeHtml(content || ''));

        var actions = document.createElement('div');
        actions.className = 'oc-msg-actions';

        body.appendChild(author);
        body.appendChild(contentEl);
        body.appendChild(actions);
        wrap.appendChild(avatar);
        wrap.appendChild(body);
        this.messagesEl.appendChild(wrap);

        var node = { wrap: wrap, body: body, contentEl: contentEl, actions: actions, role: role };
        if (!opts.noActions) this._renderActions(node, content || '', opts);
        return node;
    };

    /** 消息操作条：复制 / 重新提问 / 重新生成 / 折叠 */
    ChatController.prototype._renderActions = function (node, content, opts) {
        var self = this;
        var role = node.role;
        var isLong = String(content || '').length > 260 || String(content || '').split('\n').length > 5;

        function addBtn(label, ico, title, handler, extraClass) {
            var b = document.createElement('button');
            b.className = 'oc-msg-act' + (extraClass ? ' ' + extraClass : '');
            b.title = title || label;
            b.innerHTML = '<span class="oc-msg-act-ico">' + ico + '</span><span>' + label + '</span>';
            b.addEventListener('click', handler);
            node.actions.appendChild(b);
            return b;
        }

        addBtn('复制', '⧉', '复制这条消息', function () {
            self.copy(content);
        });

        if (role === 'user') {
            addBtn('重新提问', '↻', '以此为提问重新发送', function () {
                self.retry(self._indexOf(node.wrap));
            });
            if (isLong) {
                var expanded = false;
                var toggle = addBtn('展开', '⌄', '展开 / 收起这条提问', function () {
                    expanded = !expanded;
                    node.contentEl.classList.toggle('is-clamped', !expanded);
                    toggle.querySelector('span:last-child').textContent = expanded ? '收起' : '展开';
                });
                node.contentEl.classList.add('is-clamped');
            }
        } else {
            addBtn('重新生成', '↻', '重新回答这条提问', function () {
                self.retry(self._indexOf(node.wrap));
            });
        }
    };

    /** 消息在消息流中的序号（与 store.messages 对齐） */
    ChatController.prototype._indexOf = function (wrap) {
        return Array.prototype.indexOf.call(this.messagesEl.children, wrap);
    };

    ChatController.prototype.append = function (role, content, raw, meta) {
        var node = this._createMsg(role, content, { raw: !!raw });
        if (role !== 'user') this._decorateCode(node.contentEl, content);
        this._scrollBottom();
        return node.wrap;
    };

    /** Agent 消息：计划卡片 + 结论摘要（用于会话恢复） */
    ChatController.prototype.appendAgent = function (summary, meta) {
        var node = this._createMsg('assistant', summary || '', { raw: true });
        node.contentEl.classList.add('has-agent');
        node.contentEl.innerHTML = '';
        OC.controllers.agent.renderPlanReadonly(node.contentEl, meta);
        if (summary) {
            var sum = document.createElement('div');
            sum.className = 'oc-agent-summary oc-md';
            sum.innerHTML = U.renderMarkdown(summary);
            node.contentEl.appendChild(sum);
        }
        this._scrollBottom();
        return node.wrap;
    };

    /** 为可执行代码块添加「运行」按钮 */
    ChatController.prototype._decorateCode = function (contentEl, raw) {
        var self = this;
        U.qsa('pre[data-lang]', contentEl).forEach(function (pre) {
            var lang = (pre.getAttribute('data-lang') || '').toLowerCase();
            if (!/^(bash|sh|shell|zsh|cmd|bat|powershell|ps1|sql|mysql|postgresql|pgsql|maven|mvn)$/.test(lang)) return;
            var code = pre.querySelector('code');
            if (!code) return;
            pre.classList.add('oc-pre-runnable');
            var btn = document.createElement('button');
            btn.className = 'oc-code-run';
            btn.title = '交给 Agent 执行这段代码';
            btn.innerHTML = '▶ 运行';
            btn.addEventListener('click', function (e) {
                e.stopPropagation();
                self.runCodeBlock(code.textContent.replace(/\n$/, ''), lang);
            });
            pre.appendChild(btn);
        });
    };

    ChatController.prototype._scrollBottom = function () {
        var el = this.messagesEl;
        var nearBottom = (el.scrollHeight - el.scrollTop - el.clientHeight) < 140;
        if (nearBottom || this._forceScroll) el.scrollTop = el.scrollHeight;
    };

    /** 创建“正在生成”的助手气泡（带流式光标） */
    ChatController.prototype._streamingBubble = function () {
        var node = this._createMsg('assistant', '', { noActions: true });
        node.contentEl.classList.add('oc-streaming');
        node.contentEl.innerHTML = '<span class="oc-stream-cursor"><i></i><i></i><i></i></span>';
        this._forceScroll = true;
        this._scrollBottom();
        return node;
    };

    // ==================== 发送 ====================

    ChatController.prototype.send = function (text) {
        var self = this;
        text = (text || '').trim();
        if (!text || store.get('sending')) return;

        store.set('sending', true, true);
        this._forceScroll = true;
        var sent = S.chat.buildBody(text).sentQuestion;
        store.get('messages').push({ role: 'user', content: sent });
        this.append('user', sent, true);

        var node = this._streamingBubble();
        this.streamBody = node.contentEl;
        this.streamRaw = '';
        this._setSendState(true);
        U.setStatus('读取项目能力…', true);

        if (store.get('agentOn') !== false) {
            this._runLoop(text, node);
        } else {
            this._startStream(text);
        }
    };

    /** 多轮 Agent：模型看得到真实能力，循环规划与执行 */
    ChatController.prototype._runLoop = function (text, node) {
        var self = this;
        var card = OC.controllers.agent.renderLoop(node.contentEl);
        node.contentEl.classList.add('has-agent');
        this._forceScroll = true;
        this._scrollBottom();

        var gotRound = false;
        var finished = false;
        var stream = S.agent.loop(text, {
            onEvent: function (evt) {
                if (evt.type === 'round') gotRound = true;
                OC.controllers.agent.applyLoopEvent(card, evt, {
                    decorate: function (el, raw) { self._decorateCode(el, raw); },
                    onFinish: function (answer, steps, meta) {
                        if (finished) return;
                        finished = true;
                        store.get('messages').push({
                            role: 'assistant',
                            content: answer || '',
                            meta: { agent: {
                                plan: { title: '多轮自主执行 · ' + (meta.rounds || 0) + ' 轮', steps: steps },
                                steps: steps,
                                rounds: meta.rounds || 0
                            } }
                        });
                        self._finish(meta.durationMs, false);
                    }
                });
                if (evt.type === 'status') U.setStatus(evt.text || 'Agent 运行中…', true);
                if (evt.type === 'round') U.setStatus('第 ' + evt.index + ' 轮执行中…', true);
            },
            onError: function (msg) {
                if (gotRound || finished) return;   // 执行中的提示不算致命错误
                if (finished) return;
                finished = true;
                U.toast('Agent 循环不可用，已切换普通对话：' + (msg || ''));
                self._startStream(text);
            }
        });
        this.activeStream = stream.stream;
        OC.controllers.agent._active = { stream: stream.stream, card: card };
        stream.stream.promise.then(function () {
            if (!finished && store.get('sending')) self._finish(undefined, true);
        });
    };

    /** 普通流式对话 */
    ChatController.prototype._startStream = function (text) {
        var self = this;
        var node = { contentEl: this.streamBody };
        if (!node.contentEl) { this._deactivate(); return; }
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
                self._decorateCode(self.streamBody, finalText);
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
            if (store.get('sending')) self._finish(undefined, true);
        });
    };

    // ==================== Agent ====================

    ChatController.prototype._runAgent = function (plan, question, node) {
        var self = this;
        var autoRun = store.get('permission') === 'auto';
        var planMeta = { plan: { title: plan.title, summary: plan.summary, steps: plan.steps }, steps: [] };

        node.contentEl.classList.remove('oc-streaming');
        node.contentEl.classList.add('has-agent');
        node.contentEl.innerHTML = '';
        U.setStatus(autoRun ? 'Agent 执行中…' : '计划待确认', true);

        OC.controllers.agent.renderPlan(node.contentEl, plan, {
            autoRun: autoRun,
            onFinish: function (text, finalSteps) {
                planMeta.steps = finalSteps || [];
                store.get('messages').push({
                    role: 'assistant',
                    content: text || '',
                    meta: { agent: planMeta }
                });
                self._deactivate();
                self._persist();
                S.usage && S.usage.refresh && S.usage.refresh();
                self._scrollBottom();
            },
            onError: function (msg) {
                var txt = '执行失败：' + (msg || '未知错误');
                store.get('messages').push({
                    role: 'assistant', content: txt, meta: { agent: planMeta }
                });
                self._deactivate();
                U.setStatus('执行失败', false);
                self._persist();
            }
        });

        if (!autoRun) {
            // 等待用户点「执行计划」，先释放输入态
            this._deactivate();
        }
    };

    /** 运行一段代码块（对话内「运行」按钮） */
    ChatController.prototype.runCodeBlock = function (cmd, lang) {
        if (store.get('sending')) { U.toast('正在执行，请稍候'); return; }
        if (!cmd || !cmd.trim()) return;
        if (store.get('permission') === 'readonly') {
            U.toast('当前为只读权限，请切换权限后再运行');
            return;
        }
        if (/^(sql|mysql|postgresql|pgsql|sqlite|oracle)$/.test(lang) && !S.agent.buildContext().dsId) {
            var dbs = (store.get('connectors') || {}).database || [];
            if (!dbs.length) {
                U.toast('还没有数据库连接，请先到「连接」页添加');
                return;
            }
            store.set('agentTarget', 'db:' + dbs[0].id, false);
            U.toast('已自动使用第一个数据库连接：' + (dbs[0].name || dbs[0].databaseName));
        }
        var steps = S.agent.buildCommandSteps(cmd, lang);
        var node = this._createMsg('assistant', '', { noActions: true });
        node.contentEl.classList.add('has-agent');
        var self = this;
        var planMeta = { plan: { title: '执行代码块', steps: steps }, steps: [] };
        this._forceScroll = true;
        this._scrollBottom();

        OC.controllers.agent.renderPlan(node.contentEl, { title: '执行代码块', steps: steps }, {
            autoRun: true,
            onFinish: function (text, finalSteps) {
                planMeta.steps = finalSteps || [];
                store.get('messages').push({ role: 'assistant', content: text || '', meta: { agent: planMeta } });
                self._persist();
                self._scrollBottom();
            },
            onError: function (msg) {
                store.get('messages').push({
                    role: 'assistant', content: '执行失败：' + (msg || '未知错误'), meta: { agent: planMeta }
                });
                self._persist();
            }
        });
    };

    ChatController.prototype._deactivate = function () {
        this.activeStream = null;
        this.streamBody = null;
        this._forceScroll = false;
        store.set('sending', false, true);
        this._setSendState(false);
    };

    /** 中止当前生成 / 执行 */
    ChatController.prototype.stop = function (silent) {
        if (OC.controllers.agent) OC.controllers.agent.stop();
        var had = !!this.activeStream;
        if (had) { try { this.activeStream.abort(); } catch (e) {} }
        this.activeStream = null;
        store.set('sending', false, true);
        this._setSendState(false);
        if (!silent && had) {
            U.setStatus('已停止', true);
            if (this.streamBody) {
                this.streamBody.classList.remove('oc-streaming');
                var text = (this.streamRaw || '') + '\n\n_[已停止生成]_';
                this.streamBody.innerHTML = U.renderMarkdown(text);
                store.get('messages').push({ role: 'assistant', content: text });
                this._persist();
                S.usage && S.usage.refresh && S.usage.refresh();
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

    ChatController.prototype._finish = function (durationMs, isError) {
        this._deactivate();
        U.setStatus(isError ? '请求失败' : '就绪', !isError);
        this._persist();
        bus.emit(E.CHAT_DONE, { durationMs: durationMs });
        S.usage && S.usage.refresh && S.usage.refresh();
        this._scrollBottom();
    };

    // ==================== 消息操作 ====================

    ChatController.prototype.copy = function (text) {
        var value = String(text == null ? '' : text);
        if (!value) return;
        if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(value).then(function () {
                U.toast('已复制到剪贴板');
            }).catch(function () { fallbackCopy(value); });
        } else {
            fallbackCopy(value);
        }
    };

    function fallbackCopy(value) {
        try {
            var ta = document.createElement('textarea');
            ta.value = value;
            ta.style.position = 'fixed';
            ta.style.opacity = '0';
            document.body.appendChild(ta);
            ta.select();
            document.execCommand('copy');
            document.body.removeChild(ta);
            U.toast('已复制到剪贴板');
        } catch (e) {
            U.toast('复制失败，请手动选择');
        }
    }

    /** 重新提问 / 重新生成：截断到该条之前并重发 */
    ChatController.prototype.retry = function (index) {
        var msgs = (store.get('messages') || []).slice();
        if (!msgs.length) return;
        var cut = -1, question = null;
        for (var i = Math.min(index, msgs.length - 1); i >= 0; i--) {
            if (msgs[i].role === 'user') { cut = i; question = msgs[i].content; break; }
        }
        if (!question) { U.toast('未找到对应的提问'); return; }
        store.set('messages', msgs.slice(0, cut), true);
        this._renderAll(store.get('messages'));
        var self = this;
        setTimeout(function () { self.send(question); }, 40);
    };

    ChatController.prototype._persist = function () {
        var s = store.get('currentSession');
        if (!s) return;
        s.messages = store.get('messages').slice(-40);
        s.updatedAt = Date.now();
        var firstUser = s.messages.filter(function (m) { return m.role === 'user'; })[0];
        if (firstUser && (!s.title || s.title === '新会话')) {
            var t = firstUser.content.replace(/\n/g, ' ').trim();
            s.title = t.length > 20 ? t.substring(0, 20) + '…' : t;
        }
        S.session.save(s);
    };

    OC.controllers.chat = new ChatController();
})(window.OC);
