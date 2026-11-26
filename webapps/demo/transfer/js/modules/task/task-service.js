/* 任务服务 */
(function (global) {
    'use strict';
    var TR = global.TR;
    TR.services.task = {
        download: function () { return TR.http.postJson('/download', {}); },
        upload: function () { return TR.http.postJson('/upload', {}); },
        jobs: function () { return TR.http.getJson('/jobs'); },
        confirm: function (id, approve) { return TR.http.postJson('/jobs/confirm', { id: id, approve: approve }); },
        resetState: function () { return TR.http.postJson('/state/reset', {}); }
    };
})(window);
