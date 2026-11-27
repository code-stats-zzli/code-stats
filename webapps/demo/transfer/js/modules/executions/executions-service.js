/* 执行实例服务 */
(function (global) {
    'use strict';
    var TR = global.TR;
    TR.services.executions = {
        list: function () { return TR.http.getJson('/executions'); },
        status: function () { return TR.http.getJson('/schedule/status'); },
        confirm: function (id, approve) { return TR.http.postJson('/executions/confirm', { id: id, approve: approve }); },
        stop: function (id) { return TR.http.postJson('/executions/stop', { id: id }); },
        retry: function (id) { return TR.http.postJson('/executions/retry', { id: id }); },
        resetState: function () { return TR.http.postJson('/executions/reset-state', {}); }
    };
})(window);
