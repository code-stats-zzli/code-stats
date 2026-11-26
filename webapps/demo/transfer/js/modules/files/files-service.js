/* 文件清单服务 */
(function (global) {
    'use strict';
    var TR = global.TR;
    TR.services.files = {
        load: function () { return TR.http.getJson('/files'); }
    };
})(window);
