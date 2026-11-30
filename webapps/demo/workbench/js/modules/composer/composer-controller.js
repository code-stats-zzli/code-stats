/* ============================================================
 * OmniCode · controllers/composer-controller.js
 * 负责：输入框发送、选文件弹层、权限菜单、附件 chips、上下文数字。
 * 唯一的发送入口 —— 通过 SEND_REQUEST 事件交给 chat-controller。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function ComposerController() {}

    ComposerController.prototype.init = function () {
        var self = this;

        // 发送
        U.$('ocSend').addEventListener('click', function () { self.submit(); });
        var stopBtn = U.$('ocStop');
        if (stopBtn) stopBtn.addEventListener('click', function () { bus.emit(E.STOP_REQUEST, {}); });
        U.$('ocInput').addEventListener('keydown', function (e) {
            if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault();
                if (store.get('sending')) bus.emit(E.STOP_REQUEST, {});
                else self.submit();
            }
        });

        // 选文件
        U.$('ocToolFile').addEventListener('click', function () { self.openFileOverlay(); });
        this._bindFileOverlay();

        // 权限菜单
        U.$('ocToolPermission').addEventListener('click', function (e) {
            e.stopPropagation();
            self.togglePermissionMenu();
        });
        U.qsa('#ocPermissionMenu button').forEach(function (btn) {
            btn.addEventListener('click', function () { self.setPermission(btn.dataset.perm); });
        });
        document.addEventListener('click', function () { U.$('ocPermissionMenu').hidden = true; });

        // 上下文按钮：切回对话模式并展开右栏，定位到上下文面板
        U.$('ocToolContext').addEventListener('click', function () {
            bus.emit(E.MODE_CHANGED, { mode:'chat', fromBus: true });
            OC.controllers.mode.setInspector(true);
            setTimeout(function () {
                var info = U.$('ocContextInfo');
                if (info) info.scrollIntoView({ behavior:'smooth', block: 'center' });
            }, 60);
        });

        // 模型下拉
        U.$('ocModelSelect').addEventListener('change', function () {
            S.model.syncFromSelect();
            S.config.save();
        });

        // Agent 开关（默认开启：无匹配步骤时自动回退为普通对话）
        var agentBtn = U.$('ocToolAgent');
        if (agentBtn) {
            this.renderAgentState();
            agentBtn.addEventListener('click', function () { self.toggleAgent(); });
        }

        // chips / context 刷新
        bus.on(E.CHIPS_CHANGED, function () { self.renderChips(); });
        bus.on(E.CONTEXT_CHANGED, function () { self.renderContext(); });
        bus.on(E.BOOTSTRAP_OK, function () { self.renderChips(); self.renderContext(); self.renderAgentState(); });

        // 工具条单行自适应：宽度不足时逐级收成图标
        this._bindResponsive();
    };

    /**
     * 按输入框实际宽度切换紧凑档位，保证底部功能区永远单行。
     * 用 ResizeObserver 而不是媒体查询：本页常被首页以 iframe 嵌入，
     * 视口宽度与输入框可用宽度并不一致。
     */
    ComposerController.prototype._bindResponsive = function () {
        var box = document.querySelector('.oc-composer-box');
        if (!box) return;

        function apply(width) {
            // 720 是「四个按钮 + 模型框 + 发送」单行的临界宽度，留 30px 余量
            box.classList.toggle('is-compact', width > 0 && width < 750);
            box.classList.toggle('is-tight', width > 0 && width < 560);
            box.classList.toggle('is-mini', width > 0 && width < 470);
        }

        apply(box.clientWidth || box.getBoundingClientRect().width || 0);

        if (typeof ResizeObserver === 'function') {
            if (this._composerRO) this._composerRO.disconnect();
            this._composerRO = new ResizeObserver(function (entries) {
                for (var i = 0; i < entries.length; i++) {
                    apply(entries[i].contentRect.width || box.clientWidth);
                }
            });
            this._composerRO.observe(box);
        } else {
            window.addEventListener('resize', function () { apply(box.clientWidth); });
        }
    };

    /** Agent 开关状态回显 */
    ComposerController.prototype.renderAgentState = function () {
        var on = store.get('agentOn') !== false;
        var btn = U.$('ocToolAgent');
        var label = U.$('ocAgentLabel');
        if (btn) btn.classList.toggle('is-on', on);
        if (label) label.textContent = on ? 'Agent · 开' : 'Agent · 关';
    };

    ComposerController.prototype.toggleAgent = function () {
        var on = store.get('agentOn') === false;   // 取反
        store.set('agentOn', on, true);
        this.renderAgentState();
        S.config.save();
        U.toast(on ? 'Agent 已开启：自动规划并执行命令' : 'Agent 已关闭：仅对话');
    };

    ComposerController.prototype.submit = function () {
        var input = U.$('ocInput');
        var text = input.value.trim();
        if (!text) return;
        if (store.get('sending')) { U.toast('正在生成，请稍候…'); return; }
        input.value = '';
        input.focus();
        bus.emit(E.SEND_REQUEST, { text:text });
    };

    /** 供工作流动作调用：把文本写入输入框并聚焦（不直接发送） */
    ComposerController.prototype.fillInput = function (text) {
        var input = U.$('ocInput');
        input.value = text;
        input.focus();
        input.scrollTop = 0;
    };

    ComposerController.prototype.setPermission = function (perm) {
        store.set('permission', perm, true);
        if (U.$('ocPermissionLabel')) {
            U.$('ocPermissionLabel').textContent = OC.Const.PERMISSION_LABEL[perm] || '权限:默认';
        }
        U.qsa('#ocPermissionMenu button').forEach(function (b) {
            b.classList.toggle('active', b.dataset.perm === perm);
        });
        U.$('ocPermissionMenu').hidden = true;
        S.config.save();
        var hint = perm === 'auto'
            ? '：允许写入代码文件到项目目录'
            : (perm === 'readonly' ? '：仅查询与读文件，不会写入磁盘' : '：命令需确认，代码不会自动落盘');
        U.toast('执行权限已切换：' + (OC.Const.PERMISSION_LABEL[perm] || perm) + hint);
    };

    ComposerController.prototype.togglePermissionMenu = function () {
        var menu = U.$('ocPermissionMenu');
        if (!menu.hidden) { menu.hidden = true; return; }
        var rect = U.$('ocToolPermission').getBoundingClientRect();
        menu.hidden = false;
        menu.style.left = rect.left + 'px';
        menu.style.top = (rect.top - menu.offsetHeight - 8) + 'px';
    };

    ComposerController.prototype.renderChips = function () {
        var el = U.$('ocChips');
        var attachments = store.get('attachments') || [];
        el.hidden = !attachments.length;
        el.innerHTML = attachments.map(function (a, i) {
            var name = (a.name || '').split('/').pop();
            var title = a.note || name;
            var truncated = (a.note || '').indexOf('已截断') > 0 || String(a.content || '').indexOf('(已截断)') > 0;
            return '<span class="oc-chip' + (truncated ? ' is-truncated' : '') + '" title="' + U.escapeHtml(title) + '">⌘ ' +
                U.escapeHtml(name) +
                (a.note ? ' <em class="oc-chip-meta">' + U.escapeHtml(a.note.replace(name, '').trim()) + '</em>' : '') +
                ' <span class="oc-chip-x" data-i="' + i + '">✕</span></span>';
        }).join('');
        U.qsa('.oc-chip-x', el).forEach(function (x) {
            x.addEventListener('click', function () { S.file.detach(parseInt(x.getAttribute('data-i'), 10)); });
        });
    };

    ComposerController.prototype.renderContext = function () {
        var msgs = store.get('messages') || [];
        var chars = msgs.reduce(function (a, m) { return a + (m.content || '').length; }, 0);
        var att = (store.get('attachments') || []).length;
        if (U.$('ocContextLabel')) U.$('ocContextLabel').textContent = '上下文 ' + (msgs.length + att);
        if (U.$('ocContextInfo')) {
            U.$('ocContextInfo').innerHTML =
                '会话消息：<b>' + msgs.length + '</b> 条<br>' +
                '上下文字符：<b>' + chars + '</b><br>' +
                '附加文件：<b>' + att + '</b> 个<br>' +
                '工作流：<b>本地编排</b>';
        }
    };

    // ---- 选文件弹层 ----
    ComposerController.prototype.openFileOverlay = function () {
        var ov = U.$('ocFileOverlay');
        ov.hidden = false;
        U.$('ocFileSearch').value = '';
        this._renderPicker('');
        U.$('ocFileSearch').focus();
    };

    ComposerController.prototype._renderPicker = function (keyword) {
        var list = S.file.candidatePaths().filter(function (p) {
            return !keyword || p.toLowerCase().indexOf(keyword.toLowerCase()) >= 0;
        });
        var picker = U.$('ocFilePicker');
        var self = this;
        picker.innerHTML = list.length
            ? list.map(function (p) {
                return '<div class="oc-pick-item" data-path="' + U.escapeHtml(p) + '">⌘ ' + U.escapeHtml(p) + '</div>';
            }).join('')
            : '<div class="oc-empty">无匹配文件，可输入完整路径后回车</div>';
        U.qsa('.oc-pick-item', picker).forEach(function (item) {
            item.addEventListener('click', function () { self._attach(item.getAttribute('data-path')); });
        });
    };

    ComposerController.prototype._attach = function (path) {
        var self = this;
        S.file.attach(path).then(function () {
            U.$('ocFileOverlay').hidden = true;
            U.toast('已加入上下文：' + path);
        });
    };

    ComposerController.prototype._bindFileOverlay = function () {
        var self = this;
        U.qsa('[data-close="ocFileOverlay"]').forEach(function (b) {
            b.addEventListener('click', function () { U.$('ocFileOverlay').hidden = true; });
        });
        U.$('ocFileOverlay').addEventListener('click', function (e) {
            if (e.target === U.$('ocFileOverlay')) U.$('ocFileOverlay').hidden = true;
        });
        U.$('ocFileSearch').addEventListener('input', function () { self._renderPicker(this.value.trim()); });
        U.$('ocFileSearch').addEventListener('keydown', function (e) {
            if (e.key === 'Enter' && this.value.trim()) self._attach(this.value.trim());
        });
    };

    OC.controllers.composer = new ComposerController();
})(window.OC);
