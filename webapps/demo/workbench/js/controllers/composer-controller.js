/* ============================================================
 * omniCode · controllers/composer-controller.js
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
        U.$('ocInput').addEventListener('keydown', function (e) {
            if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); self.submit(); }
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

        // 连接器（转交 connector-controller 弹层）
        U.$('ocToolConnector').addEventListener('click', function () {
            bus.emit('connector:open');
        });

        // 上下文按钮：滚动右栏上下文面板
        U.$('ocToolContext').addEventListener('click', function () {
            var info = U.$('ocContextInfo');
            if (info) info.scrollIntoView({ behavior: 'smooth', block: 'center' });
        });

        // 模型下拉
        U.$('ocModelSelect').addEventListener('change', function () {
            S.model.syncFromSelect();
            S.config.save();
        });

        // chips / context 刷新
        bus.on(E.CHIPS_CHANGED, function () { self.renderChips(); });
        bus.on(E.CONTEXT_CHANGED, function () { self.renderContext(); });
        bus.on(E.BOOTSTRAP_OK, function () { self.renderChips(); self.renderContext(); });
    };

    ComposerController.prototype.submit = function () {
        var input = U.$('ocInput');
        var text = input.value.trim();
        if (!text) return;
        if (store.get('sending')) { U.toast('正在生成，请稍候…'); return; }
        input.value = '';
        input.focus();
        bus.emit(E.SEND_REQUEST, { text: text });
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
        U.toast('执行权限已切换：' + (OC.Const.PERMISSION_LABEL[perm] || perm));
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
            return '<span class="oc-chip">⌘ ' + U.escapeHtml(a.name) +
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
        var connCount = ((store.get('connectors') || {}).database || []).length +
            ((store.get('connectors') || {}).ssh || []).length;
        if (U.$('ocConnectorBadge')) {
            U.$('ocConnectorBadge').hidden = connCount === 0;
            U.$('ocConnectorBadge').textContent = connCount;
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
