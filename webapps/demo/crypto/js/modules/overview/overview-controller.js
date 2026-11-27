/* 概览控制器：算法示例卡片 */
(function (global) {
    'use strict';
    var CY = global.CY, U = CY.util;

    function renderGroups(groups) {
        var box = U.$('cyOverviewGroups');
        var target = { hash: 'hash', symmetric: 'symmetric', asymmetric: 'asymmetric',
                       encode: 'encode', sm4: 'sm4' };
        box.innerHTML = (groups || []).map(function (g) {
            var items = (g.items || []).map(function (it) {
                return '<span class="cy-tag">' + U.esc(it) + '</span>';
            }).join('');
            var t = target[g.key] ? '<button class="cy-goto" data-goto="' + g.key + '">进入工具 →</button>' : '';
            return '<div class="cy-group-card"><h4>' + U.esc(g.name) + '</h4>' +
                '<p>' + U.esc(g.desc) + '</p><div>' + items + '</div>' +
                '<div class="cy-example">' + U.esc(g.example || '') + '</div>' + t + '</div>';
        }).join('') || '<div class="cy-card">暂无示例</div>';
        U.qsa('#cyOverviewGroups [data-goto]').forEach(function (btn) {
            btn.onclick = function () { CY.controllers.app.show(btn.getAttribute('data-goto')); };
        });
    }

    CY.controllers.overview = {
        init: function () {
            CY.bus.on(CY.Events.DEFAULTS, function () {
                var groups = CY.store.get('groups');
                if (groups) renderGroups(groups);
            });
            if (CY.store.get('groups')) renderGroups(CY.store.get('groups'));
        }
    };
})(window);
