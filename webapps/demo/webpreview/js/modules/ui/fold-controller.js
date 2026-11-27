/* 配置折叠控制器：整体配置区收起 / 展开 + 分组卡片折叠，状态本地持久化 */
(function (global) {
    'use strict';

    var KEY_FOLD = 'omni.webpreview.cfgFolded';
    var KEY_CARDS = 'omni.webpreview.cardFold';

    function readJSON(key, fallback) {
        try {
            var raw = global.localStorage.getItem(key);
            return raw ? JSON.parse(raw) : fallback;
        } catch (e) { return fallback; }
    }

    function writeJSON(key, value) {
        try { global.localStorage.setItem(key, JSON.stringify(value)); } catch (e) { /* 忽略 */ }
    }

    function init() {
        var app = document.querySelector('.wp-app');
        if (!app) return;

        var btn = document.getElementById('wpFoldCfgBtn');
        var cards = Array.prototype.slice.call(document.querySelectorAll('.wp-card'));

        // 整体配置区：收起后只保留浏览区
        function applyFold(folded) {
            app.classList.toggle('wp-cfg-folded', folded);
            if (btn) btn.textContent = folded ? '▣ 展开配置' : '◧ 收起配置';
        }
        applyFold(!!readJSON(KEY_FOLD, false));
        if (btn) {
            btn.addEventListener('click', function () {
                var next = !app.classList.contains('wp-cfg-folded');
                applyFold(next);
                writeJSON(KEY_FOLD, next);
            });
        }

        // 分组卡片：点击标题折叠该组，点击内部控件不折叠
        var states = readJSON(KEY_CARDS, {});
        cards.forEach(function (card, idx) {
            var head = card.querySelector('.wp-card-head');
            if (!head) return;
            var key = String(idx);
            function applyCard(fold) {
                card.classList.toggle('wp-card-fold', fold);
                states[key] = fold;
            }
            if (states[key]) applyCard(true);
            head.addEventListener('click', function (e) {
                if (e.target && e.target.closest && e.target.closest('button, input, label, a, select, textarea')) return;
                applyCard(!card.classList.contains('wp-card-fold'));
                writeJSON(KEY_CARDS, states);
            });
        });
    }

    global.WP = global.WP || {};
    global.WP.controllers = global.WP.controllers || {};
    global.WP.controllers.fold = { init: init };
})(window);
