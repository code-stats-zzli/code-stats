/* 导出功能：数据访问层 */
(function (global) {
    'use strict';
    var OS = global.OS;

    OS.services.export = {
        capabilities: function () { return OS.http.getJson('/capabilities'); },
        exportDoc: function (payload) { return OS.http.postJson('/export', payload); },
        downloadUrl: function (resp) {
            return resp && resp.downloadUrl ? window.apiUrl(resp.downloadUrl) : null;
        }
    };
})(window);
