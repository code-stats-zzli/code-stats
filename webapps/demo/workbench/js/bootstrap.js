/* ============================================================
 * omniCode · bootstrap.js
 * 应用入口：DOM 就绪后启动 AppController。
 * ============================================================ */
(function (OC) {
    'use strict';
    function start() {
        try {
            OC.controllers.app.init();
        } catch (e) {
            console.error('[omniCode] 启动失败:', e);
            var el = document.getElementById('ocToast');
            if (el) { el.textContent = '启动失败：' + (e.message || e); el.classList.add('is-show'); }
        }
    }
    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', start);
    } else {
        start();
    }
})(window.OC);
