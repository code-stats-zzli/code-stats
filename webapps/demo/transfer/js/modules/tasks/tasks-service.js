/* 任务管理服务 */
(function (global) {
    'use strict';
    var TR = global.TR;
    TR.services.tasks = {
        list: function () { return TR.http.getJson('/tasks'); },
        save: function (t) { return TR.http.postJson('/tasks/save', t); },
        remove: function (id) { return TR.http.postJson('/tasks/delete', { id: id }); },
        submit: function (ids, action) { return TR.http.postJson('/tasks/submit', { ids: ids, action: action || 'AUTO', trigger: 'MANUAL' }); }
    };
})(window);
