/* ============================================================
 * OmniCode · modules/mode/mode-controller.js
 * 模式协调控制器（功能单位）：chat / ide / connector 三模式切换。
 * 负责中栏视图显隐、右栏上下文 pane 联动、右栏折叠展开。
 * 不直接操作其他模块业务，仅通过事件广播 MODE_CHANGED。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus;

    var VIEWS = { chat: 'ocViewChat', ide: 'ocViewIde', connector: 'ocViewConnector' };
    var PANES = { chat: 'ocPaneChat', ide: 'ocPaneIde', connector: 'ocPaneConnector' };

    function ModeController() {}

    ModeController.prototype.init = function () {
        var self = this;

        // 模式切换按钮
        U.qsa('#ocModeSwitch .oc-mode-btn').forEach(function (btn) {
            btn.addEventListener('click', function () { self.switchTo(btn.dataset.mode); });
        });

        // 右栏折叠/展开
        U.$('ocToggleInspector').addEventListener('click', function () { self.toggleInspector(); });

        // 响应外部切换请求（如工作流动作跳 IDE、连接器选中跳连接器）
        bus.on(E.MODE_CHANGED, function (p) { if (p && p.fromBus) self._apply(p.mode); });
    };

    /** 切换到指定模式，并广播事件 */
    ModeController.prototype.switchTo = function (mode) {
        if (!VIEWS[mode]) return;
        this._apply(mode);
        bus.emit(E.MODE_CHANGED, { mode: mode });
    };

    /** 内部：应用模式到 DOM（视图 + pane + 按钮态） */
    ModeController.prototype._apply = function (mode) {
        store.set('mode', mode, true);

        // 中栏视图
        Object.keys(VIEWS).forEach(function (k) {
            var el = U.$(VIEWS[k]);
            if (el) el.hidden = (k !== mode);
        });
        // 右栏 pane
        Object.keys(PANES).forEach(function (k) {
            var el = U.$(PANES[k]);
            if (el) el.hidden = (k !== mode);
        });
        // 模式按钮态
        U.qsa('#ocModeSwitch .oc-mode-btn').forEach(function (b) {
            b.classList.toggle('is-active', b.dataset.mode === mode);
        });

        // 切换模式时自动展开右栏（各模式都有对应上下文面板）
        this.setInspector(true);
    };

    ModeController.prototype.setInspector = function (open) {
        store.set('inspectorOpen', open, true);
        var el = U.$('ocInspector');
        if (el) el.classList.toggle('is-collapsed', !open);
        var btn = U.$('ocToggleInspector');
        if (btn) btn.classList.toggle('is-active', open);
    };

    ModeController.prototype.toggleInspector = function () {
        this.setInspector(!store.get('inspectorOpen'));
    };

    OC.controllers.mode = new ModeController();
})(window.OC);
