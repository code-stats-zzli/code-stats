/* 加解密工具入口 */
(function (global) {
    'use strict';
    var CY = global.CY, U = CY.util;

    CY.controllers.app = {
        show:function (view) {
            U.qsa('#cyNav .cy-nav-item').forEach(function (b) {
                b.classList.toggle('active', b.getAttribute('data-view') === view);
            });
            U.qsa('.cy-view').forEach(function (v) {
                v.classList.toggle('active', v.id === ('cyView' + view.charAt(0).toUpperCase() + view.slice(1)));
            });
            if (view === 'keys' && CY.controllers.keys.load) CY.controllers.keys.load();
        },
        init:function () {
            // 导航
            U.qsa('#cyNav .cy-nav-item').forEach(function (b) {
                b.onclick = function () { CY.controllers.app.show(b.getAttribute('data-view')); };
            });
            // 复制按钮
            U.qsa('[data-copy]').forEach(function (b) {
                b.onclick = function () {
                    var id = b.getAttribute('data-copy');
                    U.copy(U.raw(id));
                };
            });
            // toast（轻量，不引依赖）
            var toastEl = document.createElement('div');
            toastEl.className = 'cy-toast';
            toastEl.style.cssText = 'position:fixed;right:18px;bottom:18px;background:var(--ui-bg);color:#fff;' +
                'padding:9px 16px;border-radius:8px;font-size:12px;z-index:9999;display:none;max-width:420px;';
            document.body.appendChild(toastEl);
            var toastTimer = null;
            CY.bus.on(CY.Events.TOAST, function (msg) {
                if (!msg) return;
                toastEl.textContent = msg;
                toastEl.style.display = 'block';
                clearTimeout(toastTimer);
                toastTimer = setTimeout(function () { toastEl.style.display = 'none'; }, 2600);
            });
            CY.bus.on(CY.Events.STATUS, function (msg) { U.setStatus(msg); });
            CY.bus.on(CY.Events.DEFAULTS, function (d) {
                U.set('cySideKeyPath', d.systemKeyPath || '-');
                // 概览卡片过来前先填默认值
                if (d.defaultSm4KeyHex) U.$('cySymKey').value = d.defaultSm4KeyHex;
                if (d.defaultIvHex) U.$('cySymIv').value = d.defaultIvHex;
            });

            // 各模块初始化
            ['overview', 'hash', 'symmetric', 'asymmetric', 'encode', 'sm4', 'db', 'keys', 'app'].forEach(function (m) {
                if (CY.controllers[m] && CY.controllers[m].init && m !== 'app') {
                    try { CY.controllers[m].init(); } catch (e) { console.error('[CY init]', m, e); }
                }
            });

            CY.store.init();
            CY.controllers.app.show('overview');
        }
    };

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', CY.controllers.app.init);
    } else {
        CY.controllers.app.init();
    }
})(window);
