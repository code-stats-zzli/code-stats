/* 非对称服务 */
(function (global) {
    'use strict';
    var CY = global.CY;
    CY.services.asymmetric = {
        gen: function (body) { return CY.http.postJson('/asymmetric/keypair', body); },
        run: function (body) { return CY.http.postJson('/asymmetric/operation', body); }
    };
})(window);
