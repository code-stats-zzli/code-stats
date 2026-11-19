/* ============================================================
 * OmniCode · modules/usage/usage-service.js
 * 用量领域数据访问：拉取 / 重置。数据只进 store，渲染交给 usage-controller。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store, E = OC.Events, bus = OC.bus;

    OC.services.usage = {
        refresh: function () {
            return http.get('/workbench/api/usage').then(function (d) {
                var u = d.usage || d.data || d;
                store.set('usage', u, true);
                bus.emit(E.USAGE_CHANGED, u);
                return u;
            });
        },
        reset: function () {
            return http.post('/workbench/api/usage/reset', {}).then(function (d) {
                var fresh = { totalRequests: 0, totalPromptChars: 0, totalReplyChars: 0,
                    totalDurationMs: 0, byModel: {}, recent: [] };
                store.set('usage', fresh, true);
                bus.emit(E.USAGE_CHANGED, fresh);
                return d;
            });
        }
    };
})(window.OC);
