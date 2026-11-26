/* 下载管理入口：tab 编排 + toast + 初始化 */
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
                if (view === 'jobs') TR.controllers.task.loadJobs();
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
        TR.controllers.task.init();
        TR.controllers.config.load().then(function () {
            return TR.controllers.files.load();
        });
    }

    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
    else init();
})(window);
