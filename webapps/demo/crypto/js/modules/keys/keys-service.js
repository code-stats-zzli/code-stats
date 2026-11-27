/* 密钥管理服务 */
(function (global) {
    'use strict';
    var CY = global.CY;
    CY.services.keys = {
        list: function () { return CY.http.getJson('/keys'); },
        gen: function (body) { return CY.http.postJson('/keys/generate', body); },
        activate: function (body) { return CY.http.postJson('/keys/activate', body); },
        full: function (body) { return CY.http.postJson('/keys/full', body); }
    };
})(window);
