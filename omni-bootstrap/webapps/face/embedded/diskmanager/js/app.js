/* 磁盘管理应用入口：tab 编排 + toast */
(function (global) {
    'use strict';
    var DM = global.DM, U = DM.util;

    function bindTabs() {
        U.qsa('#dmTabs .dm-tab').forEach(function (tab) {
            tab.addEventListener('click', function () {
                var view = tab.getAttribute('data-view');
                U.qsa('#dmTabs .dm-tab').forEach(function (t) { t.classList.toggle('active', t === tab); });
                U.qsa('.dm-view').forEach(function (v) {
                    v.classList.toggle('active', v.id === 'dmView' + view.charAt(0).toUpperCase() + view.slice(1));
                });
                DM.store.set('view', view);
                if (view === 'trash' && DM.controllers.operate.loadTrash) DM.controllers.operate.loadTrash();
            });
        });
    }

    function bindToast() {
        DM.bus.on(DM.Events.TOAST, function (msg) {
            var toast = U.$('dmToast');
            toast.textContent = msg;
            toast.hidden = false;
            clearTimeout(DM.store.get('toastTimer'));
            DM.store.set('toastTimer', setTimeout(function () { toast.hidden = true; }, 3000));
        });
    }

    function init() {
        bindTabs();
        bindToast();
        DM.controllers.disk.init();
        DM.controllers.search.init();
        DM.controllers.scan.init();
        DM.controllers.operate.init();
    }

    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
    else init();
})(window);
