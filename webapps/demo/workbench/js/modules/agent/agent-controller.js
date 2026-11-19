/* ============================================================
 * OmniCode · controllers/agent-controller.js
 * Agent 交互层：
 *   1) 把后端返回的计划渲染成「计划卡片」（可折叠、可执行 / 取消）
 *   2) 执行时逐步骤更新状态与实时输出
 *   3) 会话恢复时以只读方式重放历史计划
 *   4) 维护「执行位置」下拉（本地 / SSH / 数据库）与右栏提示
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    var STATUS_TEXT = {
        pending: '待执行', running: '执行中', done: '完成', error: '失败', skip: '已跳过'
    };

    function AgentController() {
        this._active = null;   // {stream, card}
    }

    AgentController.prototype.init = function () {
        var self = this;
        this.renderToolList();
        bus.on(E.BOOTSTRAP_OK, function () {
            self.renderTargetSelect();
            self.renderTargetInfo();
        });
        bus.on(E.CONTEXT_CHANGED, function () { self.renderTargetSelect(); });
        bus.on(E.WORKSPACE_CHANGED, function () { self.renderTargetInfo(); });

        var sel = U.$('ocAgentTarget');
        if (sel) {
            sel.addEventListener('change', function () {
                store.set('agentTarget', sel.value, true);
                self.renderTargetInfo();
                S.config.save();
            });
        }
    };

    // ==================== 目标与外显信息 ====================

    AgentController.prototype.renderToolList = function () {
        var el = U.$('ocAgentTools');
        if (!el) return;
        el.innerHTML = (OC.Const.AGENT_TOOLS || []).map(function (t) {
            return '<div class="oc-agent-tool-row"><b>' + U.escapeHtml(t.key) + '</b>' +
                '<span>' + U.escapeHtml(t.label) + '</span></div>';
        }).join('');
    };

    AgentController.prototype.renderTargetSelect = function () {
        var sel = U.$('ocAgentTarget');
        if (!sel) return;
        var cur = store.get('agentTarget') || 'local';
        var conns = store.get('connectors') || { database: [], ssh: [] };
        var html = '<option value="local">⌂ 服务器本地</option>';
        (conns.ssh || []).forEach(function (c) {
            html += '<option value="ssh:' + U.escapeHtml(String(c.id)) + '">🖥 ' +
                U.escapeHtml(c.name || (c.username + '@' + c.host)) + '</option>';
        });
        (conns.database || []).forEach(function (c) {
            html += '<option value="db:' + U.escapeHtml(String(c.id)) + '">▤ ' +
                U.escapeHtml(c.name || c.databaseName || '数据库') + '</option>';
        });
        sel.innerHTML = html;
        sel.value = cur;
        if (!sel.value) { sel.value = 'local'; store.set('agentTarget', 'local', true); }
    };

    AgentController.prototype.renderTargetInfo = function () {
        var el = U.$('ocAgentTargetInfo');
        if (!el) return;
        var target = store.get('agentTarget') || 'local';
        var text;
        if (target.indexOf('ssh:') === 0) {
            text = '执行位置：SSH · ' + S.workspace.label(target, '');
        } else if (target.indexOf('db:') === 0) {
            text = '执行位置：数据库 · ' + S.workspace.label(target, '');
        } else {
            var ws = S.workspace.current();
            text = '执行位置：服务器本地' + (ws.path ? ' · ' + ws.path : '');
        }
        el.textContent = text;
    };

    // ==================== 计划卡片 ====================

    /**
     * 渲染计划卡片。
     * @param {Element} container 承载卡片的消息内容容器
     * @param {Object} plan {title, summary, steps}
     * @param {Object} opts {autoRun, onFinish(text, steps), onError(msg)}
     */
    AgentController.prototype.renderPlan = function (container, plan, opts) {
        opts = opts || {};
        var steps = plan.steps || [];
        container.innerHTML = '';

        var card = document.createElement('div');
        card.className = 'oc-agent-card';
        card.innerHTML =
            '<div class="oc-agent-card-head">' +
                '<span class="oc-agent-badge">✦ Agent</span>' +
                '<span class="oc-agent-card-title">' + U.escapeHtml(plan.title || '执行计划') + '</span>' +
                '<span class="oc-agent-card-count">' + steps.length + ' 步</span>' +
                '<button class="oc-agent-fold" title="折叠/展开">收起</button>' +
            '</div>' +
            (plan.summary ? '<div class="oc-agent-card-sum">' + U.escapeHtml(plan.summary) + '</div>' : '') +
            '<div class="oc-agent-steps">' + steps.map(function (s, i) { return stepHtml(s, i); }).join('') + '</div>' +
            '<div class="oc-agent-actions">' +
                '<button class="oc-btn oc-btn-primary oc-agent-run">执行计划</button>' +
                '<button class="oc-btn oc-agent-cancel">取消</button>' +
            '</div>';
        container.appendChild(card);

        var stepsEl = card.querySelector('.oc-agent-steps');
        card.querySelector('.oc-agent-fold').addEventListener('click', function () {
            var hidden = stepsEl.hidden;
            stepsEl.hidden = !hidden;
            this.textContent = hidden ? '收起' : '展开';
        });
        card.querySelector('.oc-agent-cancel').addEventListener('click', function () {
            card.querySelector('.oc-agent-actions').innerHTML =
                '<span class="oc-agent-note">已取消，未执行任何命令</span>';
        });
        var self = this;
        card.querySelector('.oc-agent-run').addEventListener('click', function () {
            self._execute(card, plan, opts);
        });

        if (opts.autoRun) {
            setTimeout(function () { self._execute(card, plan, opts); }, 60);
        }
        return card;
    };

    /** 只读重放（会话恢复） */
    AgentController.prototype.renderPlanReadonly = function (container, meta) {
        var plan = meta.plan || { title: '执行计划', steps: meta.steps || [] };
        var card = document.createElement('div');
        card.className = 'oc-agent-card is-readonly';
        var base = plan.steps || [];
        var steps = (meta.steps && meta.steps.length)
            ? meta.steps.map(function (s) {
                var b = base.filter(function (x) { return x.id === s.id; })[0] || {};
                return {
                    id: s.id, type: b.type, title: s.title || b.title,
                    detail: b.detail || b.cmd || b.sql || b.path,
                    status: s.status, output: s.output
                };
            })
            : base;
        card.innerHTML =
            '<div class="oc-agent-card-head">' +
                '<span class="oc-agent-badge">✦ Agent</span>' +
                '<span class="oc-agent-card-title">' + U.escapeHtml(plan.title || '执行计划') + '</span>' +
                '<span class="oc-agent-card-count">' + steps.length + ' 步</span>' +
            '</div>' +
            '<div class="oc-agent-steps">' + steps.map(function (s, i) { return stepHtml(s, i); }).join('') + '</div>';
        container.innerHTML = '';
        container.appendChild(card);
        U.qsa('.oc-agent-step', card).forEach(function (row, i) {
            var s = steps[i] || {};
            applyStatus(row, s.status || 'done');
            var out = row.querySelector('.oc-agent-step-output');
            if (s.output) { out.hidden = false; out.textContent = String(s.output); }
        });
        return card;
    };

    // ==================== 执行 ====================

    AgentController.prototype._execute = function (card, plan, opts) {
        var self = this;
        var actions = card.querySelector('.oc-agent-actions');
        actions.innerHTML = '<span class="oc-agent-running">正在执行…</span>' +
            '<button class="oc-btn oc-agent-stop">停止</button>';
        card.classList.add('is-running');
        U.setStatus('Agent 执行中…', true);

        var finished = false;
        var finalSteps = [];

        var stream = S.agent.run(plan.steps || [], {
            onEvent: function (evt) {
                if (evt.type === 'step_delta') { self._appendDelta(card, evt); return; }
                if (evt.type !== 'step') return;
                var row = card.querySelector('.oc-agent-step[data-id="' + evt.id + '"]');
                if (!row) return;
                applyStatus(row, evt.status);
                if (evt.status === 'running') { row.classList.add('is-running'); }
                if (evt.output != null) {
                    var out = row.querySelector('.oc-agent-step-output');
                    out.hidden = false;
                    out.textContent = evt.output;
                }
                if (evt.durationMs != null) {
                    var ms = row.querySelector('.oc-agent-ms');
                    if (ms) ms.textContent = evt.durationMs + ' ms';
                }
                row.classList.remove('is-running');
                card.classList.toggle('has-error', evt.status === 'error');
            },
            onDone: function (text) {
                if (finished) return;
                finished = true;
                card.classList.remove('is-running');
                U.qsa('.oc-agent-step', card).forEach(function (row) {
                    finalSteps.push({
                        id: row.getAttribute('data-id'),
                        title: (row.querySelector('.oc-agent-step-title') || {}).textContent || '',
                        status: row.getAttribute('data-status') || 'done',
                        output: (row.querySelector('.oc-agent-step-output') || {}).textContent || ''
                    });
                });
                actions.innerHTML = '<span class="oc-agent-done">✓ 执行结束</span>';
                var total = finalSteps.length;
                var failed = finalSteps.filter(function (s) { return s.status === 'error'; }).length;
                actions.innerHTML = '<span class="oc-agent-done">' +
                    (failed ? '⚠ 执行结束，' + failed + '/' + total + ' 步失败' : '✓ 全部 ' + total + ' 步执行完成') +
                    '</span>';
                U.setStatus(failed ? 'Agent 执行失败' : 'Agent 执行完成', !failed);
                self._active = null;
                if (opts.onFinish) opts.onFinish(text, finalSteps);
            },
            onError: function (msg) {
                if (finished) return;
                finished = true;
                card.classList.remove('is-running');
                actions.innerHTML = '<span class="oc-agent-fail">执行失败：' + U.escapeHtml(msg || '未知错误') + '</span>';
                U.setStatus('Agent 执行失败', false);
                self._active = null;
                if (opts.onError) opts.onError(msg);
            }
        });

        var stopBtn = actions.querySelector('.oc-agent-stop');
        if (stopBtn) {
            stopBtn.addEventListener('click', function () {
                try { stream.abort(); } catch (e) {}
                actions.innerHTML = '<span class="oc-agent-note">已停止执行</span>';
                card.classList.remove('is-running');
                self._active = null;
                U.setStatus('已停止', true);
                if (opts.onError) opts.onError('已停止执行');
            });
        }
        this._active = { stream: stream, card: card };
        return stream;
    };

    AgentController.prototype._appendDelta = function (card, evt) {
        var row = card.querySelector('.oc-agent-step[data-id="' + evt.id + '"]');
        if (!row) return;
        var out = row.querySelector('.oc-agent-step-output');
        if (!out) return;
        out.hidden = false;
        out.textContent += (evt.text || '') + '\n';
        var body = U.$('ocMessages');
        if (body) {
            var nearBottom = (body.scrollHeight - body.scrollTop - body.clientHeight) < 160;
            if (nearBottom) body.scrollTop = body.scrollHeight;
        }
    };

    AgentController.prototype.stop = function () {
        if (this._active && this._active.stream) {
            try { this._active.stream.abort(); } catch (e) {}
            this._active = null;
        }
    };

    // ==================== 模板 ====================

    function stepHtml(step, i) {
        var type = step.type || 'exec';
        var icon = type === 'ssh' ? '▣' : (type === 'sql' ? '▤' : (type === 'maven' ? '⬡' : (type === 'write' ? '✎' : '⌘')));
        var detail = step.detail || step.cmd || step.sql || step.path || '';
        return '<div class="oc-agent-step" data-id="' + U.escapeHtml(step.id || ('s' + (i + 1))) + '" data-status="' +
            U.escapeHtml(step.status || 'pending') + '">' +
            '<span class="oc-agent-step-ico">' + icon + '</span>' +
            '<div class="oc-agent-step-main">' +
                '<div class="oc-agent-step-head">' +
                    '<span class="oc-agent-step-title">' + U.escapeHtml(step.title || ('步骤 ' + (i + 1))) + '</span>' +
                    '<span class="oc-agent-step-status">' + (STATUS_TEXT[step.status] || '待执行') + '</span>' +
                    '<span class="oc-agent-ms"></span>' +
                '</div>' +
                (detail ? '<code class="oc-agent-step-detail">' + U.escapeHtml(String(detail)) + '</code>' : '') +
                '<pre class="oc-agent-step-output" hidden></pre>' +
            '</div>' +
        '</div>';
    }

    function applyStatus(row, status) {
        row.setAttribute('data-status', status);
        var el = row.querySelector('.oc-agent-step-status');
        if (el) el.textContent = STATUS_TEXT[status] || status;
    }

    OC.controllers.agent = new AgentController();
})(window.OC);
