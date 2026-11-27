/* 对称加密服务 */
(function (global) {
    'use strict';
    var CY = global.CY;
    CY.services.symmetric = {
        run: function (op, body) { return CY.http.postJson('/symmetric/' + op, body); },
        genKey: function (body) { return CY.http.postJson('/symmetric/key', body); }
    };
})(window);
