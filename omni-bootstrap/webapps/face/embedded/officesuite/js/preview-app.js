/* 预览页入口：初始化控制器 + toast */
(function (global) {
    'use strict';
    var OS = global.OS, U = OS.util;

    function bindToast() {
        OS.bus.on(OS.Events.TOAST, function (msg) {
            var toast = U.$('pvToast');
            toast.textContent = msg;
            toast.hidden = false;
            clearTimeout(OS.store.get('toastTimer'));
            OS.store.set('toastTimer', setTimeout(function () { toast.hidden = true; }, 2800));
        });
    }

    function init() {
        bindToast();
        OS.controllers.preview.init();
    }

    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
    else init();
})(window);
