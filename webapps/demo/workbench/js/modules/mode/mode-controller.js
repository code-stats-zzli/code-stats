/* ============================================================
 * OmniCode · modules/mode/mode-controller.js
 * 模式协调控制器（功能单位）：chat / ide / connector 三模式切换。
 * 顶栏单个下拉（默认对话）。负责：中栏视图显隐、左栏内容切换
 * （工作区 / 连接树）、右栏显隐与折叠（连接器隐藏右栏，对话默认折叠）。
 * 只广播 MODE_CHANGED，不侵入其他模块业务。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus;

    var VIEWS = { chat: 'ocViewChat', ide: 'ocViewIde', connector: 'ocViewConnector' };
    // 右栏 pane：对话=上下文，开发=Maven 生命周期，连接器=无
    var PANES = { chat: 'ocPaneChat', ide: 'ocPaneIde', connector: null };
    // 左栏内容：对话/开发=工作区，连接器=连接树
    var SIDE = { chat: 'workspace', ide: 'workspace', connector: 'connector' };

    function ModeController() {}

    ModeController.prototype.init = function () {
        var self = this;

        var sel = U.$('ocModeSelect');
        if (sel) sel.addEventListener('change', function () { self.switchTo(sel.value); });

        var toggle = U.$('ocToggleInspector');
        if (toggle) toggle.addEventListener('click', function () { self.toggleInspector(); });

        // 外部切换请求（命令写入输入框后回对话、文件双击进 IDE 等）
        bus.on(E.MODE_CHANGED, function (p) { if (p && p.fromBus) self._apply(p.mode); });
    };

    /** 切换到指定模式并广播 */
    ModeController.prototype.switchTo = function (mode) {
        if (!VIEWS[mode]) return;
        this._apply(mode);
        bus.emit(E.MODE_CHANGED, { mode: mode });
    };

    /** 内部：应用模式到 DOM */
    ModeController.prototype._apply = function (mode) {
        store.set('mode', mode, true);

        // 1) 中栏视图
        Object.keys(VIEWS).forEach(function (k) {
            var el = U.$(VIEWS[k]);
            if (el) el.hidden = (k !== mode);
        });

        // 2) 左栏内容：工作区 / 连接树 + 标题区按钮
        var side = SIDE[mode];
        var ws = U.$('ocSideWorkspace'), conn = U.$('ocSideConnector');
        if (ws) ws.hidden = (side !== 'workspace');
        if (conn) conn.hidden = (side !== 'connector');
        if (U.$('ocSideLabel')) U.$('ocSideLabel').textContent = (side === 'connector') ? '连接' : '工作区';
        if (U.$('ocNewSession')) U.$('ocNewSession').hidden = (side === 'connector');

        // 3) 右栏：按模式选择 pane；连接器整体隐藏
        var pane = PANES[mode];
        Object.keys(PANES).forEach(function (k) {
            var el = PANES[k] ? U.$(PANES[k]) : null;
            if (el) el.hidden = (k !== mode);
        });
        var inspector = U.$('ocInspector');
        var toggleBtn = U.$('ocToggleInspector');
        if (mode === 'connector') {
            // 连接器模式：隐藏右栏与切换按钮
            if (inspector) { inspector.hidden = true; }
            if (toggleBtn) toggleBtn.hidden = true;
        } else {
            if (inspector) inspector.hidden = false;
            if (toggleBtn) toggleBtn.hidden = false;
            // 未手动切换过时：对话默认折叠、开发默认展开（展示 Maven 生命周期）
            if (!store.get('_inspectorTouched')) {
                this.setInspector(mode !== 'chat');
            }
        }

        // 4) 下拉选中态
        var sel = U.$('ocModeSelect');
        if (sel) sel.value = mode;
    };

    ModeController.prototype.setInspector = function (open) {
        store.set('inspectorOpen', open, true);
        var el = U.$('ocInspector');
        if (el) el.classList.toggle('is-collapsed', !open);
        var btn = U.$('ocToggleInspector');
        if (btn) btn.classList.toggle('is-active', open);
    };

    ModeController.prototype.toggleInspector = function () {
        store.set('_inspectorTouched', true, true);
        this.setInspector(!store.get('inspectorOpen'));
    };

    OC.controllers.mode = new ModeController();
})(window.OC);
