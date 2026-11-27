/* 预览中心：左侧子 tab 切换，iframe 懒加载并保留状态 */
(function () {
    'use strict';

    var STORE_KEY = 'omni.previewHub.view';
    var VIEWS = {
        file: {
            title: '文件预览',
            desc: '按目录浏览文档，统一转换为 HTML 后在右侧预览',
            src: '../officesuite/preview.html'
        },
        web: {
            title: '网页预览',
            desc: '嵌套访问 · 伪造来源 IP · 目标地址替换 · 资源全代理',
            src: '../webpreview/index.html'
        }
    };

    var tabs = Array.prototype.slice.call(document.querySelectorAll('.ph-rail-tab'));
    var frames = Array.prototype.slice.call(document.querySelectorAll('.ph-frame'));
    var titleEl = document.getElementById('phTitle');
    var descEl = document.getElementById('phDesc');
    var openBtn = document.getElementById('phOpenBtn');
    var active = null;

    function hashView() {
        var h = (window.location.hash || '').replace(/^#\/?/, '');
        return VIEWS[h] ? h : null;
    }

    function savedView() {
        try {
            var v = window.localStorage.getItem(STORE_KEY);
            if (VIEWS[v]) return v;
        } catch (e) { /* localStorage 不可用时忽略 */ }
        return 'file';
    }

    function switchView(view, updateHash) {
        if (!VIEWS[view] || view === active) return;
        active = view;

        tabs.forEach(function (btn) {
            btn.classList.toggle('active', btn.getAttribute('data-view') === view);
        });
        frames.forEach(function (frame) {
            var on = frame.getAttribute('data-view') === view;
            frame.classList.toggle('active', on);
            if (on && !frame.getAttribute('data-loaded')) {
                frame.src = VIEWS[view].src;
                frame.setAttribute('data-loaded', '1');
            }
        });

        if (titleEl) titleEl.textContent = VIEWS[view].title;
        if (descEl) descEl.textContent = VIEWS[view].desc;

        try { window.localStorage.setItem(STORE_KEY, view); } catch (e) { /* 忽略 */ }
        if (updateHash && window.location.hash !== '#' + view) {
            window.history.replaceState(null, '', '#' + view);
        }
    }

    tabs.forEach(function (btn) {
        btn.addEventListener('click', function () {
            switchView(btn.getAttribute('data-view'), true);
        });
    });

    window.addEventListener('hashchange', function () {
        var v = hashView();
        if (v) switchView(v, false);
    });

    if (openBtn) {
        openBtn.addEventListener('click', function () {
            if (active) window.open(VIEWS[active].src, '_blank');
        });
    }

    switchView(hashView() || savedView(), false);

    window.PreviewHub = {
        switch: switchView,
        getView: function () { return active; }
    };
})();
