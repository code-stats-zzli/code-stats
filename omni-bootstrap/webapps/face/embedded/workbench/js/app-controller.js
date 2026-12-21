/* ============================================================
 * OmniCode · controllers/app-controller.js
 * 应用编排层：按顺序初始化所有控制器，加载初始数据，订阅全局事件。
 * 这里是唯一的"启动协调者"，各控制器互不感知。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function AppController() {}

    AppController.prototype.init = function () {
        // 1) 初始化各控制器（只绑定事件/DOM，不依赖数据）
        OC.controllers.mode.init();       // 模式协调器（先初始化，建立视图切换）
        OC.controllers.sidebar.init();
        OC.controllers.workspace.init();  // 服务器目录树选择器
        OC.controllers.chat.init();
        OC.controllers.composer.init();
        OC.controllers.agent.init();      // Agent 计划/执行 UI
        OC.controllers.inspector.init();
        OC.controllers.connector.init();
        OC.controllers.usage.init();      // Token 用量弹窗
        OC.controllers.ide.init();        // IDE 编辑与构建

        // 2) 全局事件：Toast
        bus.on(E.TOAST, function (p) { showToast(p && p.msg); });

        // 3) Bootstrap 成功后的编排
        bus.once(E.BOOTSTRAP_OK, function () {
            S.config.apply(store.get('config') || {});
            S.model.renderOptions();
            S.file.loadProjects();
            // 统一工具清单：从服务端拉取（与 system prompt 同源），失败则用本地兜底
            S.agent.tools().catch(function () {});
            // 连接器：默认读取数据库/SSH 配置，完成后立即渲染左栏连接树
            S.connector.loadAll().then(function () {
                OC.controllers.connector.renderConnTree();
                OC.controllers.agent.renderTargetSelect();
            });
            // 恢复工作区 + Agent 开关状态
            var ws = store.get('workspace');
            if (ws) bus.emit(E.WORKSPACE_CHANGED, ws);
            OC.controllers.composer.renderAgentState();
            OC.controllers.agent.renderTargetInfo();
            S.usage.refresh();
            U.setStatus('就绪', true);
        });

        // 4) 拉取初始数据
        U.setStatus('加载中…', true);
        S.session.bootstrap().catch(function (e) {
            U.setStatus('初始化失败', false);
            U.toast('初始化失败：' + (e.message || e));
        });
    };

    function showToast(msg) {
        if (!msg) return;
        var el = U.$('ocToast');
        el.textContent = msg;
        el.classList.add('is-show');
        clearTimeout(el._t);
        el._t = setTimeout(function () { el.classList.remove('is-show'); }, 2400);
    }

    OC.controllers.app = new AppController();
})(window.OC);
