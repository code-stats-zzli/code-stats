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
        if (!S.project.current()) {
            store.set('currentSession', null, true);
            store.set('messages', [], true);
            this._renderAll([]);
            this.renderSessionMeta();
            U.toast('请先在左侧选择/新增项目');
            if (!silent) S.config.save();
            return;
        }
        var s = { id: U.uid(), title: '新会话', createdAt: Date.now(), updatedAt: Date.now(), messages: [] };
        this._toolOutputs = [];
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
        if (role !== 'user') {
            this._decorateCode(node.contentEl, content);
            this._decorateCopy(node.contentEl, content);
        }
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

    /** 为消息内的每个代码块加「复制代码」按钮 + 消息整体复制（正文） */
    ChatController.prototype._decorateCopy = function (contentEl, raw) {
        var self = this;
        U.qsa('pre', contentEl).forEach(function (pre) {
            var cp = document.createElement('button');
            cp.className = 'oc-code-copy';
            cp.title = '复制代码';
            cp.textContent = '复制代码';
            pre.classList.add('oc-pre-copyable');
            cp.addEventListener('click', function (e) {
                e.stopPropagation();
                var code = pre.querySelector('code');
                var val = code ? code.textContent : pre.textContent;
                self.copy(String(val).replace(/\n$/, ''));
            });
            pre.appendChild(cp);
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

        // 发送前先读取附件（3MB 上限），再组装上下文；内容不提前存
        S.chat.buildReady(text).then(function (built) {
            var sent = built.sentQuestion;
            store.get('messages').push({ role: 'user', content: sent });
            self.append('user', sent, true);

            var node = self._streamingBubble();
            self.streamBody = node.contentEl;
            self.streamRaw = '';
            self._setSendState(true);
            U.setStatus('读取项目能力…', true);

            if (store.get('agentOn') !== false) {
                self._runLoop(text, node, built);
            } else {
                self._startStream(text, built);
            }
        }).catch(function (err) {
            store.set('sending', false, true);
            self._setSendState(false);
            U.setStatus('附件读取失败：' + (err && err.message ? err.message : err), false);
        });
    };

    /** 多轮 Agent：Function-Calling 循环。每轮一个独立消息框堆叠在对话流，事件实时写进框内 */
    ChatController.prototype._runLoop = function (text, node, built) {
        var self = this;
        node.contentEl.classList.add('has-agent');
        node.contentEl.innerHTML = '';
        this._forceScroll = true;
        this._scrollBottom();

        function fmtMs(ms) {
            if (ms == null) return '—';
            var s = Math.max(0, Math.round(ms));
            if (s >= 60000) return (s / 60000).toFixed(1) + '分';
            if (s >= 1000) return (s / 1000).toFixed(1) + '秒';
            return s + 'ms';
        }

        var finished = false;
        var currentRound = null;   // {wrap, contentEl} 当前轮消息框
        var answerBox = null;      // 最终答案框

        function newRoundBox(round) {
            // 和对话一样：每轮独立 assistant 消息框，堆叠向下
            var n = self._createMsg('assistant', '', { noActions: true, raw: true });
            n.contentEl.classList.add('oc-agent-round-box', 'oc-streaming');
            n.contentEl.innerHTML = '<div class="oc-agent-round-head"><b>第 ' + round + ' 轮</b>' +
                '<span class="oc-agent-round-status">思考中…</span></div>' +
                '<div class="oc-agent-round-body"></div>';
            currentRound = n;
            self._forceScroll = true;
            self._scrollBottom();
            return n;
        }

        var stream = S.agent.loop(built ? built.sentQuestion : text, {
            onEvent: function (evt) {
                // ===== 排查日志：记录每类 Agent 事件 =====
                console.log('[Agent] evt.type=' + (evt && evt.type) +
                    ' currentRound=' + (currentRound ? 'yes' : 'no') +
                    ' text=' + String((evt && (evt.text || evt.msg)) || '').slice(0, 60) +
                    ' round=' + (evt && evt.round));
                if (evt.type === 'thinking_delta') {
                    window.__agentThinkingBuf = (window.__agentThinkingBuf || '') + (evt.text || '');
                    console.log('[Agent] 思考累计 ' + (window.__agentThinkingBuf || '').length + ' 字');
                }
                if (evt.type === 'error' && !finished) {
                    finished = true;
                    var errMsg = evt.message || evt.msg || evt.error || 'Agent 执行异常';
                    if (answerBox) {
                        var ab = answerBox.contentEl;
                        ab.innerHTML += '<div class="oc-msg-error">' + U.escapeHtml(errMsg) + '</div>';
                    } else if (currentRound) {
                        currentRound.contentEl.innerHTML +=
                            '<div class="oc-msg-error">' + U.escapeHtml(errMsg) + '</div>';
                    }
                    U.setStatus('Agent 执行异常', false);
                    store.get('messages').push({ role: 'assistant', content: 'Agent 执行异常：' + errMsg });
                    self._finish(undefined, true);
                    return;
                }
                // 事件写进当前轮框
                if (evt.type === 'ask') {
                    // 追问澄清：模型不确定意图，发反问。展示消息框并把发送状态复位，等待用户补充
                    finished = true;
                    var q = evt.text || evt.msg || '请补充信息';
                    var askBox = document.createElement('div');
                    askBox.className = 'oc-agent-ask';
                    askBox.innerHTML = '❓ <b>需要确认：</b>' + U.escapeHtml(q);
                    if (currentRound) currentRound.contentEl.appendChild(askBox);
                    U.setStatus('等待补充信息…', false);
                    store.get('messages').push({ role: 'assistant', content: '需要确认：' + q });
                    self._finish(undefined, true);
                    return;
                }
                if (evt.type === 'round_start') {
                    newRoundBox(evt.index || 1);
                    return;
                }
                if (evt.type === 'thinking') {
                    if (currentRound) {
                        var body = currentRound.contentEl.querySelector('.oc-agent-round-body');
                        if (body) {
                            var t = document.createElement('details');
                            t.className = 'oc-thought';
                            t.open = false;
                            t.innerHTML = '<summary>🧠 思考</summary><div class="oc-thought-text"></div>';
                            t.querySelector('.oc-thought-text').textContent = evt.text || evt.msg || '';
                            body.appendChild(t);
                        }
                        var st = currentRound.contentEl.querySelector('.oc-agent-round-status');
                        if (st) st.textContent = '思考中…';
                    }
                    self._forceScroll = true;
                    self._scrollBottom();
                    return;
                }
                if (evt.type === 'thinking_delta') {
                    // 思考过程增量（模型边想边出）：实时追加到当前 thinking 块
                    if (currentRound) {
                        var body2 = currentRound.contentEl.querySelector('.oc-agent-round-body');
                        if (body2) {
                            var details = body2.querySelector('details.oc-thought');
                            if (!details) {
                                details = document.createElement('details');
                                details.className = 'oc-thought';
                                details.open = true;
                                details.innerHTML = '<summary>🧠 思考</summary><div class="oc-thought-text"></div>';
                                body2.appendChild(details);
                            }
                            var txt = details.querySelector('.oc-thought-text');
                            var prev = txt.textContent || '';
                            var add = evt.text || evt.msg || '';
                            if (prev.length + add.length > 8000) add = add.slice(0, 8000 - prev.length);
                            txt.textContent = prev + add;
                        }
                        var st2 = currentRound.contentEl.querySelector('.oc-agent-round-status');
                        if (st2) st2.textContent = '思考中…';
                        self._forceScroll = true;
                        self._scrollBottom();
                    }
                    return;
                }
                if (evt.type === 'tool_call') {
                    if (currentRound) {
                        var body3 = currentRound.contentEl.querySelector('.oc-agent-round-body');
                        if (body3) {
                            var callRow = document.createElement('div');
                            callRow.className = 'oc-tool-row is-call';
                            var argsTxt = evt.arguments || '';
                            var disp = String(evt.name || '');
                            try {
                                var prs = JSON.parse(evt.arguments || '{}');
                                var v = Object.keys(prs).map(function (k) {
                                    return k + '=' + (typeof prs[k] === 'string' ? prs[k] : JSON.stringify(prs[k]));
                                }).join(', ');
                                if (v) disp += ' (' + v + ')';
                            } catch (e) { if (argsTxt) disp += ' (' + argsTxt + ')'; }
                            callRow.innerHTML = '<span class="oc-tool-ico">⚙</span>' +
                                '<span class="oc-tool-name">' + U.escapeHtml(evt.label || evt.name || '工具') + '</span>' +
                                '<span class="oc-tool-args">' + U.escapeHtml(disp) + '</span>';
                            body3.appendChild(callRow);
                        }
                        var st3 = currentRound.contentEl.querySelector('.oc-agent-round-status');
                        if (st3) st3.textContent = '调用 ' + (evt.label || evt.name || '工具') + '…';
                        self._forceScroll = true;
                        self._scrollBottom();
                    }
                    return;
                }
                if (evt.type === 'tool_result') {
                    if (currentRound) {
                        var body4 = currentRound.contentEl.querySelector('.oc-agent-round-body');
                        if (body4) {
                            var resRow = document.createElement('div');
                            resRow.className = 'oc-tool-row is-result ' + (evt.success ? 'is-ok' : 'is-bad');
                            var resOut2 = String(evt.output || evt.error || '');
                            // 记录完整输出（供最终答案提取下载链接）
                            self._toolOutputs = self._toolOutputs || [];
                            self._toolOutputs.push(resOut2);
                            var short2 = resOut2.length > 300 ? resOut2.substring(0, 300) + '…' : resOut2;
                            resRow.innerHTML = '<span class="oc-tool-ico">' + (evt.success ? '✓' : '✗') + '</span>' +
                                '<span class="oc-tool-name">' + U.escapeHtml(evt.label || evt.name || '工具') + '</span>' +
                                '<span class="oc-tool-args">' + (evt.success ? '成功' : '失败') +
                                    (evt.durationMs != null ? ' · ' + fmtMs(evt.durationMs) : '') + '</span>' +
                                '<pre class="oc-tool-output">' + U.escapeHtml(short2) + '</pre>';
                            body4.appendChild(resRow);
                        }
                        var st4 = currentRound.contentEl.querySelector('.oc-agent-round-status');
                        if (st4) st4.textContent = (evt.success ? '✓ 成功' : '✗ 失败') +
                            (evt.durationMs != null ? ' · ' + fmtMs(evt.durationMs) : '');
                        self._forceScroll = true;
                        self._scrollBottom();
                    }
                    return;
                }
                if (evt.type === 'round_done') {
                    if (currentRound) {
                        var st5 = currentRound.contentEl.querySelector('.oc-agent-round-status');
                        if (st5) st5.textContent = (evt.success ? '✓ 完成' : '✗ 失败') +
                            (evt.durationMs != null ? ' · ' + fmtMs(evt.durationMs) : '');
                        currentRound.contentEl.classList.remove('oc-streaming');
                    }
                    currentRound = null;
                    self._forceScroll = true;
                    self._scrollBottom();
                    return;
                }
                if (evt.type === 'answer') {
                    // 最终答案：独立 assistant 消息框（复用流式气泡继续展示）
                    var n = self._createMsg('assistant', '', { noActions: true, raw: true });
                    n.contentEl.classList.add('oc-streaming');
                    n.contentEl.innerHTML = '';
                    n.contentEl.textContent = '';
                    answerBox = n;
                    if (evt.text) {
                        n.contentEl.innerHTML = U.renderMarkdown(evt.text);
                        self._decorateCode(n.contentEl, evt.text);
                        self._decorateCopy(n.contentEl, evt.text);
                    }
                    answerBox = n;
                    self._renderActions(n, evt.text || '');
                    // 会话内工具结果产生的下载链接 → 附加到最终答案末尾（下载/复制）
                    self._appendAnswerDownloads(n.contentEl);
                    self._forceScroll = true;
                    self._scrollBottom();
                    return;
                }
                if (evt.type === 'done') {
                    // 结束：保存最终回答，正常收尾（不再是失败）
                    if (evt.text && !finished) {
                        store.get('messages').push({ role: 'assistant', content: evt.text });
                    }
                    if (!finished) {
                        finished = true;
                        U.setStatus('就绪', false);
                        self._finish(undefined, false);
                    }
                    return;
                }
                if (evt.type === 'status') U.setStatus(evt.text || 'Agent 运行中…', true);
            },
            onError: function (msg) {
                if (finished) return;
                finished = true;
                U.toast('Agent 循环不可用：' + (msg || ''));
                store.get('messages').push({ role: 'assistant', content: 'Agent 执行异常：' + (msg || '') });
                self._finish(undefined, true);
            }
        });
        this.activeStream = stream;
        OC.controllers.agent._active = null;
        stream.promise.then(function () {
            if (!finished && store.get('sending')) self._finish(undefined, true);
        });
    };

    /** 普通流式对话 */
    ChatController.prototype._startStream = function (text, built) {
        var self = this;
        var node = { contentEl: this.streamBody };
        if (!node.contentEl) { this._deactivate(); return; }
        U.setStatus('生成中…', true);

        var thinkBuf = '';
        var thinkEl = null;

        function ensureThinkEl() {
            if (!thinkEl && self.streamBody) {
                var d = document.createElement('details');
                d.className = 'oc-thinking';
                d.open = false;
                var sum = document.createElement('summary');
                sum.textContent = '🧠 思考过程';
                var div = document.createElement('div');
                div.className = 'oc-thinking-body';
                d.appendChild(sum);
                d.appendChild(div);
                self.streamBody.innerHTML = '';
                self.streamBody.appendChild(d);
                thinkEl = div;
            }
            return thinkEl;
        }

        function renderThinkSeq() {
            if (!self.streamBody) return;
            var isEmpty = !thinkBuf || !thinkBuf.trim();
            if (isEmpty && (!thinkEl || !self.streamBody.contains(thinkEl.closest('details')))) return;
            ensureThinkEl();
            thinkEl.textContent = thinkBuf;
        }

        function buildRendered() {
            var html;
            if (thinkBuf && thinkBuf.trim()) {
                ensureThinkEl();
                html = thinkEl.closest('details').outerHTML +
                    '<div class="oc-md">' + U.renderMarkdown(self.streamRaw) + '</div>';
            } else {
                html = U.renderMarkdown(self.streamRaw);
            }
            return html + '<span class="oc-caret" aria-hidden="true"></span>';
        }

        // 恒走 postStream（buildReady 已解析附件）；无 built（旧调用）时退回 sendStream 兜底
        var result = OC.http.postStream('/workbench/api/chat/stream', built.body, {
            onOpen: function () {},
            onReasoning: function (chunk, full) {
                thinkBuf = full != null && full.length ? full : (thinkBuf + (chunk || ''));
                self.streamBody.classList.remove('oc-streaming');
                renderThinkSeq();
                self._scrollBottom();
            },
            onDelta: function (delta, full) {
                self.streamRaw = full || (self.streamRaw + (delta || ''));
                if (!self.streamBody) return;
                self.streamBody.classList.remove('oc-streaming');
                self.streamBody.innerHTML = buildRendered();
                self._scrollBottom();
            },
            onDone: function (fullText, durationMs) {
                var finalText = (typeof fullText === 'string' && fullText.length) ? fullText : self.streamRaw;
                if (!self.streamBody) return;
                self.streamBody.classList.remove('oc-streaming');
                var html;
                if (thinkBuf && thinkBuf.trim()) {
                    var d2 = document.createElement('details');
                    d2.className = 'oc-thinking';
                    d2.open = false;
                    var s2 = document.createElement('summary');
                    s2.textContent = '🧠 思考过程';
                    var dv2 = document.createElement('div');
                    dv2.className = 'oc-thinking-body';
                    dv2.textContent = thinkBuf;
                    d2.appendChild(s2);
                    d2.appendChild(dv2);
                    html = d2.outerHTML + '<div class="oc-md">' +
                        (finalText ? U.renderMarkdown(finalText) : '') + '</div>';
                } else {
                    html = finalText
                        ? U.renderMarkdown(finalText)
                        : '<span class="oc-msg-empty">（未返回内容）</span>';
                }
                self.streamBody.innerHTML = html;
                self._decorateCode(self.streamBody, finalText);
                self._decorateCopy(self.streamBody, finalText);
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

        this.activeStream = result;
        result.promise.then(function () {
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

    /** 扫描会话内工具结果的下载链接，去重后附加到最终答案（下载/复制按钮） */
    ChatController.prototype._appendAnswerDownloads = function (contentEl) {
        var seen = {};
        var links = [];
        function addFromText(txt) {
            if (!txt) return;
            var s = String(txt);
            var m = s.match(/https?:\/\/[^\s"'<>]+/g);
            if (m) m.forEach(function (u) {
                var norm = u.replace(/&amp;/g, '&');
                if (!seen[norm]) { seen[norm] = true; links.push(norm); }
            });
            var d = U.extractDownload(s);
            if (d && !seen[d.url]) { seen[d.url] = true; links.push({ d: d }); }
        }
        (this._toolOutputs || []).forEach(addFromText);
        if (!links.length) {
            U.qsa('#ocMessages .oc-tool-output', document).forEach(function (el) { addFromText(el.textContent); });
        }
        if (!links.length) return;
        var wrap = document.createElement('div');
        links.forEach(function (l) {
            var url = l && l.d ? l.d.url : l;
            var d = l && l.d ? l.d : { url: url, name: '', size: null };
            wrap.insertAdjacentHTML('beforeend', U.buildDownloadCard(d) + '<br>');
        });
        contentEl.appendChild(wrap);
        U.bindDownloadCard(wrap);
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

