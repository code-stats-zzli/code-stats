/* ============================================================
 * OmniCode · controllers/agent-controller.js
 * Agent 交互层：
 *   1) 把后端返回的计划渲染成「计划卡片」（可折叠、可执行 / 取消）
 *   2) 执行时逐步骤更新状态与实时输出
 *   3) 会话恢复时以只读方式重放历史计划
 *   4) 右栏展示当前执行位置（不在对话框内选择目标）
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    var STATUS_TEXT = {
        pending: '待执行', running: '执行中', done: '完成', error: '失败', skip: '已跳过'
    };

    function fmtMs(ms) {
        var n = Number(ms) || 0;
        if (n < 1000) return n + ' ms';
        if (n < 60000) return (n / 1000).toFixed(n < 10000 ? 1 : 0) + ' 秒';
        return Math.floor(n / 60000) + ' 分 ' + Math.round((n % 60000) / 1000) + ' 秒';
    }

    function AgentController() {
        this._active = null;   // {stream, card}
        this._timer = null;    // 实时计时器
        this._clock = null;    // {start, estimated, card}
    }

    AgentController.prototype.init = function () {
        var self = this;
        this.renderToolList();
        this.renderCatalog();
        this.renderCatalogSelection();
        var refreshBtn = U.$('ocCatalogRefresh');
        if (refreshBtn) refreshBtn.addEventListener('click', function () { self.renderCatalog(true); });
        var clearBtn = U.$('ocCatalogClear');
        if (clearBtn) clearBtn.addEventListener('click', function () {
            store.set('agentApiModule', '', true);
            self.renderCatalogSelection();
            U.toast('已清除模块限制，恢复全部能力');
        });
        bus.on(E.BOOTSTRAP_OK, function () {
            self.renderTargetSelect();
            self.renderTargetInfo();
        });
        bus.on(E.CONTEXT_CHANGED, function () { self.renderTargetInfo(); });
        bus.on(E.WORKSPACE_CHANGED, function () { self.renderTargetInfo(); });
    };

    // ==================== 能力方向列表（swag 真实 API 自动生成） ====================

    AgentController.prototype.renderCatalog = function (force) {
        var el = U.$('ocCatalog');
        if (!el || !S.agent.catalog) return;
        var self = this;
        if (!force && this._catalogLoaded) return;
        el.innerHTML = '<div class="oc-catalog-empty">扫描系统接口中…</div>';
        S.agent.catalog().then(function (res) {
            var data = res && (res.data || res) || {};
            var dirs = data.apiCatalog ? data.apiCatalog.directions : data.directions;
            if (!dirs || !dirs.length) {
                el.innerHTML = '<div class="oc-catalog-empty">未扫描到系统接口（swag 可能未启动）</div>';
                return;
            }
            self._catalogLoaded = true;
            self._catalog = dirs;
            el.innerHTML = dirs.map(function (mod, i) {
                var funcs = mod.functions || [];
                var fIds = funcs.map(function (f) { return f.name; });
                return '<details class="oc-catalog-mod" data-module="' + U.escapeHtml(mod.module) + '">' +
                    '<summary><span class="oc-cat-mod-name">' + U.escapeHtml(mod.module) + '</span>' +
                        '<span class="oc-cat-mod-count">' + (mod.count || funcs.length) + '</span></summary>' +
                    '<div class="oc-cat-mod-body">' +
                        '<button class="oc-cat-run" data-module="' + U.escapeHtml(mod.module) +
                            '" data-names="' + U.escapeHtml(fIds.join(',')) + '">用这个模块执行任务</button>' +
                        funcs.slice(0, 30).map(function (f) {
                            return '<div class="oc-cat-fn" title="' + U.escapeHtml(f.summary || '') + '">' +
                                '<span class="oc-cat-fn-method m-' + U.escapeHtml((f.method || 'GET').toLowerCase()) + '">' +
                                    U.escapeHtml(f.method || 'GET') + '</span>' +
                                '<code>' + U.escapeHtml(f.path) + '</code></div>';
                        }).join('') +
                    '</div></details>';
            }).join('');
            U.qsa('.oc-cat-run', el).forEach(function (btn) {
                btn.addEventListener('click', function () {
                    var module = btn.getAttribute('data-module');
                    store.set('agentApiModule', module, true);
                    self.renderCatalogSelection();
                    U.toast('已选模块「' + module + '」，接下来的任务只在该模块的真实接口里选函数');
                    var input = U.$('ocInput');
                    if (input) { input.focus(); }
                });
            });
            self.renderCatalogSelection();
        }).catch(function () {
            el.innerHTML = '<div class="oc-catalog-empty">扫描失败，点 ↻ 重试</div>';
        });
    };

    AgentController.prototype.renderCatalogSelection = function () {
        var box = U.$('ocCatalogSel');
        var nameEl = U.$('ocCatalogSelName');
        var cur = store.get('agentApiModule') || '';
        if (!box) return;
        box.hidden = !cur;
        if (nameEl) nameEl.textContent = cur;
        U.qsa('.oc-catalog-mod', U.$('ocCatalog') || document).forEach(function (d) {
            d.classList.toggle('is-selected', d.getAttribute('data-module') === cur);
        });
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

    /** 兼容旧调用：执行目标不再在对话框选择，这里只刷新右栏展示 */
    AgentController.prototype.renderTargetSelect = function () {
        this.renderTargetInfo();
    };

    AgentController.prototype.renderTargetInfo = function () {
        var el = U.$('ocAgentTargetInfo');
        if (!el) return;
        var target = store.get('agentTarget') || 'auto';
        var text;
        if (target.indexOf('ssh:') === 0) {
            text = '执行位置：SSH · ' + S.workspace.label(target, '');
        } else if (target.indexOf('db:') === 0) {
            text = '执行位置：数据库 · ' + S.workspace.label(target, '');
        } else {
            text = '执行位置：自动识别 · 模型根据问题选择 SSH / 数据库 / 本地';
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

    // ==================== 多轮循环 ====================

    /** 渲染多轮 Agent 循环容器（事件由 applyLoopEvent 逐步写入） */
    AgentController.prototype.renderLoop = function (container) {
        var self = this;
        container.innerHTML = '';
        var card = document.createElement('div');
        card.className = 'oc-agent-loop';
        card.innerHTML =
            '<div class="oc-loop-head"><span class="oc-agent-badge">✦ Agent</span>' +
                '<span class="oc-loop-head-title">多轮自主执行</span>' +
                '<span class="oc-loop-total" hidden></span></div>' +
            '<div class="oc-loop-meta">' +
                '<span class="oc-loop-think">· 准备中…</span>' +
                '<span class="oc-loop-clock" hidden>已用 <b>0.0s</b> · 预计 <b>—</b></span>' +
                '<span class="oc-loop-ctx" hidden title="上下文窗口用量">上下文 —</span>' +
            '</div>' +
            '<div class="oc-loop-route" hidden></div>' +
            '<details class="oc-loop-thinkbox" hidden><summary>查看模型思考过程</summary>' +
                '<div class="oc-loop-thinktext"></div></details>' +
            '<div class="oc-loop-status">正在读取项目与能力…</div>' +
            '<div class="oc-loop-intents" hidden></div>' +
            '<div class="oc-loop-progress" hidden><div class="oc-loop-progress-bar"><span></span></div>' +
                '<span class="oc-loop-progress-text">闭环进行中</span></div>' +
            '<div class="oc-loop-live oc-md" hidden><div class="oc-loop-live-bar">模型正在输出<span class="oc-loop-live-caret"></span></div>' +
                '<div class="oc-loop-live-text"></div></div>' +
            '<div class="oc-loop-rounds"></div>' +
            '<div class="oc-loop-answer oc-md" hidden></div>' +
            '<div class="oc-loop-actions"><span class="oc-loop-running">运行中…</span>' +
                '<button class="oc-btn oc-loop-stop">停止</button></div>';
        container.appendChild(card);
        this._startClock(card);
        var stopBtn = card.querySelector('.oc-loop-stop');
        if (stopBtn) stopBtn.addEventListener('click', function () {
            self._stopClock();
            bus.emit(E.STOP_REQUEST, {});
        });
        return card;
    };

    /** 每秒刷新已用时长与预计剩余 */
    AgentController.prototype._startClock = function (card) {
        var self = this;
        this._stopClock();
        this._clock = { start: Date.now(), estimated: 0, card: card };
        var clockEl = card.querySelector('.oc-loop-clock');
        if (clockEl) clockEl.hidden = false;
        this._timer = setInterval(function () {
            if (!self._clock) return;
            var c = self._clock;
            var elapsed = Date.now() - c.start;
            var est = c.estimated || 0;
            var left = est > elapsed ? est - elapsed : 0;
            var b = c.card.querySelectorAll('.oc-loop-clock b');
            if (b.length >= 2) {
                b[0].textContent = fmtMs(elapsed);
                b[1].textContent = est ? (left > 0 ? '剩 ' + fmtMs(left) : '即将完成') : '测算中…';
            }
        }, 1000);
    };

    AgentController.prototype._stopClock = function () {
        if (this._timer) { clearInterval(this._timer); this._timer = null; }
    };

    /** 把上下文用量同步到输入框常驻 Token 指示器 */
    AgentController.prototype._syncMeter = function (used, window, ratio) {
        var val = U.$('ocTokenMeterVal');
        var meter = U.$('ocTokenMeter');
        if (val) val.textContent = used >= 1000 ? (used / 1000).toFixed(1) + 'k' : String(used);
        if (meter) {
            meter.title = '输入上下文 ' + used + ' / ' + window + ' tok (' + ratio + '%)' +
                (ratio >= 85 ? ' · 接近上限，已自动压缩' : '');
            meter.classList.toggle('is-hot', ratio >= 85);
        }
    };

    /** 结束后把指示器交还给用量统计 */
    AgentController.prototype._restoreMeter = function () {
        var meter = U.$('ocTokenMeter');
        if (meter) {
            meter.classList.remove('is-hot');
            meter.title = 'Token 用量 · 悬浮查看概况，点击查看详情';
        }
        if (OC.controllers.usage && OC.controllers.usage.render) OC.controllers.usage.render();
    };

    /** 把一条循环事件写入卡片 */
    AgentController.prototype.applyLoopEvent = function (card, evt, opts) {
        opts = opts || {};
        if (!card || !evt) return;
        var self = this;
        var roundsEl = card.querySelector('.oc-loop-rounds');
        var statusEl = card.querySelector('.oc-loop-status');
        var answerEl = card.querySelector('.oc-loop-answer');
        var actionsEl = card.querySelector('.oc-loop-actions');

        if (evt.type === 'status') {
            if (statusEl) statusEl.textContent = evt.text || '';
            return;
        }
        if (evt.type === 'intent') {
            // 模型意图轨迹：每一步在干什么 + 属于哪一层（L1 路由 / L2 校验 / L3 分流）+ 谁判的（规则/模型）
            var box = card.querySelector('.oc-loop-intents');
            if (box) {
                box.hidden = false;
                var key = (evt.layer || '') + '|' + (evt.phase || '') + '|' + (evt.step || '');
                var row = box.querySelector('[data-key="' + key.replace(/["\\]/g, '') + '"]');
                if (!row) {
                    row = document.createElement('div');
                    row.className = 'oc-intent-row';
                    row.setAttribute('data-key', key);
                    row.innerHTML = '<span class="oc-intent-step"></span>' +
                        '<span class="oc-intent-layer"></span>' +
                        '<span class="oc-intent-phase"></span>' +
                        '<span class="oc-intent-text"></span>' +
                        '<span class="oc-intent-state"></span>';
                    box.appendChild(row);
                }
                var stepEl = row.querySelector('.oc-intent-step');
                var layerEl = row.querySelector('.oc-intent-layer');
                var phaseEl = row.querySelector('.oc-intent-phase');
                var textEl = row.querySelector('.oc-intent-text');
                var stateEl = row.querySelector('.oc-intent-state');
                if (stepEl) stepEl.textContent = evt.step ? String(evt.step) : '';
                if (layerEl) {
                    var lv = Number(evt.layer) || 1;
                    layerEl.textContent = 'L' + lv;
                    layerEl.className = 'oc-intent-layer' + (evt.by === 'rule' ? ' is-rule' : ' is-model');
                    layerEl.title = evt.by === 'rule' ? '确定性规则判定' : '模型判定';
                }
                if (phaseEl) phaseEl.textContent = evt.phase || '';
                if (textEl) textEl.textContent = evt.text || '';
                if (stateEl) {
                    var st = evt.state || '';
                    stateEl.textContent = st === 'done' ? '✓' : (st === 'running' ? '◌' : '');
                    stateEl.className = 'oc-intent-state' + (st === 'done' ? ' is-done' : (st === 'running' ? ' is-running' : ''));
                }
                row.classList.toggle('is-running', evt.state === 'running');
                var n = box.querySelectorAll('.oc-intent-row').length;
                if (n > 40) box.removeChild(box.firstChild);
            }
            if (statusEl) statusEl.textContent = (evt.phase ? '[' + evt.phase + '] ' : '') + (evt.text || '');
            this._scrollLoop(card);
            return;
        }
        if (evt.type === 'function') {
            // 原生函数调用：显示模型选了哪个函数、填了什么参数
            var fBox = card.querySelector('.oc-loop-intents');
            if (fBox) {
                fBox.hidden = false;
                var fKey = 'fn|' + (evt.round || '') + '|' + (evt.name || '');
                var fRow = fBox.querySelector('[data-key="' + fKey.replace(/["\\]/g, '') + '"]');
                if (!fRow) {
                    fRow = document.createElement('div');
                    fRow.className = 'oc-intent-row is-function';
                    fRow.setAttribute('data-key', fKey);
                    fRow.innerHTML = '<span class="oc-intent-step"></span>' +
                        '<span class="oc-intent-phase"></span>' +
                        '<span class="oc-intent-text"></span>' +
                        '<span class="oc-intent-state"></span>';
                    fBox.appendChild(fRow);
                }
                var fs = fRow.querySelector('.oc-intent-step');
                var fp = fRow.querySelector('.oc-intent-phase');
                var ft = fRow.querySelector('.oc-intent-text');
                var fst = fRow.querySelector('.oc-intent-state');
                if (fs) fs.textContent = evt.round ? 'F' + evt.round : '';
                if (fp) fp.textContent = '函数调用';
                if (ft) {
                    var arg = evt.arguments ? JSON.stringify(evt.arguments) : '';
                    ft.textContent = evt.name + (arg && arg !== '{}' ? '(' + arg + ')' : '') +
                        (evt.native ? '' : ' · 文本兜底');
                }
                if (fst) fst.textContent = '→';
                if (fBox.querySelectorAll('.oc-intent-row').length > 40) fBox.removeChild(fBox.firstChild);
            }
            if (statusEl) statusEl.textContent = '[函数调用] ' + (evt.name || '');
            this._scrollLoop(card);
            return;
        }
        if (evt.type === 'route') {
            // 顶层路由结果：模型能力 / 系统能力 + 选中的模块家族
            var rEl = card.querySelector('.oc-loop-route');
            if (rEl) {
                rEl.hidden = false;
                var catLabel = evt.category === 'chat' ? '模型能力' : '系统能力';
                var by = evt.categoryBy === 'rule' ? '规则' : '模型';
                var txt = '顶层：' + catLabel + '（' + by + '）';
                if (evt.familyLabel) txt += ' → 模块：' + evt.familyLabel;
                rEl.textContent = txt;
                rEl.className = 'oc-loop-route ' + (evt.category === 'chat' ? 'is-chat' : 'is-system');
                rEl.title = 'Layer1 分层路由：顶层类别 → 模块家族 → 工具';
            }
            return;
        }
        if (evt.type === 'validate') {
            // Layer2 确定性校验：schema / 模块归属 / 重复 / 业务规则
            var vEl = card.querySelector('.oc-loop-validate');
            if (!vEl) {
                vEl = document.createElement('div');
                vEl.className = 'oc-loop-validate';
                var boxV = card.querySelector('.oc-loop-intents');
                if (boxV) boxV.parentNode.insertBefore(vEl, boxV.nextSibling);
                else card.appendChild(vEl);
            }
            vEl.hidden = false;
            vEl.className = 'oc-loop-validate ' + (evt.ok ? 'is-ok' : (evt.hard ? 'is-hard' : 'is-warn'));
            vEl.textContent = (evt.ok ? '✓ L2 校验通过' : (evt.hard ? '✗ L2 硬违规终止' : '↻ L2 拒绝并回灌')) +
                (evt.note ? ' · ' + evt.note : '');
            return;
        }
        if (evt.type === 'escalate') {
            // Layer3 步级分流：置信度不足 / 连续被拒 → 升级单步决策
            var boxE = card.querySelector('.oc-loop-intents');
            if (boxE) {
                var er = document.createElement('div');
                er.className = 'oc-intent-row is-escalate';
                er.innerHTML = '<span class="oc-intent-step">↑</span>' +
                    '<span class="oc-intent-layer is-model">L3</span>' +
                    '<span class="oc-intent-phase">升级</span>' +
                    '<span class="oc-intent-text"></span>';
                var et = er.querySelector('.oc-intent-text');
                if (et) et.textContent = '升级到 ' + (evt.to || '窄化重问') + '：' + (evt.reason || '');
                boxE.appendChild(er);
            }
            return;
        }
        if (evt.type === 'guard') {
            // 循环守卫触发：不再让模型"再想想"，直接收尾
            var boxG = card.querySelector('.oc-loop-intents');
            if (boxG) {
                var gr = document.createElement('div');
                gr.className = 'oc-intent-row is-guard';
                gr.innerHTML = '<span class="oc-intent-step">⛔</span>' +
                    '<span class="oc-intent-layer is-rule">GUARD</span>' +
                    '<span class="oc-intent-phase">循环守卫</span>' +
                    '<span class="oc-intent-text"></span>';
                var gt = gr.querySelector('.oc-intent-text');
                if (gt) gt.textContent = evt.engine || '';
                boxG.appendChild(gr);
            }
            if (statusEl) statusEl.textContent = '检测到循环，停止继续尝试…';
            return;
        }
        if (evt.type === 'report') {
            // 结构化报告：blocked_at 让"卡在哪、为什么"可定位
            card._report = evt;
            return;
        }
        if (evt.type === 'data') {
            // 工具返回的真实数据（模块清单/API 清单）——折叠展示，可展开核对
            var box2 = card.querySelector('.oc-loop-intents');
            if (box2) {
                var drow = document.createElement('details');
                drow.className = 'oc-intent-data';
                drow.innerHTML = '<summary>' + (evt.key === 'modules' ? '真实模块清单' :
                    (evt.key === 'api' ? '真实 API 数据' : '工具数据')) + '</summary>' +
                    '<pre></pre>';
                var pre = drow.querySelector('pre');
                if (pre) pre.textContent = evt.text || '';
                box2.appendChild(drow);
            }
            return;
        }
        if (evt.type === 'context') {
            var ctxEl = card.querySelector('.oc-loop-ctx');
            if (ctxEl) {
                var ratio = Number(evt.ratio) || 0;
                ctxEl.hidden = false;
                ctxEl.textContent = '上下文 ' + (evt.used || 0) + ' / ' + (evt.window || 0) +
                    ' (' + ratio + '%)' + (evt.compacted ? ' · 已压缩' : '') + (evt.nearLimit ? ' · 接近上限' : '');
                ctxEl.classList.toggle('is-warn', !!evt.nearLimit);
                ctxEl.classList.toggle('is-compact', !!evt.compacted);
            }
            self._syncMeter(evt.used || 0, evt.window || 0, ratio);
            return;
        }
        if (evt.type === 'thinking') {
            var thinkEl = card.querySelector('.oc-loop-think');
            if (thinkEl) {
                thinkEl.textContent = '◌ 第 ' + (evt.round || 1) + ' 轮思考中：' + (evt.text || '编排工具…');
                thinkEl.classList.add('is-thinking');
            }
            if (statusEl) statusEl.textContent = evt.text || '模型规划中…';
            return;
        }
        if (evt.type === 'thinking_delta') {
            // 推理模型的实时思考片段：界面显示"正在思考 N 字"，全文收进可折叠区
            var box = card.querySelector('.oc-loop-thinkbox');
            var txtEl = box ? box.querySelector('.oc-loop-thinktext') : null;
            if (box && txtEl) {
                box.hidden = false;
                var prev = txtEl.textContent || '';
                // 只保留末尾一段，避免长文本无限膨胀
                var next = prev + (evt.text || '');
                if (next.length > 6000) next = next.slice(-6000);
                txtEl.textContent = next;
                var thinkElD = card.querySelector('.oc-loop-think');
                if (thinkElD) {
                    thinkElD.textContent = '◌ 第 ' + (evt.round || 1) + ' 轮思考中 · 已推理 ' +
                        next.length + ' 字（本地模型较慢，请稍候）';
                    thinkElD.classList.add('is-thinking');
                }
            }
            return;
        }
        if (evt.type === 'thinking_done') {
            var thinkEl2 = card.querySelector('.oc-loop-think');
            if (thinkEl2) {
                thinkEl2.textContent = '✓ 第 ' + (evt.round || 1) + ' 轮思考完成 · ' + fmtMs(evt.durationMs) +
                    (evt.tokens ? ' · ' + evt.tokens + ' token' : '');
                thinkEl2.classList.remove('is-thinking');
            }
            return;
        }
        if (evt.type === 'answer_delta') {
            // 模型正文逐块到达：实时显示正在写的内容（可能是 plan 围栏，也可能是最终答案）
            var live = card.querySelector('.oc-loop-live');
            var liveText = live ? live.querySelector('.oc-loop-live-text') : null;
            if (live && liveText) {
                live.hidden = false;
                var cur = (liveText.textContent || '') + (evt.text || '');
                if (cur.length > 20000) cur = cur.slice(-20000);
                liveText.textContent = cur;
                if (statusEl) statusEl.textContent = '模型正在生成第 ' + (evt.round || 1) + ' 轮输出…';
                this._scrollLoop(card);
                // 记录原文，供 answer 事件去重
                card._liveRaw = cur;
            }
            return;
        }
        if (evt.type === 'round') {
            // 模型输出被解析为执行计划 → 收起实时输出区（plan JSON 不展示给用户），改用步骤卡片
            var liveOnRound = card.querySelector('.oc-loop-live');
            if (liveOnRound) liveOnRound.hidden = true;
            var steps = evt.steps || [];
            var totalEl = card.querySelector('.oc-loop-total');
            if (totalEl) {
                totalEl.hidden = false;
                totalEl.textContent = '第 ' + evt.index + ' / ' + evt.total + ' 轮 · 预计 ' + fmtMs(evt.estimatedMs);
            }
            if (this._clock) {
                // 预计总时长 = 当前已用 + 本轮预计 × 剩余轮数（含本轮）
                var remainRounds = Math.max(1, (Number(evt.total) || 1) - (Number(evt.index) || 1) + 1);
                this._clock.estimated = (Date.now() - this._clock.start) + (Number(evt.estimatedMs) || 8000) * remainRounds;
            }
            var round = document.createElement('div');
            round.className = 'oc-loop-round is-running';
            round.setAttribute('data-round', evt.index);
            round.innerHTML =
                '<div class="oc-round-head"><span class="oc-round-badge">' + evt.index + '</span>' +
                    '<span class="oc-round-title">' + U.escapeHtml(evt.title || '执行计划') + '</span>' +
                    '<span class="oc-round-ms">预计 ' + fmtMs(evt.estimatedMs) + '</span></div>' +
                '<div class="oc-agent-steps">' + steps.map(function (s, i) { return stepHtml(s, i); }).join('') + '</div>';
            roundsEl.appendChild(round);
            if (statusEl) statusEl.textContent = '第 ' + evt.index + ' 轮执行中…';
            this._scrollLoop(card);
            return;
        }
        if (evt.type === 'progress') {
            // 闭环进度：识别意图 → 执行 → 验证 → 继续
            var pg = card.querySelector('.oc-loop-progress');
            if (pg) {
                pg.hidden = false;
                var txt = pg.querySelector('.oc-loop-progress-text');
                var bar = pg.querySelector('.oc-loop-progress-bar span');
                var done = evt.state === '完成' || evt.state === '已完成';
                if (txt) {
                    txt.textContent = '闭环 · ' + (evt.intent || 'agent') + ' · 第 ' + (evt.round || 1) +
                        ' 步 · ' + (evt.phase || evt.state || '') +
                        (evt.gathered ? ' · 已取 ' + evt.gathered + ' 项真实数据' : '');
                }
                if (bar) bar.style.width = done ? '100%' : Math.min(90, 20 + (evt.round || 1) * 12) + '%';
                pg.classList.toggle('is-done', !!done);
            }
            if (statusEl && evt.phase) statusEl.textContent = '闭环：' + evt.phase + (evt.state ? '（' + evt.state + '）' : '');
            var thinkElP = card.querySelector('.oc-loop-think');
            if (thinkElP && evt.phase) {
                thinkElP.textContent = '◌ 第 ' + (evt.round || 1) + ' 轮 · ' + evt.phase;
                thinkElP.classList.add('is-thinking');
            }
            this._scrollLoop(card);
            return;
        }
        if (evt.type === 'verify') {
            // 单步验证结果：✓ 数据可信 / ✗ 无输出或失败
            var vrow = card.querySelector('.oc-agent-step[data-id="' + evt.id + '"]');
            if (vrow) {
                var vhead = vrow.querySelector('.oc-agent-step-head');
                if (vhead && !vhead.querySelector('.oc-verify')) {
                    var badge = document.createElement('span');
                    badge.className = 'oc-verify ' + (evt.ok ? 'is-ok' : 'is-bad');
                    badge.textContent = evt.ok ? '✓ 已验证' : '✗ 未通过';
                    if (evt.note) badge.title = evt.note;
                    vhead.appendChild(badge);
                }
            }
            return;
        }
        if (evt.type === 'fallback') {
            // 接口未成功 → 命令兜底：在步骤上显示一行降级说明
            var frow = card.querySelector('.oc-agent-step[data-id="' + evt.id + '"]');
            if (frow) {
                var fb = frow.querySelector('.oc-fallback');
                if (!fb) {
                    fb = document.createElement('div');
                    fb.className = 'oc-fallback';
                    var body = frow.querySelector('.oc-agent-step-body') || frow;
                    body.appendChild(fb);
                }
                fb.textContent = '↳ ' + (evt.from || '接口') + ' 未成功 → 命令兜底' +
                    (evt.cmd ? '：' + evt.cmd : '') + (evt.reason ? '（' + evt.reason + '）' : '');
                fb.title = evt.reason || evt.cmd || '';
            }
            if (statusEl) statusEl.textContent = '接口未成功，正在用服务器命令兜底…';
            return;
        }
        if (evt.type === 'step_delta') { this._appendDelta(card, evt); return; }
        if (evt.type === 'step') {
            var row = card.querySelector('.oc-agent-step[data-id="' + evt.id + '"]');
            if (!row) return;
            applyStatus(row, evt.status);
            if (evt.output != null) {
                var out = row.querySelector('.oc-agent-step-output');
                out.hidden = false;
                out.textContent = evt.output;
            }
            if (evt.durationMs != null) {
                var ms = row.querySelector('.oc-agent-ms');
                if (ms) ms.textContent = fmtMs(evt.durationMs);
            }
            row.classList.remove('is-running');
            this._scrollLoop(card);
            return;
        }
        if (evt.type === 'round_done') {
            var r = roundsEl.querySelector('.oc-loop-round[data-round="' + evt.index + '"]');
            if (r) {
                r.classList.remove('is-running');
                r.classList.add(evt.failed ? 'has-error' : 'is-done');
                var label = r.querySelector('.oc-round-ms');
                if (label) label.textContent = '用时 ' + fmtMs(evt.durationMs) + ' · 预计 ' + fmtMs(evt.estimatedMs);
            }
            return;
        }
        if (evt.type === 'answer') {
            var liveOnAnswer = card.querySelector('.oc-loop-live');
            if (liveOnAnswer) liveOnAnswer.hidden = true;
            if (answerEl && evt.text) {
                answerEl.hidden = false;
                answerEl.innerHTML = U.renderMarkdown(evt.text);
                if (opts.decorate) opts.decorate(answerEl, evt.text);
            }
            return;
        }
        if (evt.type === 'error') {
            if (statusEl) statusEl.textContent = '提示：' + (evt.message || '执行异常');
            return;
        }
        if (evt.type === 'done') {
            this._stopClock();
            this._restoreMeter();
            card.classList.remove('is-running');
            var clockElDone = card.querySelector('.oc-loop-clock');
            if (clockElDone) clockElDone.innerHTML = '总用时 <b>' + fmtMs(evt.durationMs) + '</b> · 共 <b>' + (evt.rounds || 0) + ' 轮</b>';
            var steps = [];
            U.qsa('.oc-agent-step', card).forEach(function (row) {
                steps.push({
                    id: row.getAttribute('data-id'),
                    title: (row.querySelector('.oc-agent-step-title') || {}).textContent || '',
                    status: row.getAttribute('data-status') || 'done',
                    output: (row.querySelector('.oc-agent-step-output') || {}).textContent || ''
                });
            });
            var failed = steps.filter(function (s) { return s.status === 'error'; }).length;
            var rep = card._report || {};
            var resultTag = evt.result === 'failed' ? '⚠ 已放弃（原因见回答）' :
                (evt.result === 'aborted' ? '■ 已停止' : ('✓ 完成 ' + (evt.rounds || 0) + ' 轮'));
            if (rep.status === 'partial') resultTag = '◐ 部分完成（' + (evt.rounds || 0) + ' 轮）';
            var extra = '';
            if (rep.blocked_at && rep.blocked_at.reason) {
                extra = ' · 卡在' + (rep.blocked_at.step || '某步') + '：' + rep.blocked_at.reason;
            }
            if (rep.escalations_used) extra += ' · 升级 ' + rep.escalations_used + ' 次';
            actionsEl.innerHTML = '<span class="oc-loop-done' + (evt.result === 'failed' ? ' is-failed' : '') + '">' +
                resultTag + ' · ' + steps.length + ' 步' + (failed ? ' · ' + failed + ' 步失败' : '') +
                ' · 用时 ' + fmtMs(evt.durationMs) + U.escapeHtml(extra) + '</span>';
            if (statusEl) statusEl.hidden = true;
            this._active = null;
            if (opts.onFinish) opts.onFinish(evt.text || '', steps, evt);
            return;
        }
    };

    AgentController.prototype._scrollLoop = function (card) {
        var body = U.$('ocMessages');
        if (body) {
            var nearBottom = (body.scrollHeight - body.scrollTop - body.clientHeight) < 200;
            if (nearBottom) body.scrollTop = body.scrollHeight;
        }
    };

    // ==================== 模板 ====================

    function stepHtml(step, i) {
        var type = step.type || 'exec';
        var ICONS = {
            exec: '⌘', tree: '▦', search: '⌕', read: '▤', readmany: '▤',
            sysinfo: '◉', conn: '⊞', conntest: '◈', sql: '▤', ssh: '▣',
            maven: '⬡', api: '◫', write: '✎', skip: '⊘'
        };
        var icon = ICONS[type] || '⌘';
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
