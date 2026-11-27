/* 摘要/HMAC 服务 */
(function (global) {
    'use strict';
    var CY = global.CY;
    CY.services.hash = {
        run: function (body) { return CY.http.postJson(body.mode === 'hmac' ? '/hmac' : '/hash', body); }
    };
})(window);
