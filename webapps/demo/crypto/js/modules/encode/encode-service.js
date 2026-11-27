/* 编码服务 */
(function (global) {
    'use strict';
    var CY = global.CY;
    CY.services.encode = {
        run: function (body) { return CY.http.postJson('/encode', body); }
    };
})(window);
