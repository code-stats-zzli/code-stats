/* ============================================================
 * OmniCode · modules/mode/mode-controller.js
 * 模式协调控制器（功能单位）：chat / ide / connector 三模式切换。
 * 顶栏单个下拉（默认对话）。负责：中栏视图显隐、左栏内容切换
 * （功能面板 / 目录树 / 连接树）、右栏 pane 切换与折叠。
 * 只广播 MODE_CHANGED，不侵入其他模块业务。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus;

    var VIEWS = { chat: 'ocViewChat', ide: 'ocViewIde', connector: 'ocViewConnector' };
    // 右栏 pane：对话=上下文，开发=项目与构建，连接器=命令操作
    var PANES = { chat: 'ocPaneChat', ide: 'ocPaneIde', connector: 'ocPaneConnector' };
    // 左栏内容：对话=功能面板/目录树（tab），开发=目录树，连接器=连接树
    var SIDE = { chat: 'panel', ide: 'tree', connector: 'connector' };

    function ModeController() {}

    ModeController.prototype.init = function () {
        var self = this;

        // 顶栏 Tab（带图标）：对话 / 运行 / 连接
        U.qsa('#ocModeTabs .oc-mode-tab').forEach(function (tab) {
            tab.addEventListener('click', function () { self.switchTo(tab.dataset.mode); });
        });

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

        // 2) 左栏：功能面板 / 目录树 / 连接树
        var side = SIDE[mode];
        var panel = U.$('ocSidePanel'), tree = U.$('ocSideTree'), conn = U.$('ocSideConnector');
        var tabs = U.$('ocSideTabs');
        if (panel) panel.hidden = (side !== 'panel');
        if (tree) tree.hidden = (side !== 'tree');
        if (conn) conn.hidden = (side !== 'connector');
        if (tabs) tabs.hidden = (side === 'connector' || side === 'tree');
        // 开发模式隐藏 tabs（仅目录树）；对话模式显示 tabs 并交给 sidebar 决定当前视图
        if (tabs) {
            U.qsa('.oc-side-tab', tabs).forEach(function (t) {
                t.hidden = (side === 'tree');
            });
        }
        if (side === 'panel' && OC.controllers.sidebar && OC.controllers.sidebar.setSideView) {
            OC.controllers.sidebar.setSideView(store.get('chatSideView') || 'panel');
        }
        if (side === 'tree' && OC.controllers.sidebar && OC.controllers.sidebar.setSideView) {
            OC.controllers.sidebar.setSideView('tree');
        }
        if (U.$('ocSideLabel')) {
            U.$('ocSideLabel').textContent = (side === 'connector') ? '连接'
                : (side === 'tree' ? '项目' : '功能');
        }
        if (U.$('ocNewSession')) U.$('ocNewSession').hidden = (side === 'connector');

        // 3) 右栏：按模式选择 pane，三种模式都显示
        Object.keys(PANES).forEach(function (k) {
            var el = U.$(PANES[k]);
            if (el) el.hidden = (k !== mode);
        });
        var inspector = U.$('ocInspector');
        var toggleBtn = U.$('ocToggleInspector');
        if (inspector) inspector.hidden = false;
        if (toggleBtn) toggleBtn.hidden = false;
        // 未手动切换过时：对话默认折叠；开发/连接器默认展开（展示生命周期/命令）
        if (!store.get('_inspectorTouched')) {
            this.setInspector(mode !== 'chat');
        }

        // 4) Tab 选中态
        U.qsa('#ocModeTabs .oc-mode-tab').forEach(function (t) {
            var on = t.dataset.mode === mode;
            t.classList.toggle('is-active', on);
            t.setAttribute('aria-selected', on ? 'true' : 'false');
        });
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
