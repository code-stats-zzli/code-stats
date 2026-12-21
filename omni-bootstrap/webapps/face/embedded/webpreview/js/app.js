/* 网页预览应用入口 */
(function (global) {
    'use strict';
    var WP = global.WP, U = WP.util;

    function bindToast() {
        WP.bus.on(WP.Events.TOAST, function (msg) {
            var t = U.$('wpToast');
            t.textContent = msg;
            t.hidden = false;
            clearTimeout(WP.store.get('toastTimer'));
            WP.store.set('toastTimer', setTimeout(function () { t.hidden = true; }, 3200));
        });
    }

    function init() {
        bindToast();
        WP.controllers.fold.init();
        WP.controllers.profile.init();
        WP.controllers.viewer.init();
    }
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
    else init();
})(window);
