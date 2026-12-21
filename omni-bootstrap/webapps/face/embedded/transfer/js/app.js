/* 下载管理入口：tab 编排 + toast + 初始化 + 自动刷新 */
(function (global) {
    'use strict';
    var TR = global.TR, U = TR.util;

    function bindTabs() {
        U.qsa('#trTabs .tr-tab').forEach(function (tab) {
            tab.addEventListener('click', function () {
                var view = tab.getAttribute('data-view');
                U.qsa('#trTabs .tr-tab').forEach(function (t) { t.classList.toggle('active', t === tab); });
                U.qsa('.tr-view').forEach(function (v) {
                    v.classList.toggle('active', v.id === 'trView' + view.charAt(0).toUpperCase() + view.slice(1));
                });
                TR.store.set('view', view);
                if (view === 'files') TR.controllers.files.load();
                if (view === 'configs') TR.controllers.configs.load();
                if (view === 'tasks') TR.controllers.tasks.load();
                if (view === 'connectors') TR.controllers.connectors.load();
                if (view === 'executions') TR.controllers.executions.load();
                // 切到下载配置时刷新页面 API 目录，确保看到网站分析/页面分析的最新结果
                if (view === 'download' && TR.controllers.pageCatalog) TR.controllers.pageCatalog.reload();
            });
        });
    }

    function bindToast() {
        TR.bus.on(TR.Events.TOAST, function (msg) {
            var toast = U.$('trToast');
            toast.textContent = msg;
            toast.hidden = false;
            clearTimeout(TR.store.get('toastTimer'));
            TR.store.set('toastTimer', setTimeout(function () { toast.hidden = true; }, 3200));
        });
    }

    function init() {
        bindTabs();
        bindToast();

        TR.controllers.config.init();
        TR.controllers.files.init();
        TR.controllers.connectors.init();
        TR.controllers.configs.init();
        TR.controllers.tasks.init();
        TR.controllers.executions.init();
        TR.controllers.importReq.init();
        if (TR.controllers.pageCatalog) TR.controllers.pageCatalog.init();

        // 顺序：连接器 → 配置（含元数据/当前配置） → 任务 → 执行 → 文件
        TR.controllers.connectors.load()
            .then(function () { return TR.controllers.configs.load(); })
            .then(function () {
                TR.controllers.config.load();
                return TR.controllers.tasks.load();
            })
            .then(function () { return TR.controllers.executions.load(); })
            .then(function () { return TR.controllers.files.load(); });

        // 执行中每 3 秒刷新执行记录与任务状态
        setInterval(function () {
            var view = TR.store.get('view');
            if (view === 'executions') TR.controllers.executions.load();
            if (view === 'tasks') TR.controllers.tasks.load();
        }, 3000);
    }

    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
    else init();
})(window);
