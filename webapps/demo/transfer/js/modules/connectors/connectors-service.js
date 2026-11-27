/* Web 连接器服务 */
(function (global) {
    'use strict';
    var TR = global.TR;
    TR.services.connectors = {
        list: function () { return TR.http.getJson('/connectors'); },
        save: function (c) { return TR.http.postJson('/connectors/save', c); },
        remove: function (id) { return TR.http.postJson('/connectors/delete', { id: id }); },
        test: function (c) { return TR.http.postJson('/connectors/test', c); }
    };
})(window);
