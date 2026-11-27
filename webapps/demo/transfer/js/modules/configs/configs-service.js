/* 配置管理服务 */
(function (global) {
    'use strict';
    var TR = global.TR;
    TR.services.configs = {
        list: function () { return TR.http.getJson('/configs'); },
        save: function (c) { return TR.http.postJson('/configs/save', c); },
        remove: function (id) { return TR.http.postJson('/configs/delete', { id: id }); },
        duplicate: function (id) { return TR.http.postJson('/configs/duplicate', { id: id }); },
        importJson: function (json) { return TR.http.postJson('/configs/import', { json: json }); },
        export: function (id, all) { return TR.http.getJson('/configs/export?id=' + encodeURIComponent(id || '') + '&all=' + (all ? 'true' : 'false')); }
    };
})(window);
