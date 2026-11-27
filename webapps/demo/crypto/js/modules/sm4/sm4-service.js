/* SM4 服务 */
(function (global) {
    'use strict';
    var CY = global.CY;
    CY.services.sm4 = {
        run: function (body) { return CY.http.postJson('/sm4', body); },
        key: function (body) { return CY.http.postJson('/keys/full', body); }
    };
})(window);
