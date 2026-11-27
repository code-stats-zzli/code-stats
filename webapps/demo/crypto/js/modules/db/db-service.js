/* 数据库密码 SM4 工具服务 */
(function (global) {
    'use strict';
    var CY = global.CY;
    CY.services.db = {
        inspect: function () { return CY.http.getJson('/db/inspect'); },
        decrypt: function () { return CY.http.getJson('/db/decrypt'); },
        encrypt: function () { return CY.http.getJson('/db/encrypt'); },
        newKey: function (body) { return CY.http.postJson('/db/newkey', body); }
    };
})(window);
