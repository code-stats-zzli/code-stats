/* 扫描分析服务 */
(function (global) {
    'use strict';
    var DM = global.DM;
    DM.services.scan = {
        run: function (body) { return DM.http.postJson('/scan', body); }
    };
})(window);
