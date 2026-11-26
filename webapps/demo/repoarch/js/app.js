/* RepoArch · js/app.js
 * 应用编排：按依赖顺序初始化各功能控制器，绑定右栏 tab 切换。
 */
(function (RA) {
    'use strict';
    function App() {}

    App.prototype.init = function () {
        RA.controllers.config.init();
        RA.controllers.scan.init();
        RA.controllers.graph.init();
        RA.controllers.export.init();
        this._bindInspectorTabs();
    };

    App.prototype._bindInspectorTabs = function () {
        var tabs = document.querySelectorAll('#raInspectorTabs .ra-tab');
        var panes = { rank: 'raPaneRank', detail: 'raPaneDetail', export: 'raPaneExport' };
        Array.prototype.forEach.call(tabs, function (tab) {
            tab.addEventListener('click', function () {
                var view = tab.getAttribute('data-view');
                Array.prototype.forEach.call(tabs, function (t) {
                    t.classList.toggle('is-active', t === tab);
                });
                Object.keys(panes).forEach(function (k) {
                    document.getElementById(panes[k]).hidden = (k !== view);
                });
                RA.store.inspectorView = view;
            });
        });
    };

    function start() {
        try { new App().init(); }
        catch (e) {
            RA.util.setStatus('启动失败', 'error');
            RA.util.toast('启动失败：' + e.message);
            console.error(e);
        }
    }

    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
    else start();
})(window.RA);
