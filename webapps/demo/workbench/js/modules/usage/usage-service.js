/* ============================================================
 * omniCode · services/usage-service.js
 * 用量领域：拉取 / 渲染 / 重置统计。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store, U = OC.util, E = OC.Events;

    OC.services.usage = {
        refresh: function () {
            return http.get('/workbench/api/usage').then(function (d) {
                if (d.usage) {
                    store.set('usage', d.usage, true);
                    render(d.usage);
                }
                return d;
            });
        },
        reset: function () {
            return http.post('/workbench/api/usage/reset', {}).then(function (d) {
                var fresh = { totalRequests: 0, totalPromptChars: 0, totalReplyChars: 0, totalDurationMs: 0 };
                store.set('usage', fresh, true);
                render(fresh);
                return d;
            });
        }
    };

    function render(u) {
        u = u || {};
        var req = u.totalRequests || 0;
        var tok = Math.round(((u.totalPromptChars || 0) + (u.totalReplyChars || 0)) / 2.5);
        if (U.$('ocUsageReq')) U.$('ocUsageReq').textContent = req;
        if (U.$('ocUsageTok')) U.$('ocUsageTok').textContent = tok > 1000 ? (tok / 1000).toFixed(1) + 'k' : tok;
        if (U.$('ocUsageMs')) U.$('ocUsageMs').textContent = u.totalDurationMs || 0;
        if (U.$('ocUsageBar')) U.$('ocUsageBar').style.width = Math.min(100, req * 5) + '%';
    }

    OC.bus.on(E.BOOTSTRAP_OK, function () {
        render(store.get('usage'));
    });
})(window.OC);
