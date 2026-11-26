/* OfficeSuite 应用入口：能力发现 + 下拉装配 + tab 编排 */
(function (global) {
    'use strict';
    var OS = global.OS, U = OS.util;

    function fillSelect(el, items, allOption) {
        if (!el) return;
        el.innerHTML = '';
        if (allOption) {
            var o = document.createElement('option');
            o.value = '';
            o.textContent = allOption;
            el.appendChild(o);
        }
        items.forEach(function (it) {
            var value = typeof it === 'string' ? it : it.ext;
            var label = typeof it === 'string' ? it.toUpperCase() : (it.label + ' (' + it.ext + ')');
            var opt = document.createElement('option');
            opt.value = value;
            opt.textContent = label;
            el.appendChild(opt);
        });
    }

    function applyCapabilities(resp) {
        if (!resp || !resp.success) {
            U.$('osCapSummary').textContent = '能力加载失败';
            return;
        }
        var formats = resp.formats || [];
        OS.store.set('capabilities', formats);
        var exportable = formats.filter(function (f) { return f.export; });
        var parseable = formats.filter(function (f) { return f.parse; });
        OS.store.set('exportable', exportable);
        OS.store.set('parseable', parseable);

        fillSelect(U.$('osExportTarget'), exportable);
        fillSelect(U.$('osConvertTarget'), exportable);
        fillSelect(U.$('osParseSource'), parseable, '自动识别');
        fillSelect(U.$('osConvertSource'), parseable, '自动识别');
        U.$('osCapSummary').textContent = '支持 ' + exportable.length + ' 种生成 · ' +
            parseable.length + ' 种解析';
    }

    function bindTabs() {
        U.qsa('#osTabs .os-tab').forEach(function (tab) {
            tab.addEventListener('click', function () {
                var name = tab.getAttribute('data-os-tab');
                U.qsa('#osTabs .os-tab').forEach(function (t) { t.classList.toggle('active', t === tab); });
                U.qsa('.os-view').forEach(function (v) {
                    v.classList.toggle('active', v.id === 'osView' + name.charAt(0).toUpperCase() + name.slice(1));
                });
                OS.store.set('tab', name);
            });
        });
    }

    function bindToast() {
        OS.bus.on(OS.Events.TOAST, function (msg) {
            var toast = U.$('osToast');
            toast.textContent = msg;
            toast.hidden = false;
            clearTimeout(OS.store.get('toastTimer'));
            OS.store.set('toastTimer', setTimeout(function () { toast.hidden = true; }, 2600));
        });
    }

    function init() {
        bindTabs();
        bindToast();
        OS.controllers.export.init();
        OS.controllers.parse.init();
        OS.controllers.convert.init();
        OS.services.export.capabilities().then(applyCapabilities).catch(function (e) {
            U.$('osCapSummary').textContent = '能力加载异常：' + e.message;
        });
    }

    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
    else init();
})(window);
